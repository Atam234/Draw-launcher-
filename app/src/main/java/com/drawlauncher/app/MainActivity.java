package com.drawlauncher.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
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
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.NumberPicker;
import android.widget.PopupWindow;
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
 * Long-press and drag to move an icon or widget; drop an icon on another icon to make a folder.
 */
public class MainActivity extends Activity {

    private static final String KEY_LAYOUT = "home_layout";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_LAUNCHES = "launch_counts";

    private static final int REQ_BIND_WIDGET = 11;
    private static final int REQ_CONFIGURE_WIDGET = 12;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> iconCache = new HashMap<>();

    private SharedPreferences prefs;
    private View root;
    private FrameLayout pagerHost;
    private ViewPager2 pager;
    private PagesAdapter pages;
    private LinearLayout dots;
    private View searchBar;
    private GridView results;
    private ResultsAdapter resultsAdapter;
    private EditText search;
    private View suggestions;
    private LinearLayout suggestionRow;
    private PopupWindow popup;

    private LauncherWidgetHost widgetHost;
    private AppWidgetManager widgetManager;
    private final Map<Integer, LauncherWidgetHost.WidgetView> widgetViews = new HashMap<>();
    private int pendingWidgetId = -1;
    private AppWidgetProviderInfo pendingWidgetInfo;
    private int pendingWidgetPage;

    private Map<String, AppItem> installed = new LinkedHashMap<>();
    private List<HomeItem> home = new ArrayList<>();
    private Placement[] placements = new Placement[0];
    private int pageCount = 1;
    private int rows;
    private int loadGeneration;
    private BroadcastReceiver packageReceiver;
    private GestureDetector gestures;
    private Runnable showImeRunnable;
    private long seenSettingsVersion = -1;

    // Settings
    private int cols = 5;
    private int iconDp = 58;
    private int iconPx;
    private boolean showLabels = true;
    private boolean showUninstall;
    private boolean motion = true;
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

    // Dragging an app inside an open folder
    private HomeItem folderDragFolder;
    private AppItem folderDragApp;
    private View folderDragView;
    private Dialog folderDragDialog;
    private boolean folderDragLeft;
    private boolean folderDragMoved;
    private boolean folderDragNoMove;

    /** Where a Home screen item sits: page and cell rectangle. */
    private static final class Placement {
        final int page, x, y, w, h;

        Placement(int page, int x, int y, int w, int h) {
            this.page = page;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    /** What is under a point while dragging. */
    private static final class Target {
        int page;
        int cell;
        int index = -1;     // item under the point, or -1 for an empty cell
        boolean nearIcon;   // close to the middle of a 1x1 icon (make a folder)
        int insertIndex;    // where a dropped item goes in reading order
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);

        root = findViewById(R.id.root);
        pagerHost = findViewById(R.id.pager_host);
        pager = findViewById(R.id.pager);
        dots = findViewById(R.id.dots);
        searchBar = findViewById(R.id.search_bar);
        results = findViewById(R.id.results);
        search = findViewById(R.id.search);
        suggestions = findViewById(R.id.suggestions);
        suggestionRow = findViewById(R.id.suggestion_row);

        widgetManager = AppWidgetManager.getInstance(this);
        widgetHost = new LauncherWidgetHost(getApplicationContext());

        readSettings();
        seenSettingsVersion = prefs.getLong(SettingsActivity.KEY_VERSION, 0);
        setupEdgeToEdge();

        pages = new PagesAdapter(this::bindPage);
        pager.setAdapter(pages);
        pager.setOffscreenPageLimit(1);
        applyMotion();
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

    private void readSettings() {
        cols = parseInt(prefs.getString("grid_columns", "5"), 5);
        switch (prefs.getString("icon_size", "large")) {
            case "small": iconDp = 46; break;
            case "medium": iconDp = 52; break;
            case "xlarge": iconDp = 64; break;
            default: iconDp = 58; break;
        }
        iconPx = dp(iconDp);
        showLabels = prefs.getBoolean("show_labels", true);
        showUninstall = prefs.getBoolean("show_uninstall", false);
        motion = prefs.getBoolean("motion", true);
        if (pager != null && pages != null) applyMotion();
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
        loadApps();
        main.post(this::recomputeGrid);
    }

    @Override
    protected void onStart() {
        super.onStart();
        try {
            widgetHost.startListening();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        try {
            widgetHost.stopListening();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isSearchOpen()) hideKeyboard();
        applySettingsIfChanged();
        updateSuggestions();
        FloatingService.sync(this);
        askForNavigation();
    }

    private static boolean navAsked;

    /** The Square (Recents) button only works through Draw Launcher Navigation, so ask for it. */
    private void askForNavigation() {
        if (navAsked || NavAccessibilityService.isEnabled(this)) return;
        if (!prefs.getBoolean("recents_button", false) || prefs.getBoolean("nav_never_ask", false)) return;
        navAsked = true;
        new AlertDialog.Builder(this)
                .setTitle("Fix the Square button")
                .setMessage("Your phone's Square (Recents) button does not switch apps while another launcher "
                        + "is the default. Turn on \"Draw Launcher Navigation\" in Accessibility and the Square "
                        + "button will open the Draw Launcher app switcher instead.\n\n"
                        + "If the phone says \"Restricted setting\": open App info for Draw Launcher, tap ⋮, "
                        + "choose \"Allow restricted settings\", then try again.")
                .setPositiveButton("Open Accessibility", (d, w) -> {
                    try {
                        startActivity(NavAccessibilityService.settingsIntent());
                    } catch (Exception ignored) {
                    }
                })
                .setNegativeButton("Not now", null)
                .setNeutralButton("Don't ask again", (d, w) ->
                        prefs.edit().putBoolean("nav_never_ask", true).apply())
                .show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        dismissPopup();
    }

    private void openSettings() {
        closeSearch();
        startActivity(new Intent(this, SettingsActivity.class));
    }

    // ================= Layout =================

    @SuppressWarnings("deprecation")
    private void setupEdgeToEdge() {
        View content = findViewById(R.id.content);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right, ime = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                top = bars.top;
                bottom = bars.bottom;
                left = bars.left;
                right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getStableInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
                ime = Math.max(0, insets.getSystemWindowInsetBottom() - bottom);
            }
            // The keyboard only pushes things up while App search is open; the Home screen
            // pages never shrink, so icons are never squeezed or cut off.
            if (isSearchOpen()) bottom = Math.max(bottom, ime);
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
        if (isSearchOpen() && rows > 0) return;
        int newRows = Math.max(2, h / cellHeightPx());
        if (newRows != rows) {
            rows = newRows;
            refreshPages();
        }
    }

    /** Places every item on the pages in reading order; widgets take several cells. */
    private void computePlacements() {
        int n = home.size();
        placements = new Placement[n];
        if (rows <= 0 || cols <= 0) {
            pageCount = 1;
            return;
        }
        boolean[][] occ = new boolean[rows][cols];
        int page = 0;
        int cursor = 0;
        boolean pageUsed = false;
        for (int i = 0; i < n; i++) {
            HomeItem it = home.get(i);
            int w = Math.min(it.spanX, cols);
            int h = Math.min(it.spanY, rows);
            if (it.newPage && pageUsed) {
                page++;
                occ = new boolean[rows][cols];
                cursor = 0;
                pageUsed = false;
            }
            int pos = findFit(occ, cursor, w, h);
            if (pos < 0) {
                page++;
                occ = new boolean[rows][cols];
                cursor = 0;
                pos = findFit(occ, 0, w, h);
            }
            int x = pos % cols;
            int y = pos / cols;
            for (int yy = y; yy < y + h; yy++) {
                for (int xx = x; xx < x + w; xx++) occ[yy][xx] = true;
            }
            placements[i] = new Placement(page, x, y, w, h);
            cursor = pos + w;
            pageUsed = true;
        }
        pageCount = n == 0 ? 1 : page + 1;
    }

    private int findFit(boolean[][] occ, int from, int w, int h) {
        for (int pos = Math.max(0, from); pos < rows * cols; pos++) {
            int x = pos % cols;
            int y = pos / cols;
            if (x + w > cols || y + h > rows) continue;
            boolean free = true;
            for (int yy = y; yy < y + h && free; yy++) {
                for (int xx = x; xx < x + w; xx++) {
                    if (occ[yy][xx]) {
                        free = false;
                        break;
                    }
                }
            }
            if (free) return pos;
        }
        return -1;
    }

    private void refreshPages() {
        if (rows <= 0) return;
        computePlacements();
        int needed = pageCount + (extraPage ? 1 : 0);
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
        bindCell(v, icon, label, badge, showLabels);
    }

    /** Folder contents always show names. */
    private void bindCell(View v, Bitmap icon, String label, int badge, boolean withLabel) {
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
        tv.setVisibility(withLabel ? View.VISIBLE : View.GONE);
        addPressMotion(v);
        v.setContentDescription(badge > 0 ? label + ", " + badge + " notifications" : label);

        TextView b = v.findViewById(R.id.badge);
        ViewGroup.LayoutParams bl = b.getLayoutParams();
        if (badge <= 0 || "off".equals(badgeMode)) {
            b.setVisibility(View.GONE);
        } else if ("numbers".equals(badgeMode)) {
            b.setVisibility(View.VISIBLE);
            b.setText(badge > 99 ? "99+" : String.valueOf(badge));
            bl.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            bl.height = dp(18);
            b.setLayoutParams(bl);
            b.setMinWidth(dp(18));
            b.setPadding(dp(4), 0, dp(4), 0);
        } else {
            b.setVisibility(View.VISIBLE);
            b.setText("");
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
        if (h.isApp()) return badgeFor(h.app);
        if (!h.isFolder()) return 0;
        int sum = 0;
        for (AppItem a : h.folderApps) sum += badgeFor(a);
        return sum;
    }

    private void onBadgesChanged() {
        if (isDestroyed() || dragSource >= 0) return;
        if (rows > 0) pages.notifyDataSetChanged();
        resultsAdapter.notifyDataSetChanged();
        updateSuggestions();
    }

    private void bindPage(CellLayout cl, int page) {
        cl.removeAllViews();
        cl.setGrid(cols, Math.max(1, rows));
        for (int i = 0; i < placements.length && i < home.size(); i++) {
            Placement p = placements[i];
            if (p == null || p.page != page) continue;
            final int index = i;
            HomeItem item = home.get(i);
            View v;
            if (item.isWidget()) {
                LauncherWidgetHost.WidgetView wv = widgetView(item);
                if (wv == null) continue;
                wv.onLongPress = () -> onItemLongPress(wv, index);
                sizeWidget(wv, p.w, p.h);
                v = wv;
            } else {
                v = makeCell(cl);
                bindCell(v, item.icon(), item.label(), badgeFor(item));
                v.setOnClickListener(x -> onHomeItemClick(index));
                v.setOnLongClickListener(x -> {
                    onItemLongPress(x, index);
                    return true;
                });
            }
            v.setTag(index);
            if (i == dragSource) {
                v.setAlpha(0.25f);
                dragView = v;
            } else {
                v.setAlpha(1f);
            }
            cl.addView(v, new CellLayout.LayoutParams(p.x, p.y, p.w, p.h));
        }
        cl.setOnLongClickListener(x -> {
            int[] loc = new int[2];
            cl.getLocationOnScreen(loc);
            showHomeMenu((int) cl.lastX + loc[0], (int) cl.lastY + loc[1]);
            return true;
        });
    }

    private void onItemLongPress(View v, int index) {
        if (lockLayout) showItemMenu(v, index);
        else startDrag(v, index);
    }

    private View viewForIndex(int index) {
        CellLayout cl = pages.pageAt(pager.getCurrentItem());
        if (cl == null) return null;
        for (int i = 0; i < cl.getChildCount(); i++) {
            View c = cl.getChildAt(i);
            if (c.getTag() instanceof Integer && (Integer) c.getTag() == index) return c;
        }
        return null;
    }

    // ================= Widgets =================

    private LauncherWidgetHost.WidgetView widgetView(HomeItem item) {
        LauncherWidgetHost.WidgetView v = widgetViews.get(item.widgetId);
        if (v == null) {
            AppWidgetProviderInfo info = widgetManager.getAppWidgetInfo(item.widgetId);
            if (info == null) return null;
            try {
                v = (LauncherWidgetHost.WidgetView) widgetHost.createView(
                        getApplicationContext(), item.widgetId, info);
            } catch (Exception e) {
                return null;
            }
            widgetViews.put(item.widgetId, v);
        }
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        return v;
    }

    private void sizeWidget(AppWidgetHostView v, int spanX, int spanY) {
        float density = getResources().getDisplayMetrics().density;
        int cellW = (pagerHost.getWidth() - dp(12)) / Math.max(1, cols);
        int cellH = pagerHost.getHeight() / Math.max(1, rows);
        if (cellW <= 0 || cellH <= 0) return;
        float wDp = cellW * spanX / density;
        float hDp = cellH * spanY / density;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                v.updateAppWidgetSize(new Bundle(), Collections.singletonList(new SizeF(wDp, hDp)));
            } else {
                updateWidgetSizeLegacy(v, (int) wDp, (int) hDp);
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void updateWidgetSizeLegacy(AppWidgetHostView v, int w, int h) {
        v.updateAppWidgetSize(null, w, h, w, h);
    }

    private int[] defaultSpan(AppWidgetProviderInfo info) {
        int cellW = Math.max(1, (pagerHost.getWidth() - dp(12)) / Math.max(1, cols));
        int cellH = Math.max(1, pagerHost.getHeight() / Math.max(1, rows));
        int sx = 0, sy = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            sx = info.targetCellWidth;
            sy = info.targetCellHeight;
        }
        if (sx <= 0) sx = (int) Math.ceil(info.minWidth / (double) cellW);
        if (sy <= 0) sy = (int) Math.ceil(info.minHeight / (double) cellH);
        sx = Math.max(1, Math.min(sx, cols));
        sy = Math.max(1, Math.min(sy, Math.max(1, rows)));
        return new int[]{sx, sy};
    }

    private void showWidgetPicker() {
        closeSearch();
        final PackageManager pm = getPackageManager();
        List<AppWidgetProviderInfo> list = new ArrayList<>(widgetManager.getInstalledProviders());
        if (list.isEmpty()) {
            Toast.makeText(this, "No widgets available", Toast.LENGTH_SHORT).show();
            return;
        }
        final Map<String, String> appNames = new HashMap<>();
        final Map<AppWidgetProviderInfo, String> labels = new HashMap<>();
        for (AppWidgetProviderInfo info : list) {
            String pkg = info.provider.getPackageName();
            if (!appNames.containsKey(pkg)) {
                String name = pkg;
                try {
                    name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                } catch (PackageManager.NameNotFoundException ignored) {
                }
                appNames.put(pkg, name);
            }
            labels.put(info, info.loadLabel(pm));
        }
        final Collator collator = Collator.getInstance();
        Collections.sort(list, (a, b) -> {
            int c = collator.compare(appNames.get(a.provider.getPackageName()),
                    appNames.get(b.provider.getPackageName()));
            return c != 0 ? c : collator.compare(labels.get(a), labels.get(b));
        });

        final Dialog dialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(0xFF000000);
        box.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(20), dp(8));
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setOnClickListener(v -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = new TextView(this);
        title.setText("Widgets");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(12);
        header.addView(title, tlp);
        box.addView(header);

        ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(0x22FFFFFF));
        lv.setDividerHeight(1);
        final Map<AppWidgetProviderInfo, Drawable> previews = new HashMap<>();
        lv.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return list.size(); }
            @Override public Object getItem(int position) { return list.get(position); }
            @Override public long getItemId(int position) { return position; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                AppWidgetProviderInfo info = list.get(position);
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(20), dp(14), dp(20), dp(14));
                ImageView iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Drawable d = previews.get(info);
                if (d == null) {
                    try {
                        d = info.loadPreviewImage(MainActivity.this, 0);
                        if (d == null) d = info.loadIcon(MainActivity.this, 0);
                    } catch (Exception e) {
                        d = null;
                    }
                    if (d != null) previews.put(info, d);
                }
                iv.setImageDrawable(d);
                row.addView(iv, new LinearLayout.LayoutParams(dp(96), dp(72)));

                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView l1 = new TextView(MainActivity.this);
                l1.setText(labels.get(info));
                l1.setTextColor(Color.WHITE);
                l1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                TextView l2 = new TextView(MainActivity.this);
                int[] span = defaultSpan(info);
                l2.setText(appNames.get(info.provider.getPackageName()) + "  ·  " + span[0] + " × " + span[1]);
                l2.setTextColor(0xFF9AA0A6);
                l2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                texts.addView(l1);
                texts.addView(l2);
                LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                xlp.leftMargin = dp(18);
                row.addView(texts, xlp);
                return row;
            }
        });
        lv.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            addWidget(list.get(position));
        });
        box.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        dialog.setContentView(box);
        dialog.show();
    }

    private void addWidget(AppWidgetProviderInfo info) {
        int id = widgetHost.allocateAppWidgetId();
        pendingWidgetId = id;
        pendingWidgetInfo = info;
        pendingWidgetPage = pager.getCurrentItem();
        boolean ok;
        try {
            ok = widgetManager.bindAppWidgetIdIfAllowed(id, info.getProfile(), info.provider, null);
        } catch (Exception e) {
            ok = false;
        }
        if (ok) {
            configureOrPlaceWidget();
        } else {
            Intent i = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile());
            try {
                startActivityForResult(i, REQ_BIND_WIDGET);
            } catch (Exception e) {
                cancelPendingWidget();
                Toast.makeText(this, "Can't add this widget", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void configureOrPlaceWidget() {
        if (pendingWidgetInfo != null && pendingWidgetInfo.configure != null) {
            try {
                widgetHost.startAppWidgetConfigureActivityForResult(this, pendingWidgetId, 0,
                        REQ_CONFIGURE_WIDGET, null);
                return;
            } catch (Exception ignored) {
            }
        }
        placePendingWidget();
    }

    private void placePendingWidget() {
        if (pendingWidgetId < 0 || pendingWidgetInfo == null) return;
        int[] span = defaultSpan(pendingWidgetInfo);
        HomeItem w = HomeItem.widget(pendingWidgetId, pendingWidgetInfo.provider, span[0], span[1]);
        // Put it after the last item of the page that was open.
        int insert = 0;
        for (int i = 0; i < placements.length; i++) {
            if (placements[i] != null && placements[i].page <= pendingWidgetPage) insert = i + 1;
        }
        insert = Math.min(insert, home.size());
        home.add(insert, w);
        pendingWidgetId = -1;
        pendingWidgetInfo = null;
        layoutChanged();
        Toast.makeText(this, "Widget added. Long-press it to move, resize or remove.",
                Toast.LENGTH_SHORT).show();
    }

    private void cancelPendingWidget() {
        if (pendingWidgetId >= 0) widgetHost.deleteAppWidgetId(pendingWidgetId);
        pendingWidgetId = -1;
        pendingWidgetInfo = null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BIND_WIDGET) {
            if (resultCode == RESULT_OK) configureOrPlaceWidget();
            else cancelPendingWidget();
        } else if (requestCode == REQ_CONFIGURE_WIDGET) {
            if (resultCode == RESULT_OK) placePendingWidget();
            else cancelPendingWidget();
        }
    }

    private void resizeWidget(HomeItem w) {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(16), dp(16), dp(16), dp(8));
        final NumberPicker wp = new NumberPicker(this);
        wp.setMinValue(1);
        wp.setMaxValue(cols);
        wp.setValue(Math.min(w.spanX, cols));
        final NumberPicker hp = new NumberPicker(this);
        hp.setMinValue(1);
        hp.setMaxValue(Math.max(1, rows));
        hp.setValue(Math.min(w.spanY, Math.max(1, rows)));
        TextView by = new TextView(this);
        by.setText("  ×  ");
        by.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        box.addView(column("Width", wp));
        box.addView(by);
        box.addView(column("Height", hp));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Resize widget")
                .setView(box)
                .setPositiveButton("OK", (d, x) -> {
                    w.spanX = wp.getValue();
                    w.spanY = hp.getValue();
                    layoutChanged();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private View column(String label, NumberPicker picker) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = new TextView(this);
        t.setText(label);
        col.addView(t);
        col.addView(picker);
        return col;
    }

    private void removeWidget(HomeItem w) {
        home.remove(w);
        LauncherWidgetHost.WidgetView v = widgetViews.remove(w.widgetId);
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        widgetHost.deleteAppWidgetId(w.widgetId);
        layoutChanged();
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

    /** Merges the saved Home screen layout with the installed apps and widgets. */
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
                    String t = o.optString("t");
                    HomeItem item = null;
                    if ("f".equals(t)) {
                        JSONArray keys = o.getJSONArray("a");
                        List<AppItem> list = new ArrayList<>();
                        for (int j = 0; j < keys.length(); j++) {
                            String k = keys.getString(j);
                            AppItem a = apps.get(k);
                            if (a != null && !hidden.contains(k) && placed.add(k)) list.add(a);
                        }
                        if (list.size() >= 2) item = HomeItem.folder(o.optString("n", "Folder"), list);
                        else if (list.size() == 1) item = HomeItem.app(list.get(0));
                    } else if ("w".equals(t)) {
                        int id = o.getInt("id");
                        AppWidgetProviderInfo info = widgetManager.getAppWidgetInfo(id);
                        if (info != null) {
                            item = HomeItem.widget(id, info.provider, o.optInt("sx", 2), o.optInt("sy", 2));
                        } else {
                            widgetHost.deleteAppWidgetId(id);
                            widgetViews.remove(id);
                        }
                    } else {
                        String k = o.getString("k");
                        AppItem a = apps.get(k);
                        if (a != null && !hidden.contains(k) && placed.add(k)) item = HomeItem.app(a);
                    }
                    if (item != null) {
                        item.newPage = o.optBoolean("np", false);
                        out.add(item);
                    }
                }
            } catch (JSONException ignored) {
            }
        }

        // New installs (or everything on first run) go at the end.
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
        if (isSearchOpen()) applyFilter();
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
                } else if (h.isWidget()) {
                    o.put("t", "w");
                    o.put("id", h.widgetId);
                    o.put("sx", h.spanX);
                    o.put("sy", h.spanY);
                } else {
                    o.put("t", "a");
                    o.put("k", h.app.key());
                }
                if (h.newPage) o.put("np", true);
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
        else if (item.isApp()) launch(item.app);
    }

    private void launch(AppItem item) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(item.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            countLaunch(item);
            if (isSearchOpen()) main.postDelayed(this::closeSearch, 400);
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
        if (home.contains(folder)) {
            title.setOnClickListener(v -> {
                dialog.dismiss();
                renameFolder(folder);
            });
        }
        box.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int fCols = 4;
        int fRows = (folder.folderApps.size() + fCols - 1) / fCols;
        int cellH = dp(iconDp + 40);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxVisibleRows = Math.max(2, (int) (screenH * 0.65f) / cellH);
        CellLayout grid = new CellLayout(this);
        grid.setGrid(fCols, Math.max(1, fRows));
        for (AppItem a : folder.folderApps) {
            View cell = makeCell(grid);
            bindCell(cell, a.icon, a.label, badgeFor(a), true);
            cell.setOnClickListener(v -> {
                dialog.dismiss();
                launch(a);
            });
            cell.setOnLongClickListener(v -> {
                if (lockLayout || !home.contains(folder)) showFolderAppMenu(v, folder, a, dialog);
                else startFolderDrag(v, folder, a, dialog);
                return true;
            });
            grid.addView(cell);
        }
        box.setOnDragListener((v, e) -> onFolderDrag(e, grid, folder, dialog));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, fRows * cellH));
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(fRows, maxVisibleRows) * cellH));

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.9f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!motion) w.setWindowAnimations(0);
        }
        dialog.show();
        if (motion) {
            box.setScaleX(0.8f);
            box.setScaleY(0.8f);
            box.setAlpha(0f);
            box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    // ---- Drag inside a folder: drop on another spot to reorder, drag outside to move it out ----

    private void startFolderDrag(View v, HomeItem folder, AppItem app, Dialog dialog) {
        dismissPopup();
        folderDragFolder = folder;
        folderDragApp = app;
        folderDragView = v;
        folderDragDialog = dialog;
        folderDragLeft = false;
        folderDragMoved = false;
        folderDragNoMove = false;
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        boolean ok;
        try {
            ok = v.startDragAndDrop(ClipData.newPlainText("folder-app", app.label),
                    new View.DragShadowBuilder(v), null, 0);
        } catch (Exception e) {
            ok = false;
        }
        if (ok) {
            v.setAlpha(0.25f);
        } else {
            clearFolderDrag();
            showFolderAppMenu(v, folder, app, dialog);
        }
    }

    private boolean onFolderDrag(DragEvent e, CellLayout grid, HomeItem folder, Dialog dialog) {
        if (folderDragApp == null || folderDragFolder != folder) {
            return false;
        }
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
            case DragEvent.ACTION_DRAG_LOCATION:
            case DragEvent.ACTION_DRAG_ENTERED:
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                if (!folderDragLeft) leaveFolderDuringDrag();
                return true;
            case DragEvent.ACTION_DROP: {
                View box = (View) grid.getParent().getParent();
                int[] b = new int[2];
                int[] g = new int[2];
                box.getLocationOnScreen(b);
                grid.getLocationOnScreen(g);
                int cell = grid.cellAt(e.getX() + b[0] - g[0], e.getY() + b[1] - g[1]);
                int from = folder.folderApps.indexOf(folderDragApp);
                if (cell < 0 || cell == from || from < 0) {
                    folderDragNoMove = cell == from;
                } else {
                    folder.folderApps.remove(from);
                    folder.folderApps.add(Math.min(cell, folder.folderApps.size()), folderDragApp);
                    folderDragMoved = true;
                }
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED:
                if (!folderDragLeft) {
                    if (folderDragView != null) folderDragView.setAlpha(1f);
                    if (folderDragMoved) {
                        layoutChanged();
                        dialog.dismiss();
                        openFolder(folder);
                    } else if (folderDragNoMove && folderDragView != null) {
                        showFolderAppMenu(folderDragView, folder, folderDragApp, dialog);
                    }
                } else {
                    dialog.dismiss();
                }
                clearFolderDrag();
                return true;
        }
        return true;
    }

    /** The app was dragged out of the folder: it becomes a Home screen drag. */
    private void leaveFolderDuringDrag() {
        folderDragLeft = true;
        HomeItem folder = folderDragFolder;
        AppItem app = folderDragApp;
        Window w = folderDragDialog.getWindow();
        if (w != null) {
            // Hide the folder but keep its window until the drag ends.
            WindowManager.LayoutParams a = w.getAttributes();
            a.alpha = 0f;
            a.dimAmount = 0f;
            w.setAttributes(a);
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        }
        int fi = home.indexOf(folder);
        if (fi < 0) return;
        folder.folderApps.remove(app);
        HomeItem moved = HomeItem.app(app);
        home.add(fi + 1, moved);
        if (folder.folderApps.size() == 1) {
            HomeItem only = HomeItem.app(folder.folderApps.get(0));
            only.newPage = folder.newPage;
            home.set(fi, only);
        } else if (folder.folderApps.isEmpty()) {
            home.remove(fi);
        }
        layoutChanged();
        dragSource = home.indexOf(moved);
        dragView = viewForIndex(dragSource);
        if (dragView != null) dragView.setAlpha(0.25f);
        dragChanged = true;
        dragNoMove = false;
    }

    private void clearFolderDrag() {
        folderDragFolder = null;
        folderDragApp = null;
        folderDragView = null;
        folderDragDialog = null;
        folderDragLeft = false;
        folderDragMoved = false;
        folderDragNoMove = false;
    }

    private void showFolderAppMenu(View anchor, HomeItem folder, AppItem app, Dialog dialog) {
        ActionPopup menu = new ActionPopup(this);
        menu.add(R.drawable.ic_popup, "Open in pop-up window", () -> {
            dialog.dismiss();
            launchPopup(app);
        });
        if (!lockLayout && home.contains(folder)) {
            menu.add(R.drawable.ic_folder, "Move out of folder", () -> {
                dialog.dismiss();
                int fi = home.indexOf(folder);
                if (fi < 0) return;
                folder.folderApps.remove(app);
                home.add(fi + 1, HomeItem.app(app));
                if (folder.folderApps.size() == 1) {
                    HomeItem only = HomeItem.app(folder.folderApps.get(0));
                    only.newPage = folder.newPage;
                    home.set(fi, only);
                } else if (folder.folderApps.isEmpty()) {
                    home.remove(fi);
                }
                layoutChanged();
            });
        }
        menu.add(R.drawable.ic_info, "App info", () -> {
            dialog.dismiss();
            openAppInfo(app);
        });
        if (showUninstall) {
            menu.add(R.drawable.ic_delete, "Uninstall", () -> {
                dialog.dismiss();
                uninstall(app);
            });
        }
        Window w = dialog.getWindow();
        showPopup(menu, w != null ? w.getDecorView() : root, anchor);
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
        dismissPopup();
        dragSource = index;
        dragView = v;
        dragChanged = false;
        dragNoMove = false;
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        ClipData data = ClipData.newPlainText("home-item", String.valueOf(index));
        boolean ok;
        try {
            ok = v.startDragAndDrop(data, new View.DragShadowBuilder(v), null, 0);
        } catch (Exception e) {
            ok = false;
        }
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
                return dragSource >= 0 || folderDragApp != null;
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

    private Target targetAt(float hx, float hy) {
        int page = pager.getCurrentItem();
        CellLayout cl = pages.pageAt(page);
        if (cl == null || rows <= 0) return null;
        int[] a = new int[2];
        int[] b = new int[2];
        pagerHost.getLocationOnScreen(a);
        cl.getLocationOnScreen(b);
        float x = hx + a[0] - b[0];
        float y = hy + a[1] - b[1];
        int cell = cl.cellAt(x, y);
        if (cell < 0) return null;
        int cx = cell % cols;
        int cy = cell / cols;

        Target t = new Target();
        t.page = page;
        t.cell = cell;
        t.insertIndex = home.size();
        boolean insertFound = false;
        for (int i = 0; i < placements.length; i++) {
            Placement p = placements[i];
            if (p == null) continue;
            if (p.page == page && cx >= p.x && cx < p.x + p.w && cy >= p.y && cy < p.y + p.h) {
                t.index = i;
            }
            if (!insertFound && (p.page > page || (p.page == page && p.y * cols + p.x > cell))) {
                t.insertIndex = i;
                insertFound = true;
            }
        }
        if (t.index >= 0) {
            Placement p = placements[t.index];
            t.nearIcon = p.w == 1 && p.h == 1 && cl.isNearIcon(cell, x, y, dp(6), iconPx);
        }
        return t;
    }

    private boolean canMakeFolder(int src, Target t) {
        if (t == null || t.index < 0 || !t.nearIcon || t.index == src) return false;
        if (src < 0 || src >= home.size() || t.index >= home.size()) return false;
        return home.get(src).isApp() && !home.get(t.index).isWidget();
    }

    private void updateHover(float x, float y) {
        Target t = targetAt(x, y);
        setHover(canMakeFolder(dragSource, t) ? viewForIndex(t.index) : null);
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
        Target t = targetAt(x, y);
        if (t == null) return;
        if (t.index == src) {
            dragNoMove = true;
            return;
        }
        HomeItem s = home.get(src);

        if (canMakeFolder(src, t)) {
            HomeItem tg = home.get(t.index);
            removeKeepingPages(src);
            if (tg.isFolder()) {
                tg.folderApps.add(s.app);
            } else {
                int ti = home.indexOf(tg);
                HomeItem f = HomeItem.folder("Folder", Arrays.asList(tg.app, s.app));
                f.newPage = tg.newPage;
                home.set(ti, f);
            }
        } else if (t.index >= 0) {
            // Dropped on another item: take its place.
            int target = t.index;
            HomeItem tg = home.get(target);
            removeKeepingPages(src);
            int ti = home.indexOf(tg);
            if (src < target) ti++;
            s.newPage = false;
            home.add(Math.max(0, Math.min(ti, home.size())), s);
        } else {
            // Dropped on an empty cell.
            boolean emptyPage = t.page >= pageCount;
            int ins = t.insertIndex;
            HomeItem before = ins < home.size() ? home.get(ins) : null;
            removeKeepingPages(src);
            int at = before == null ? home.size() : home.indexOf(before);
            if (at < 0) at = home.size();
            s.newPage = emptyPage;
            home.add(at, s);
        }
        dragChanged = true;
    }

    /** Removes an item; if it started a page, the next item on that page starts it instead. */
    private void removeKeepingPages(int index) {
        HomeItem it = home.get(index);
        if (it.newPage && index + 1 < home.size() && index + 1 < placements.length
                && placements[index + 1] != null && placements[index] != null
                && placements[index + 1].page == placements[index].page) {
            home.get(index + 1).newPage = true;
        }
        home.remove(index);
    }

    private void finishDrag() {
        cancelEdge();
        setHover(null);
        if (dragView != null) {
            dragView.setAlpha(1f);
            dragView.setScaleX(1f);
            dragView.setScaleY(1f);
        }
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

    private void showPopup(ActionPopup menu, View parent, View anchor) {
        dismissPopup();
        menu.animated(motion);
        popup = menu.showAt(parent, anchor);
    }

    private void dismissPopup() {
        if (popup != null && popup.isShowing()) popup.dismiss();
        popup = null;
    }

    private void showItemMenu(View anchor, int index) {
        if (index < 0 || index >= home.size()) return;
        HomeItem item = home.get(index);
        ActionPopup menu = new ActionPopup(this);
        if (item.isFolder()) {
            menu.add(R.drawable.ic_edit, "Rename", () -> renameFolder(item));
            if (!lockLayout) {
                menu.add(R.drawable.ic_folder, "Ungroup folder", () -> {
                    int fi = home.indexOf(item);
                    if (fi < 0) return;
                    home.remove(fi);
                    List<HomeItem> apps = new ArrayList<>();
                    for (AppItem a : item.folderApps) apps.add(HomeItem.app(a));
                    if (!apps.isEmpty()) apps.get(0).newPage = item.newPage;
                    home.addAll(fi, apps);
                    layoutChanged();
                });
            }
        } else if (item.isWidget()) {
            if (!lockLayout) {
                menu.add(R.drawable.ic_resize, "Resize", () -> resizeWidget(item));
                menu.add(R.drawable.ic_remove, "Remove widget", () -> removeWidget(item));
            } else {
                menu.add(R.drawable.ic_lock, "Layout is locked", () -> { });
            }
        } else {
            menu.add(R.drawable.ic_popup, "Open in pop-up window", () -> launchPopup(item.app));
            menu.add(R.drawable.ic_info, "App info", () -> openAppInfo(item.app));
            if (!lockLayout) menu.add(R.drawable.ic_remove, "Remove from Home", () -> hideApp(item.app));
            if (showUninstall) menu.add(R.drawable.ic_delete, "Uninstall", () -> uninstall(item.app));
        }
        showPopup(menu, root, anchor);
    }

    private void showSearchResultMenu(View anchor, AppItem app) {
        boolean hidden = prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()).contains(app.key());
        ActionPopup menu = new ActionPopup(this);
        menu.add(R.drawable.ic_popup, "Open in pop-up window", () -> launchPopup(app));
        menu.add(R.drawable.ic_info, "App info", () -> openAppInfo(app));
        if (hidden) menu.add(R.drawable.ic_add, "Add to Home screen", () -> unhideApp(app));
        if (showUninstall) menu.add(R.drawable.ic_delete, "Uninstall", () -> uninstall(app));
        showPopup(menu, root, anchor);
    }

    private void showHomeMenu(int screenX, int screenY) {
        if (isSearchOpen()) return;
        performHaptic();
        ActionPopup menu = new ActionPopup(this)
                .add(R.drawable.ic_settings, "Home settings", this::openSettings)
                .add(R.drawable.ic_widgets, "Widgets", this::showWidgetPicker)
                .add(R.drawable.ic_wallpaper, "Wallpapers", this::openWallpapers)
                .add(R.drawable.ic_recents, "Recent apps", this::showRecents)
                .add(R.drawable.ic_lock, lockLayout ? "Unlock layout" : "Lock layout", () -> {
                    lockLayout = !lockLayout;
                    prefs.edit().putBoolean("lock_layout", lockLayout).apply();
                    Toast.makeText(this, lockLayout
                            ? "Locked: icons and widgets can't be moved"
                            : "Unlocked: long-press and drag to move", Toast.LENGTH_SHORT).show();
                })
                .add(R.drawable.ic_motion, motion ? "Turn off motion" : "Turn on motion", () -> {
                    motion = !motion;
                    prefs.edit().putBoolean("motion", motion).apply();
                    applyMotion();
                    Toast.makeText(this, motion ? "Motion on" : "Motion off",
                            Toast.LENGTH_SHORT).show();
                });
        dismissPopup();
        menu.animated(motion);
        popup = menu.showAt(root, screenX, screenY);
    }

    /** Recently used apps (needs Usage access). */
    private void showRecents() {
        closeSearch();
        NavAccessibilityService a11y = NavAccessibilityService.instance;
        if (a11y != null) {
            a11y.showSwitcher();
            return;
        }
        if (!RecentApps.hasAccess(this)) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Recent apps")
                    .setMessage("To switch apps, turn on \"Draw Launcher Navigation\" in Accessibility "
                            + "(Home settings explains how), or allow \"Usage access\".")
                    .setPositiveButton("Accessibility", (d, w) -> openSafely(NavAccessibilityService.settingsIntent()))
                    .setNeutralButton("Usage access", (d, w) -> openSafely(RecentApps.accessSettings()))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        List<AppItem> list = new ArrayList<>();
        for (String pkg : RecentApps.packages(this, 12)) {
            for (AppItem a : installed.values()) {
                if (a.component.getPackageName().equals(pkg)) {
                    list.add(a);
                    break;
                }
            }
        }
        if (list.isEmpty()) {
            Toast.makeText(this, "No recent apps yet", Toast.LENGTH_SHORT).show();
            return;
        }
        openFolder(HomeItem.folder("Recent apps", list));
    }

    /** Opens an app in a floating (freeform) window where the phone supports it. */
    private void launchPopup(AppItem item) {
        boolean supported = getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
                || Settings.Global.getInt(getContentResolver(), "enable_freeform_support", 0) != 0;
        if (!supported) {
            Toast.makeText(this, "This phone does not allow pop-up windows for other apps. "
                    + "Turn on \"Floating window\" in Home settings instead.", Toast.LENGTH_LONG).show();
        }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        android.graphics.Rect bounds = new android.graphics.Rect(dm.widthPixels / 12, dm.heightPixels / 6,
                dm.widthPixels * 11 / 12, dm.heightPixels * 3 / 5);
        android.app.ActivityOptions options = android.app.ActivityOptions.makeBasic().setLaunchBounds(bounds);
        try {
            android.app.ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class)
                    .invoke(options, 5 /* freeform */);
        } catch (Throwable ignored) {
        }
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(item.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i, options.toBundle());
            countLaunch(item);
        } catch (Exception e) {
            launch(item);
        }
    }

    /** Page swipe effect and icon press feedback, only when Motion is on. */
    private void applyMotion() {
        if (motion) {
            pager.setPageTransformer((page, position) -> {
                float abs = Math.abs(position);
                page.setAlpha(1f - Math.min(1f, abs) * 0.5f);
                float scale = 1f - Math.min(1f, abs) * 0.12f;
                page.setScaleX(scale);
                page.setScaleY(scale);
            });
        } else {
            pager.setPageTransformer(null);
            for (int i = 0; i < pages.getItemCount(); i++) {
                CellLayout cl = pages.pageAt(i);
                if (cl != null) {
                    cl.setAlpha(1f);
                    cl.setScaleX(1f);
                    cl.setScaleY(1f);
                }
            }
        }
    }

    @SuppressWarnings("ClickableViewAccessibility")
    private void addPressMotion(View v) {
        v.setOnTouchListener((view, ev) -> {
            if (!motion) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                    break;
            }
            return false;
        });
    }

    private void performHaptic() {
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void openWallpapers() {
        try {
            startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SET_WALLPAPER), "Choose wallpaper"));
        } catch (Exception e) {
            Toast.makeText(this, "Can't open wallpaper picker", Toast.LENGTH_SHORT).show();
        }
    }

    private void hideApp(AppItem app) {
        Set<String> s = new HashSet<>(prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()));
        s.add(app.key());
        prefs.edit().putStringSet(KEY_HIDDEN, s).apply();
        for (int i = 0; i < home.size(); i++) {
            if (home.get(i).isApp() && home.get(i).app == app) {
                removeKeepingPages(i);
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
                if (isSearchOpen()) applyFilter();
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
        dismissPopup();
        searchBar.setVisibility(View.VISIBLE);
        results.setVisibility(View.VISIBLE);
        applyFilter();
        search.setFocusable(true);
        search.setFocusableInTouchMode(true);
        search.requestFocus();
        root.requestApplyInsets();
        if (showImeRunnable != null) main.removeCallbacks(showImeRunnable);
        showImeRunnable = () -> {
            if (!isSearchOpen()) return;
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
        };
        main.postDelayed(showImeRunnable, 120);
    }

    private void closeSearch() {
        if (showImeRunnable != null) main.removeCallbacks(showImeRunnable);
        showImeRunnable = null;
        boolean wasOpen = isSearchOpen();
        searchBar.setVisibility(View.GONE);
        results.setVisibility(View.GONE);
        if (search.length() > 0) search.setText("");
        search.clearFocus();
        search.setFocusable(false);
        search.setFocusableInTouchMode(false);
        hideKeyboard();
        if (wasOpen) root.requestApplyInsets();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
            imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
    }

    private boolean isSearchOpen() {
        return searchBar != null && searchBar.getVisibility() == View.VISIBLE;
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
                if (isSearchOpen() || "none".equals(doubleTap) || isOverItem(e)) return false;
                runGesture(doubleTap);
                return true;
            }
        });
    }

    private boolean isOverItem(MotionEvent e) {
        CellLayout cl = pages.pageAt(pager.getCurrentItem());
        if (cl == null) return true;
        int[] loc = new int[2];
        cl.getLocationOnScreen(loc);
        float x = e.getRawX() - loc[0];
        float y = e.getRawY() - loc[1];
        if (y < 0 || y > cl.getHeight()) return true;
        return cl.childAt(x, y) != null;
    }

    private void runGesture(String action) {
        switch (action) {
            case "notifications": expandNotifications(); break;
            case "search": openSearch(); break;
            case "settings": openSettings(); break;
            case "recents": showRecents(); break;
            case "black": FloatingService.blackScreen(this); break;
            case "lock":
                NavAccessibilityService a11y = NavAccessibilityService.instance;
                if (a11y == null || !a11y.lockScreen()) {
                    Toast.makeText(this, "Turn on \"Draw Launcher Navigation\" in Home settings to lock the screen",
                            Toast.LENGTH_LONG).show();
                }
                break;
            default: break;
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (gestures != null && dragSource < 0 && folderDragApp == null) gestures.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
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
            dismissPopup();
            closeSearch();
            pager.setCurrentItem(0, true);
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        // A launcher never closes on Back.
        if (popup != null && popup.isShowing()) dismissPopup();
        else if (isSearchOpen()) closeSearch();
        else if (pager.getCurrentItem() > 0) pager.setCurrentItem(0, true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        BadgeService.setListener(null);
        cancelEdge();
        dismissPopup();
        if (packageReceiver != null) {
            try {
                unregisterReceiver(packageReceiver);
            } catch (IllegalArgumentException ignored) {
            }
        }
        executor.shutdownNow();
    }
}
