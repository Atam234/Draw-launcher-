package com.drawlauncher.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.viewpager2.widget.ViewPager2;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home screen launcher without an app drawer: every app sits directly on the Home screen pages.
 * Long-press and drag to move an icon, or drop it on another icon to make a folder.
 */
public class MainActivity extends Activity {

    private static final String KEY_LAYOUT = "home_layout";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_LAUNCHES = "launch_counts";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> iconCache = new HashMap<>();

    private SharedPreferences prefs;
    private FrameLayout pagerHost;
    private ViewPager2 pager;
    private PagesAdapter pages;
    private LinearLayout dots;
    private View searchBar;
    private GridView results;
    private ResultsAdapter resultsAdapter;
    private EditText search;
    private View menuAnchor;
    private View suggestions;
    private LinearLayout suggestionRow;

    private Map<String, AppItem> installed = new LinkedHashMap<>();
    private List<HomeItem> home = new ArrayList<>();
    private int rows;
    private int perPage;
    private int loadGeneration;
    private BroadcastReceiver packageReceiver;
    private GestureDetector gestures;
    private boolean imeVisible;
    private long seenSettingsVersion = -1;

    // Settings
    private int cols = 5;
    private int iconDp = 58;
    private int iconPx;
    private boolean showLabels = true;
    private boolean lockLayout;
    private boolean addNewApps = true;
    private boolean suggestionBar;
    private String badgeMode = "dots";
    private String swipeDown = "notifications";
    private String swipeUp = "search";
    private String doubleTap = "none";

    // Drag state
    private int dragSource = -1;
    private View dragView;
    private View hoverView;
    private boolean dragChanged;
    private boolean dragNoMove;
    private boolean extraPage;
    private int edgeDir;
    private Runnable edgeRunnable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);

        pagerHost = findViewById(R.id.pager_host);
        pager = findViewById(R.id.pager);
        dots = findViewById(R.id.dots);
        searchBar = findViewById(R.id.search_bar);
        results = findViewById(R.id.results);
        search = findViewById(R.id.search);
        menuAnchor = findViewById(R.id.menu_anchor);
        suggestions = findViewById(R.id.suggestions);
        suggestionRow = findViewById(R.id.suggestion_row);

        readSettings();
        seenSettingsVersion = prefs.getLong(SettingsActivity.KEY_VERSION, 0);
        setupEdgeToEdge();

        pages = new PagesAdapter(this::bindPage);
        pager.setAdapter(pages);
        pager.setOffscreenPageLimit(1);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                updateDots();
            }
        });
        pagerHost.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((b - t) != (ob - ot) || (r - l) != (or - ol)) main.post(this::recomputeGrid);
        });
        pagerHost.setOnDragListener(this::onDrag);

        resultsAdapter = new ResultsAdapter();
        results.setAdapter(resultsAdapter);
        results.setNumColumns(cols);
        results.setOnItemClickListener((parent, view, position, id) ->
                launch(resultsAdapter.getItem(position)));
        results.setOnItemLongClickListener((parent, view, position, id) -> {
            showSearchResultMenu(view, resultsAdapter.getItem(position));
            return true;
        });

        setupGestures();
        setupSearch();
        registerPackageReceiver();
        BadgeService.setListener(this::onBadgesChanged);
        loadApps();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    // ================= Settings =================

    /** Reads settings. Returns true if icons need to be rebuilt. */
    private boolean readSettings() {
        int oldIcon = iconDp;
        cols = parseInt(prefs.getString("grid_columns", "5"), 5);
        switch (prefs.getString("icon_size", "large")) {
            case "small": iconDp = 46; break;
            case "medium": iconDp = 52; break;
            case "xlarge": iconDp = 64; break;
            default: iconDp = 58; break;
        }
        iconPx = dp(iconDp);
        showLabels = prefs.getBoolean("show_labels", true);
        lockLayout = prefs.getBoolean("lock_layout", false);
        addNewApps = prefs.getBoolean("add_new_apps", true);
        suggestionBar = prefs.getBoolean("suggestion_bar", false);
        badgeMode = prefs.getString("icon_badges", "dots");
        swipeDown = prefs.getString("swipe_down", "notifications");
        swipeUp = prefs.getString("swipe_up", "search");
        doubleTap = prefs.getString("double_tap", "none");
        setRequestedOrientation(prefs.getBoolean("allow_rotation", false)
                ? ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        return oldIcon != iconDp;
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return def;
        }
    }

    private void applySettingsIfChanged() {
        long v = prefs.getLong(SettingsActivity.KEY_VERSION, 0);
        if (v == seenSettingsVersion) return;
        seenSettingsVersion = v;
        readSettings();
        results.setNumColumns(cols);
        rows = 0;
        perPage = 0;
        // Reload apps: applies icon size, hidden apps and sorting.
        loadApps();
        main.post(this::recomputeGrid);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applySettingsIfChanged();
        updateSuggestions();
    }

    private void openSettings() {
        closeSearch();
        startActivity(new Intent(this, SettingsActivity.class));
    }

    // ================= Layout =================

    @SuppressWarnings("deprecation")
    private void setupEdgeToEdge() {
        View root = findViewById(R.id.root);
        View content = findViewById(R.id.content);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                top = bars.top;
                bottom = Math.max(bars.bottom, ime.bottom);
                left = bars.left;
                right = bars.right;
                imeVisible = ime.bottom > 0;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            content.setPadding(left, top, right, bottom);
            return insets;
        });
    }

    private int cellHeightPx() {
        return dp(iconDp + (showLabels ? 40 : 18));
    }

    private void recomputeGrid() {
        int h = pagerHost.getHeight();
        if (h <= 0) return;
        if (imeVisible && rows > 0) return;
        int newRows = Math.max(2, h / cellHeightPx());
        if (newRows != rows || perPage != cols * newRows) {
            rows = newRows;
            perPage = cols * rows;
            refreshPages();
        }
    }

    private void refreshPages() {
        if (perPage <= 0) return;
        int needed = Math.max(1, (home.size() + perPage - 1) / perPage) + (extraPage ? 1 : 0);
        int current = pager.getCurrentItem();
        pages.setCount(needed);
        if (current >= needed) pager.setCurrentItem(needed - 1, false);
        updateDots();
    }

    private void updateDots() {
        dots.removeAllViews();
        int count = pages.getItemCount();
        if (count <= 1) return;
        int current = pager.getCurrentItem();
        int size = dp(7);
        for (int i = 0; i < count; i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Color.WHITE);
            d.setBackground(g);
            d.setAlpha(i == current ? 1f : 0.35f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.leftMargin = lp.rightMargin = dp(4);
            dots.addView(d, lp);
        }
    }

    // ================= Cells =================

    private View makeCell(ViewGroup parent) {
        return getLayoutInflater().inflate(R.layout.item_app, parent, false);
    }

    private void bindCell(View v, Bitmap icon, String label, int badge) {
        ImageView iv = v.findViewById(R.id.icon);
        ViewGroup.LayoutParams lp = iv.getLayoutParams();
        if (lp.width != iconPx) {
            lp.width = iconPx;
            lp.height = iconPx;
            iv.setLayoutParams(lp);
        }
        iv.setImageBitmap(icon);
        TextView tv = v.findViewById(R.id.label);
        tv.setText(label);
        tv.setVisibility(showLabels ? View.VISIBLE : View.GONE);
        v.setContentDescription(badge > 0 ? label + ", " + badge + " notifications" : label);

        TextView b = v.findViewById(R.id.badge);
        if (badge <= 0 || "off".equals(badgeMode)) {
            b.setVisibility(View.GONE);
        } else if ("numbers".equals(badgeMode)) {
            b.setVisibility(View.VISIBLE);
            b.setText(badge > 99 ? "99+" : String.valueOf(badge));
            ViewGroup.LayoutParams bl = b.getLayoutParams();
            bl.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            bl.height = dp(18);
            b.setLayoutParams(bl);
            b.setMinWidth(dp(18));
            b.setPadding(dp(4), 0, dp(4), 0);
        } else {
            b.setVisibility(View.VISIBLE);
            b.setText("");
            ViewGroup.LayoutParams bl = b.getLayoutParams();
            bl.width = dp(13);
            bl.height = dp(13);
            b.setLayoutParams(bl);
            b.setMinWidth(0);
            b.setPadding(0, 0, 0, 0);
        }
    }

    private int badgeFor(AppItem a) {
        return BadgeService.countFor(a.component.getPackageName());
    }

    private int badgeFor(HomeItem h) {
        if (!h.isFolder()) return badgeFor(h.app);
        int sum = 0;
        for (AppItem a : h.folderApps) sum += badgeFor(a);
        return sum;
    }

    private void onBadgesChanged() {
        if (isDestroyed() || dragSource >= 0) return;
        if (perPage > 0) pages.notifyDataSetChanged();
        resultsAdapter.notifyDataSetChanged();
        updateSuggestions();
    }

    private void bindPage(CellLayout cl, int page) {
        cl.removeAllViews();
        cl.setGrid(cols, Math.max(1, rows));
        int start = page * perPage;
        int end = Math.min(home.size(), start + perPage);
        for (int i = start; i < end; i++) {
            final int index = i;
            HomeItem item = home.get(i);
            View v = makeCell(cl);
            bindCell(v, item.icon(), item.label(), badgeFor(item));
            v.setOnClickListener(x -> onHomeItemClick(index));
            v.setOnLongClickListener(x -> {
                if (lockLayout) showItemMenu(x, index);
                else startDrag(x, index);
                return true;
            });
            if (i == dragSource) {
                v.setAlpha(0.25f);
                dragView = v;
            }
            cl.addView(v);
        }
        cl.setOnLongClickListener(x -> {
            float[] p = toRoot(cl, cl.lastX, cl.lastY);
            showHomeMenu(p[0], p[1]);
            return true;
        });
    }

    // ================= Loading apps =================

    private void loadApps() {
        final int generation = ++loadGeneration;
        final int size = iconPx;
        final PackageManager pm = getPackageManager();
        final String self = getPackageName();

        executor.execute(() -> {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
            Map<String, AppItem> map = new LinkedHashMap<>();
            for (ResolveInfo ri : infos) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (self.equals(pkg)) continue;
                ComponentName cn = new ComponentName(pkg, ri.activityInfo.name);
                String key = cn.flattenToString();
                if (map.containsKey(key)) continue;

                CharSequence l = ri.loadLabel(pm);
                String label = l == null ? pkg : l.toString().trim();

                long updated = 0;
                try {
                    updated = pm.getPackageInfo(pkg, 0).lastUpdateTime;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
                String cacheKey = key + "@" + updated + "@" + size;
                Bitmap icon;
                synchronized (iconCache) {
                    icon = iconCache.get(cacheKey);
                }
                if (icon == null) {
                    try {
                        icon = IconUtil.round(ri.loadIcon(pm), size);
                    } catch (Exception e) {
                        icon = IconUtil.round(pm.getDefaultActivityIcon(), size);
                    }
                    synchronized (iconCache) {
                        iconCache.put(cacheKey, icon);
                    }
                }
                map.put(key, new AppItem(cn, label, icon));
            }
            main.post(() -> {
                if (generation != loadGeneration || isDestroyed()) return;
                reconcile(map);
            });
        });
    }

    /** Merges the saved Home screen layout with the installed apps. */
    private void reconcile(Map<String, AppItem> apps) {
        installed = apps;
        Set<String> hidden = new HashSet<>(prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()));
        List<HomeItem> out = new ArrayList<>();
        Set<String> placed = new HashSet<>();

        String json = prefs.getString(KEY_LAYOUT, null);
        boolean firstRun = json == null;
        if (json != null) {
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if ("f".equals(o.optString("t"))) {
                        JSONArray keys = o.getJSONArray("a");
                        List<AppItem> list = new ArrayList<>();
                        for (int j = 0; j < keys.length(); j++) {
                            String k = keys.getString(j);
                            AppItem a = apps.get(k);
                            if (a != null && !hidden.contains(k) && placed.add(k)) list.add(a);
                        }
                        if (list.size() >= 2) out.add(HomeItem.folder(o.optString("n", "Folder"), list));
                        else if (list.size() == 1) out.add(HomeItem.app(list.get(0)));
                    } else {
                        String k = o.getString("k");
                        AppItem a = apps.get(k);
                        if (a != null && !hidden.contains(k) && placed.add(k)) out.add(HomeItem.app(a));
                    }
                }
            } catch (JSONException ignored) {
            }
        }

        // Apps not on the Home screen yet: new installs (or everything on first run).
        // Previously known apps that were removed from a folder etc. are always placed.
        Set<String> known = new HashSet<>(prefs.getStringSet("known_apps", Collections.emptySet()));
        List<AppItem> extra = new ArrayList<>();
        boolean hiddenChanged = false;
        for (AppItem a : apps.values()) {
            String k = a.key();
            if (placed.contains(k) || hidden.contains(k)) continue;
            boolean isNew = !firstRun && !known.isEmpty() && !known.contains(k);
            if (isNew && !addNewApps) {
                hidden.add(k);
                hiddenChanged = true;
                Toast.makeText(this, a.label + " installed. Find it with App search.",
                        Toast.LENGTH_LONG).show();
            } else {
                extra.add(a);
            }
        }
        Collections.sort(extra, byLabel());
        for (AppItem a : extra) out.add(HomeItem.app(a));

        SharedPreferences.Editor e = prefs.edit();
        if (hiddenChanged) e.putStringSet(KEY_HIDDEN, hidden);
        e.putStringSet("known_apps", new HashSet<>(apps.keySet()));
        e.apply();

        home = out;
        updateFolderIcons();
        saveLayout();
        refreshPages();
        updateSuggestions();
        if (searchBar.getVisibility() == View.VISIBLE) applyFilter();
    }

    private Comparator<AppItem> byLabel() {
        final Collator collator = Collator.getInstance();
        collator.setStrength(Collator.PRIMARY);
        return (a, b) -> collator.compare(a.label, b.label);
    }

    private void updateFolderIcons() {
        for (HomeItem h : home) {
            if (h.isFolder()) h.folderIcon = IconUtil.folder(h.folderApps, iconPx);
        }
    }

    private void saveLayout() {
        JSONArray arr = new JSONArray();
        try {
            for (HomeItem h : home) {
                JSONObject o = new JSONObject();
                if (h.isFolder()) {
                    o.put("t", "f");
                    o.put("n", h.folderName);
                    JSONArray keys = new JSONArray();
                    for (AppItem a : h.folderApps) keys.put(a.key());
                    o.put("a", keys);
                } else {
                    o.put("t", "a");
                    o.put("k", h.app.key());
                }
                arr.put(o);
            }
        } catch (JSONException ignored) {
        }
        prefs.edit().putString(KEY_LAYOUT, arr.toString()).apply();
    }

    private void layoutChanged() {
        updateFolderIcons();
        saveLayout();
        refreshPages();
    }

    private void registerPackageReceiver() {
        packageReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                loadApps();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        IntentFilter f2 = new IntentFilter();
        f2.addAction(Intent.ACTION_LOCALE_CHANGED);
        f2.addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE);
        f2.addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, f, Context.RECEIVER_EXPORTED);
            registerReceiver(packageReceiver, f2, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(packageReceiver, f);
            registerReceiver(packageReceiver, f2);
        }
    }

    // ================= Launching =================

    private void onHomeItemClick(int index) {
        if (index < 0 || index >= home.size()) return;
        HomeItem item = home.get(index);
        if (item.isFolder()) openFolder(item);
        else launch(item.app);
    }

    private void launch(AppItem item) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(item.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            countLaunch(item);
            if (searchBar.getVisibility() == View.VISIBLE) main.postDelayed(this::closeSearch, 400);
        } catch (Exception e) {
            Toast.makeText(this, "Can't open " + item.label, Toast.LENGTH_SHORT).show();
            loadApps();
        }
    }

    // ================= App suggestion bar =================

    private Map<String, Integer> launchCounts() {
        Map<String, Integer> m = new HashMap<>();
        try {
            JSONObject o = new JSONObject(prefs.getString(KEY_LAUNCHES, "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                m.put(k, o.optInt(k));
            }
        } catch (JSONException ignored) {
        }
        return m;
    }

    private void countLaunch(AppItem item) {
        Map<String, Integer> m = launchCounts();
        Integer c = m.get(item.key());
        m.put(item.key(), (c == null ? 0 : c) + 1);
        prefs.edit().putString(KEY_LAUNCHES, new JSONObject(m).toString()).apply();
        main.postDelayed(this::updateSuggestions, 600);
    }

    private void updateSuggestions() {
        if (suggestionRow == null) return;
        suggestionRow.removeAllViews();
        if (!suggestionBar || installed.isEmpty()) {
            suggestions.setVisibility(View.GONE);
            return;
        }
        final Map<String, Integer> counts = launchCounts();
        List<AppItem> list = new ArrayList<>();
        for (AppItem a : installed.values()) {
            Integer c = counts.get(a.key());
            if (c != null && c > 0) list.add(a);
        }
        Collections.sort(list, (a, b) -> Integer.compare(counts.get(b.key()), counts.get(a.key())));
        if (list.isEmpty()) {
            suggestions.setVisibility(View.GONE);
            return;
        }
        for (int i = 0; i < cols; i++) {
            View cell;
            if (i < list.size()) {
                AppItem a = list.get(i);
                cell = makeCell(suggestionRow);
                bindCell(cell, a.icon, a.label, badgeFor(a));
                cell.setOnClickListener(v -> launch(a));
                cell.setOnLongClickListener(v -> {
                    showSearchResultMenu(v, a);
                    return true;
                });
            } else {
                cell = new View(this);
            }
            suggestionRow.addView(cell, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        suggestions.setVisibility(View.VISIBLE);
    }

    // ================= Folders =================

    private void openFolder(HomeItem folder) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(20), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2202124);
        bg.setCornerRadius(dp(28));
        box.setBackground(bg);

        TextView title = new TextView(this);
        title.setText(folder.folderName);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(12));
        title.setOnClickListener(v -> {
            dialog.dismiss();
            renameFolder(folder);
        });
        box.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int fCols = 4;
        int fRows = (folder.folderApps.size() + fCols - 1) / fCols;
        int cellH = cellHeightPx();
        CellLayout grid = new CellLayout(this);
        grid.setGrid(fCols, Math.max(1, fRows));
        for (AppItem a : folder.folderApps) {
            View cell = makeCell(grid);
            bindCell(cell, a.icon, a.label, badgeFor(a));
            cell.setOnClickListener(v -> {
                dialog.dismiss();
                launch(a);
            });
            cell.setOnLongClickListener(v -> {
                showFolderAppMenu(v, folder, a, dialog);
                return true;
            });
            grid.addView(cell);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, fRows * cellH));
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(fRows, 4) * cellH));

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.9f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private void showFolderAppMenu(View anchor, HomeItem folder, AppItem app, Dialog dialog) {
        PopupMenu menu = new PopupMenu(this, anchor);
        Menu m = menu.getMenu();
        if (!lockLayout) m.add(0, 1, 0, "Move out of folder");
        m.add(0, 2, 1, "App info");
        m.add(0, 3, 2, "Uninstall");
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    dialog.dismiss();
                    int fi = home.indexOf(folder);
                    if (fi < 0) return true;
                    folder.folderApps.remove(app);
                    home.add(fi + 1, HomeItem.app(app));
                    if (folder.folderApps.size() == 1) {
                        home.set(fi, HomeItem.app(folder.folderApps.get(0)));
                    } else if (folder.folderApps.isEmpty()) {
                        home.remove(fi);
                    }
                    layoutChanged();
                    return true;
                case 2:
                    dialog.dismiss();
                    openAppInfo(app);
                    return true;
                case 3:
                    dialog.dismiss();
                    uninstall(app);
                    return true;
            }
            return false;
        });
        menu.show();
    }

    private void renameFolder(HomeItem folder) {
        final EditText input = new EditText(this);
        input.setText(folder.folderName);
        input.setSelectAllOnFocus(true);
        input.setSingleLine(true);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Folder name")
                .setView(wrap)
                .setPositiveButton("OK", (d, w) -> {
                    String n = input.getText().toString().trim();
                    folder.folderName = n.isEmpty() ? "Folder" : n;
                    layoutChanged();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ================= Drag to move / make folders =================

    private void startDrag(View v, int index) {
        if (index < 0 || index >= home.size()) return;
        dragSource = index;
        dragView = v;
        dragChanged = false;
        dragNoMove = false;
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        ClipData data = ClipData.newPlainText("home-item", String.valueOf(index));
        boolean ok = v.startDragAndDrop(data, new View.DragShadowBuilder(v), null, 0);
        if (ok) {
            v.setAlpha(0.25f);
        } else {
            dragSource = -1;
            showItemMenu(v, index);
        }
    }

    private boolean onDrag(View host, DragEvent e) {
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return dragSource >= 0;
            case DragEvent.ACTION_DRAG_LOCATION:
                handleEdge(e.getX(), host.getWidth());
                updateHover(e.getX(), e.getY());
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                cancelEdge();
                setHover(null);
                return true;
            case DragEvent.ACTION_DROP:
                handleDrop(e.getX(), e.getY());
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                finishDrag();
                return true;
        }
        return true;
    }

    /** @return {globalIndex, nearIcon(1/0), cellInPage} or null */
    private int[] targetAt(float hx, float hy) {
        int page = pager.getCurrentItem();
        CellLayout cl = pages.pageAt(page);
        if (cl == null) return null;
        int[] a = new int[2];
        int[] b = new int[2];
        pagerHost.getLocationOnScreen(a);
        cl.getLocationOnScreen(b);
        float x = hx + a[0] - b[0];
        float y = hy + a[1] - b[1];
        int cell = cl.cellAt(x, y);
        if (cell < 0) return null;
        boolean near = cl.isNearIcon(cell, x, y, dp(6), iconPx);
        return new int[]{page * perPage + cell, near ? 1 : 0, cell};
    }

    private void updateHover(float x, float y) {
        int[] t = targetAt(x, y);
        View v = null;
        if (t != null && t[1] == 1 && t[0] != dragSource && t[0] < home.size()
                && dragSource >= 0 && !home.get(dragSource).isFolder()) {
            CellLayout cl = pages.pageAt(pager.getCurrentItem());
            if (cl != null && t[2] < cl.getChildCount()) v = cl.getChildAt(t[2]);
        }
        setHover(v);
    }

    private void setHover(View v) {
        if (v == hoverView) return;
        if (hoverView != null) hoverView.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
        hoverView = v;
        if (v != null) v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).start();
    }

    private void handleEdge(float x, int width) {
        int dir = x < width * 0.07f ? -1 : (x > width * 0.93f ? 1 : 0);
        if (dir == edgeDir) return;
        cancelEdge();
        edgeDir = dir;
        if (dir == 0) return;
        edgeRunnable = new Runnable() {
            @Override
            public void run() {
                int next = pager.getCurrentItem() + edgeDir;
                if (next >= pages.getItemCount() && edgeDir > 0 && !extraPage) {
                    extraPage = true;
                    pages.addPage();
                    updateDots();
                }
                if (next >= 0 && next < pages.getItemCount()) {
                    setHover(null);
                    pager.setCurrentItem(next, true);
                }
                main.postDelayed(this, 900);
            }
        };
        main.postDelayed(edgeRunnable, 550);
    }

    private void cancelEdge() {
        if (edgeRunnable != null) main.removeCallbacks(edgeRunnable);
        edgeRunnable = null;
        edgeDir = 0;
    }

    private void handleDrop(float x, float y) {
        int src = dragSource;
        if (src < 0 || src >= home.size()) return;
        int[] t = targetAt(x, y);
        if (t == null) return;
        int target = t[0];
        if (target == src) {
            dragNoMove = true;
            return;
        }
        HomeItem s = home.get(src);
        if (t[1] == 1 && target < home.size() && !s.isFolder()) {
            HomeItem tg = home.get(target);
            home.remove(src);
            if (tg.isFolder()) {
                tg.folderApps.add(s.app);
            } else {
                int ti = home.indexOf(tg);
                home.set(ti, HomeItem.folder("Folder", Arrays.asList(tg.app, s.app)));
            }
        } else {
            home.remove(src);
            home.add(Math.min(target, home.size()), s);
        }
        dragChanged = true;
    }

    private void finishDrag() {
        cancelEdge();
        setHover(null);
        if (dragView != null) dragView.setAlpha(1f);
        int src = dragSource;
        View anchor = dragView;
        dragSource = -1;
        dragView = null;
        boolean hadExtra = extraPage;
        extraPage = false;
        if (dragChanged || hadExtra) {
            dragChanged = false;
            layoutChanged();
        } else if (dragNoMove && anchor != null) {
            showItemMenu(anchor, src);
        }
        dragNoMove = false;
    }

    // ================= Menus =================

    private void showItemMenu(View anchor, int index) {
        if (index < 0 || index >= home.size()) return;
        HomeItem item = home.get(index);
        PopupMenu menu = new PopupMenu(this, anchor);
        Menu m = menu.getMenu();
        if (item.isFolder()) {
            m.add(0, 10, 0, "Rename");
            if (!lockLayout) m.add(0, 11, 1, "Ungroup folder");
        } else {
            m.add(0, 1, 0, "App info");
            if (!lockLayout) m.add(0, 2, 1, "Remove from Home");
            m.add(0, 3, 2, "Uninstall");
        }
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    openAppInfo(item.app);
                    return true;
                case 2:
                    hideApp(item.app);
                    return true;
                case 3:
                    uninstall(item.app);
                    return true;
                case 10:
                    renameFolder(item);
                    return true;
                case 11: {
                    int fi = home.indexOf(item);
                    if (fi >= 0) {
                        home.remove(fi);
                        List<HomeItem> apps = new ArrayList<>();
                        for (AppItem a : item.folderApps) apps.add(HomeItem.app(a));
                        home.addAll(fi, apps);
                        layoutChanged();
                    }
                    return true;
                }
            }
            return false;
        });
        menu.show();
    }

    private void showSearchResultMenu(View anchor, AppItem app) {
        boolean hidden = prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()).contains(app.key());
        PopupMenu menu = new PopupMenu(this, anchor);
        Menu m = menu.getMenu();
        m.add(0, 1, 0, "App info");
        if (hidden) m.add(0, 2, 1, "Add to Home screen");
        m.add(0, 3, 2, "Uninstall");
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1: openAppInfo(app); return true;
                case 2: unhideApp(app); return true;
                case 3: uninstall(app); return true;
            }
            return false;
        });
        menu.show();
    }

    private void showHomeMenu(float x, float y) {
        menuAnchor.setX(x);
        menuAnchor.setY(y);
        PopupMenu menu = new PopupMenu(this, menuAnchor);
        Menu m = menu.getMenu();
        m.add(0, 1, 0, "Wallpaper");
        m.add(0, 2, 1, "Home settings");
        m.add(0, 3, 2, lockLayout ? "Unlock layout" : "Lock layout");
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    try {
                        startActivity(Intent.createChooser(
                                new Intent(Intent.ACTION_SET_WALLPAPER), "Choose wallpaper"));
                    } catch (Exception e) {
                        Toast.makeText(this, "Can't open wallpaper picker", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                case 2:
                    openSettings();
                    return true;
                case 3:
                    lockLayout = !lockLayout;
                    prefs.edit().putBoolean("lock_layout", lockLayout).apply();
                    Toast.makeText(this, lockLayout ? "Home screen layout locked"
                            : "Home screen layout unlocked", Toast.LENGTH_SHORT).show();
                    return true;
            }
            return false;
        });
        menu.show();
    }

    private void hideApp(AppItem app) {
        Set<String> s = new HashSet<>(prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()));
        s.add(app.key());
        prefs.edit().putStringSet(KEY_HIDDEN, s).apply();
        for (int i = 0; i < home.size(); i++) {
            if (!home.get(i).isFolder() && home.get(i).app == app) {
                home.remove(i);
                break;
            }
        }
        layoutChanged();
        Toast.makeText(this, app.label + " removed from Home. Find it with App search or Home settings.",
                Toast.LENGTH_LONG).show();
    }

    private void unhideApp(AppItem app) {
        Set<String> s = new HashSet<>(prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()));
        s.remove(app.key());
        prefs.edit().putStringSet(KEY_HIDDEN, s).apply();
        closeSearch();
        reconcile(installed);
    }

    private void openAppInfo(AppItem app) {
        openSafely(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", app.component.getPackageName(), null)));
    }

    private void uninstall(AppItem app) {
        openSafely(new Intent(Intent.ACTION_DELETE,
                Uri.fromParts("package", app.component.getPackageName(), null)));
    }

    private void openSafely(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(this, "Can't open", Toast.LENGTH_SHORT).show();
        }
    }

    // ================= App search (installed apps only, no web) =================

    private void setupSearch() {
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (searchBar.getVisibility() == View.VISIBLE) applyFilter();
            }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_NULL) {
                if (resultsAdapter.getCount() > 0) launch(resultsAdapter.getItem(0));
                return true;
            }
            return false;
        });
        findViewById(R.id.clear).setOnClickListener(v -> {
            if (search.length() > 0) search.setText("");
            else closeSearch();
        });
    }

    private void openSearch() {
        searchBar.setVisibility(View.VISIBLE);
        results.setVisibility(View.VISIBLE);
        applyFilter();
        search.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) main.postDelayed(() ->
                imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT), 100);
    }

    private void closeSearch() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
        if (search.length() > 0) search.setText("");
        searchBar.setVisibility(View.GONE);
        results.setVisibility(View.GONE);
    }

    private boolean isSearchOpen() {
        return searchBar.getVisibility() == View.VISIBLE;
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<AppItem> starts = new ArrayList<>();
        List<AppItem> contains = new ArrayList<>();
        for (AppItem a : installed.values()) {
            if (q.isEmpty() || a.searchKey.startsWith(q)) starts.add(a);
            else if (a.searchKey.contains(q)) contains.add(a);
        }
        Comparator<AppItem> cmp = byLabel();
        Collections.sort(starts, cmp);
        Collections.sort(contains, cmp);
        starts.addAll(contains);
        resultsAdapter.setItems(starts);
        results.setSelection(0);
    }

    private final class ResultsAdapter extends BaseAdapter {
        private List<AppItem> items = new ArrayList<>();

        void setItems(List<AppItem> list) {
            items = list;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return items.size(); }
        @Override public AppItem getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView : makeCell(parent);
            AppItem a = items.get(position);
            bindCell(v, a.icon, a.label, badgeFor(a));
            return v;
        }
    }

    // ================= Gestures =================

    private void setupGestures() {
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || isSearchOpen()) return false;
                float dy = e2.getY() - e1.getY();
                float dx = e2.getX() - e1.getX();
                if (Math.abs(dy) < Math.abs(dx) * 1.5f || Math.abs(dy) < dp(60)) return false;
                runGesture(dy > 0 ? swipeDown : swipeUp);
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (isSearchOpen() || "none".equals(doubleTap) || isOverIcon(e)) return false;
                runGesture(doubleTap);
                return true;
            }
        });
    }

    private boolean isOverIcon(MotionEvent e) {
        CellLayout cl = pages.pageAt(pager.getCurrentItem());
        if (cl == null) return false;
        int[] loc = new int[2];
        cl.getLocationOnScreen(loc);
        int cell = cl.cellAt(e.getRawX() - loc[0], e.getRawY() - loc[1]);
        if (cell >= 0 && cell < cl.getChildCount()) return true;
        // Also ignore taps outside the pages (suggestion bar, dots).
        return e.getRawY() < loc[1] || e.getRawY() > loc[1] + cl.getHeight();
    }

    private void runGesture(String action) {
        switch (action) {
            case "notifications": expandNotifications(); break;
            case "search": openSearch(); break;
            case "settings": openSettings(); break;
            default: break;
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (gestures != null && dragSource < 0) gestures.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    private float[] toRoot(View v, float x, float y) {
        int[] a = new int[2];
        int[] b = new int[2];
        v.getLocationInWindow(a);
        findViewById(R.id.root).getLocationInWindow(b);
        return new float[]{x + a[0] - b[0], y + a[1] - b[1]};
    }

    @SuppressWarnings({"WrongConstant", "JavaReflectionMemberAccess"})
    private void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager")
                    .getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception ignored) {
        }
    }

    // ================= Lifecycle =================

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: go back to the first page.
        if (Intent.ACTION_MAIN.equals(intent.getAction())) {
            closeSearch();
            pager.setCurrentItem(0, true);
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        // A launcher never closes on Back.
        if (isSearchOpen()) closeSearch();
        else if (pager.getCurrentItem() > 0) pager.setCurrentItem(0, true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        BadgeService.setListener(null);
        cancelEdge();
        if (packageReceiver != null) {
            try {
                unregisterReceiver(packageReceiver);
            } catch (IllegalArgumentException ignored) {
            }
        }
        executor.shutdownNow();
    }
}
