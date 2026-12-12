package com.drawlauncher.app;

import android.app.Activity;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.PopupMenu;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Launcher na walang app drawer: lahat ng app ay nasa iisang home screen.
 */
public class MainActivity extends Activity {

    private static final String PREFS = "launcher";
    private static final String KEY_PINNED = "pinned";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_COLUMNS = "columns";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> iconCache = new HashMap<>();

    private GridView grid;
    private EditText search;
    private View clear;
    private View menuAnchor;
    private AppAdapter adapter;
    private SharedPreferences prefs;
    private List<AppItem> allApps = new ArrayList<>();
    private BroadcastReceiver packageReceiver;
    private int loadGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        setupEdgeToEdge();

        grid = findViewById(R.id.grid);
        search = findViewById(R.id.search);
        clear = findViewById(R.id.clear);
        menuAnchor = findViewById(R.id.menu_anchor);

        adapter = new AppAdapter(getLayoutInflater());
        grid.setAdapter(adapter);
        grid.setNumColumns(prefs.getInt(KEY_COLUMNS, 5));

        grid.setOnItemClickListener((parent, view, position, id) ->
                launch(adapter.getItem(position)));
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            showAppMenu(view, adapter.getItem(position));
            return true;
        });

        setupGestures();
        setupSearch();
        registerPackageReceiver();
        loadApps();
    }

    // ---------- Itsura ----------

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

    // ---------- Pagkuha ng mga app ----------

    private void loadApps() {
        final int generation = ++loadGeneration;
        final int iconSize = Math.round(58 * getResources().getDisplayMetrics().density);
        final Set<String> pinned = new HashSet<>(prefs.getStringSet(KEY_PINNED, Collections.emptySet()));
        final Set<String> hidden = new HashSet<>(prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()));
        final PackageManager pm = getPackageManager();
        final String self = getPackageName();

        executor.execute(() -> {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
            List<AppItem> list = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (ResolveInfo ri : infos) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (self.equals(pkg)) continue;
                ComponentName cn = new ComponentName(pkg, ri.activityInfo.name);
                String key = cn.flattenToString();
                if (!seen.add(key)) continue;

                CharSequence l = ri.loadLabel(pm);
                String label = l == null ? pkg : l.toString().trim();

                long updated = 0;
                try {
                    updated = pm.getPackageInfo(pkg, 0).lastUpdateTime;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
                String cacheKey = key + "@" + updated + "@" + iconSize;
                Bitmap icon;
                synchronized (iconCache) {
                    icon = iconCache.get(cacheKey);
                }
                if (icon == null) {
                    try {
                        icon = IconUtil.round(ri.loadIcon(pm), iconSize);
                    } catch (Exception e) {
                        icon = IconUtil.round(pm.getDefaultActivityIcon(), iconSize);
                    }
                    synchronized (iconCache) {
                        iconCache.put(cacheKey, icon);
                    }
                }
                AppItem item = new AppItem(cn, label, icon);
                item.pinned = pinned.contains(key);
                item.hidden = hidden.contains(key);
                list.add(item);
            }
            final Collator collator = Collator.getInstance();
            collator.setStrength(Collator.PRIMARY);
            Collections.sort(list, (a, b) -> {
                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                return collator.compare(a.label, b.label);
            });
            main.post(() -> {
                if (generation != loadGeneration || isDestroyed()) return;
                allApps = list;
                applyFilter();
            });
        });
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<AppItem> shown = new ArrayList<>();
        if (q.isEmpty()) {
            for (AppItem a : allApps) if (!a.hidden) shown.add(a);
        } else {
            // Unahin ang nagsisimula sa hinahanap, saka ang naglalaman nito (kasama ang nakatago).
            List<AppItem> contains = new ArrayList<>();
            for (AppItem a : allApps) {
                if (a.searchKey.startsWith(q)) shown.add(a);
                else if (a.searchKey.contains(q)) contains.add(a);
            }
            shown.addAll(contains);
        }
        adapter.setItems(shown);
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

    // ---------- Pagbukas ng app ----------

    private void launch(AppItem item) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(item.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            if (search.length() > 0) main.postDelayed(this::resetHome, 400);
        } catch (Exception e) {
            Toast.makeText(this, "Hindi mabuksan ang " + item.label, Toast.LENGTH_SHORT).show();
            loadApps();
        }
    }

    // ---------- Paghahanap ----------

    private void setupSearch() {
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                applyFilter();
                grid.setSelection(0);
            }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_NULL) {
                String q = search.getText().toString().trim();
                if (q.isEmpty()) return true;
                List<AppItem> items = adapter.getItems();
                if (items.size() == 1) launch(items.get(0));
                else webSearch(q);
                return true;
            }
            return false;
        });
        clear.setOnClickListener(v -> search.setText(""));
        findViewById(R.id.mic).setOnClickListener(v -> voiceSearch());
    }

    private void webSearch(String q) {
        Intent i = new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException e2) {
                Toast.makeText(this, "Walang browser", Toast.LENGTH_SHORT).show();
            }
        }
        main.postDelayed(this::resetHome, 400);
    }

    private void voiceSearch() {
        try {
            startActivity(new Intent(RecognizerIntent.ACTION_WEB_SEARCH)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VOICE_COMMAND)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException e2) {
                Toast.makeText(this, "Walang voice search sa phone na ito", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showKeyboard() {
        search.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    private void resetHome() {
        if (search.length() > 0) search.setText("");
        hideKeyboard();
    }

    // ---------- Mga galaw (gestures) ----------

    private void setupGestures() {
        final GestureDetector detector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public void onLongPress(MotionEvent e) {
                        int pos = grid.pointToPosition((int) e.getX(), (int) e.getY());
                        if (pos == GridView.INVALID_POSITION) {
                            float[] loc = toRoot(grid, e.getX(), e.getY());
                            showHomeMenu(loc[0], loc[1]);
                        }
                    }

                    @Override
                    public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                        if (e1 == null) return false;
                        float dy = e2.getY() - e1.getY();
                        float dx = e2.getX() - e1.getX();
                        if (Math.abs(dy) < Math.abs(dx) * 1.5f || Math.abs(dy) < 120) return false;
                        if (dy > 0 && isGridAtTop()) {
                            expandNotifications();
                            return true;
                        }
                        if (dy < 0 && isGridAtBottom()) {
                            showKeyboard();
                            return true;
                        }
                        return false;
                    }
                });
        grid.setOnTouchListener((v, event) -> {
            detector.onTouchEvent(event);
            return false;
        });
    }

    private float[] toRoot(View v, float x, float y) {
        int[] a = new int[2];
        int[] b = new int[2];
        v.getLocationInWindow(a);
        findViewById(R.id.root).getLocationInWindow(b);
        return new float[]{x + a[0] - b[0], y + a[1] - b[1]};
    }

    private boolean isGridAtTop() {
        if (grid.getChildCount() == 0) return true;
        return grid.getFirstVisiblePosition() == 0
                && grid.getChildAt(0).getTop() >= grid.getPaddingTop() - 2;
    }

    private boolean isGridAtBottom() {
        int n = grid.getChildCount();
        if (n == 0) return true;
        return grid.getLastVisiblePosition() == adapter.getCount() - 1
                && grid.getChildAt(n - 1).getBottom() <= grid.getHeight() - grid.getPaddingBottom() + 2;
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

    // ---------- Mga menu ----------

    private void showAppMenu(View anchor, AppItem item) {
        PopupMenu menu = new PopupMenu(this, anchor);
        Menu m = menu.getMenu();
        m.add(0, 1, 0, item.pinned ? "Alisin sa itaas" : "Ilagay sa itaas");
        m.add(0, 2, 1, item.hidden ? "Ipakita sa home" : "Itago");
        m.add(0, 3, 2, "Impormasyon ng app");
        m.add(0, 4, 3, "I-uninstall");
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    toggleInSet(KEY_PINNED, item.key());
                    loadApps();
                    return true;
                case 2:
                    toggleInSet(KEY_HIDDEN, item.key());
                    if (!item.hidden) {
                        Toast.makeText(this, item.label + " ay itinago. Hanapin ito sa search.",
                                Toast.LENGTH_LONG).show();
                    }
                    loadApps();
                    return true;
                case 3:
                    openSafely(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", item.component.getPackageName(), null)));
                    return true;
                case 4:
                    openSafely(new Intent(Intent.ACTION_DELETE,
                            Uri.fromParts("package", item.component.getPackageName(), null)));
                    return true;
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
        m.add(0, 1, 0, "Palitan ang wallpaper");
        android.view.SubMenu cols = m.addSubMenu(0, 2, 1, "Bilang ng column");
        cols.add(0, 20, 0, "4 na column");
        cols.add(0, 21, 1, "5 na column");
        cols.add(0, 22, 2, "6 na column");
        boolean anyHidden = !prefs.getStringSet(KEY_HIDDEN, Collections.emptySet()).isEmpty();
        if (anyHidden) m.add(0, 3, 2, "Ipakita lahat ng nakatago");
        m.add(0, 4, 3, "Pumili ng default na launcher");
        m.add(0, 5, 4, "Settings ng phone");
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    try {
                        startActivity(Intent.createChooser(
                                new Intent(Intent.ACTION_SET_WALLPAPER), "Pumili ng wallpaper"));
                    } catch (Exception e) {
                        Toast.makeText(this, "Hindi mabuksan", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                case 20: setColumns(4); return true;
                case 21: setColumns(5); return true;
                case 22: setColumns(6); return true;
                case 3:
                    prefs.edit().remove(KEY_HIDDEN).apply();
                    loadApps();
                    return true;
                case 4:
                    openSafely(new Intent(Settings.ACTION_HOME_SETTINGS));
                    return true;
                case 5:
                    openSafely(new Intent(Settings.ACTION_SETTINGS));
                    return true;
            }
            return false;
        });
        menu.show();
    }

    private void setColumns(int n) {
        prefs.edit().putInt(KEY_COLUMNS, n).apply();
        grid.setNumColumns(n);
    }

    private void toggleInSet(String key, String value) {
        Set<String> s = new HashSet<>(prefs.getStringSet(key, Collections.emptySet()));
        if (!s.remove(value)) s.add(value);
        prefs.edit().putStringSet(key, s).apply();
    }

    private void openSafely(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(this, "Hindi mabuksan", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- Lifecycle ----------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pinindot ang Home habang nasa home na: bumalik sa itaas.
        if (Intent.ACTION_MAIN.equals(intent.getAction())) {
            resetHome();
            grid.smoothScrollToPosition(0);
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        // Ang launcher ay hindi dapat magsara sa Back.
        resetHome();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (packageReceiver != null) {
            try {
                unregisterReceiver(packageReceiver);
            } catch (IllegalArgumentException ignored) {
            }
        }
        executor.shutdownNow();
    }
}
