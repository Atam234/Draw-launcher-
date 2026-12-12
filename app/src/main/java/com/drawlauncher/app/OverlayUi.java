package com.drawlauncher.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The floating button, the floating window (app switcher + navigation buttons), the black screen
 * and the screen keep-alive. Shown either by the Accessibility service (works on every phone)
 * or by {@link FloatingService} with the "Display over other apps" permission.
 */
final class OverlayUi {

    interface Host {
        /** Recently used apps, newest first. Null if not available (needs permission). */
        List<String> recentPackages(int max);

        void requestRecentsAccess();

        /** Back / Home / Notifications / Lock buttons are available. */
        boolean canNavigate();

        void globalAction(int action);

        /** Called when the black screen closes, so the host can stop if nothing else is shown. */
        void onOverlayClosed();
    }

    static final int NAV_BACK = 1;
    static final int NAV_HOME = 2;
    static final int NAV_NOTIFICATIONS = 4;
    static final int NAV_LOCK = 8;

    private final Context ctx;
    private final Context themed;
    private final WindowManager wm;
    private final int type;
    private final Host host;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> icons = new HashMap<>();

    private View bubble;
    private WindowManager.LayoutParams bubbleLp;
    private View panel;
    private View black;
    private View keepOn;

    OverlayUi(Context ctx, int windowType, Host host) {
        this.ctx = ctx;
        this.themed = new ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault);
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        this.type = windowType;
        this.host = host;
        this.prefs = ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE);
    }

    boolean isBlackShowing() { return black != null; }
    boolean isBubbleShowing() { return bubble != null; }

    void destroy() {
        main.removeCallbacksAndMessages(null);
        remove(bubble);
        remove(panel);
        remove(black);
        remove(keepOn);
        bubble = panel = black = keepOn = null;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }

    private void remove(View v) {
        if (v == null) return;
        try {
            wm.removeView(v);
        } catch (Exception ignored) {
        }
    }

    private boolean add(View v, WindowManager.LayoutParams lp) {
        try {
            wm.addView(v, lp);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- Keep screen on (keep audio playing) ----------

    void setKeepOn(boolean on) {
        if (on && keepOn == null) {
            View v = new View(ctx);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.alpha = 0f;
            if (add(v, lp)) keepOn = v;
        } else if (!on && keepOn != null) {
            remove(keepOn);
            keepOn = null;
        }
    }

    // ---------- Black screen ----------

    void showBlack() {
        if (black != null) return;
        hidePanel();
        FrameLayout v = new FrameLayout(ctx);
        v.setBackgroundColor(Color.BLACK);
        TextView hint = new TextView(ctx);
        hint.setText("Black screen: audio keeps playing\nDouble-tap to wake");
        hint.setTextColor(0xFF5F6368);
        hint.setGravity(Gravity.CENTER);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        v.addView(hint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        main.postDelayed(() -> hint.animate().alpha(0f).setDuration(800).start(), 3000);

        final GestureDetector gd = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                hideBlack();
                host.onOverlayClosed();
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                hint.animate().cancel();
                hint.setAlpha(1f);
                hint.animate().alpha(0f).setStartDelay(1500).setDuration(800).start();
                return true;
            }
        });
        v.setOnTouchListener((view, ev) -> gd.onTouchEvent(ev));
        hideSystemBars(v);

        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dm.widthPixels, dm.heightPixels + dp(200), type,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.y = -dp(100);
        lp.screenBrightness = 0.01f;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        if (add(v, lp)) {
            black = v;
            FloatingService.blackShowing = true;
        } else {
            Toast.makeText(ctx, "Can't start black screen", Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars(View v) {
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    void hideBlack() {
        remove(black);
        black = null;
        FloatingService.blackShowing = false;
    }

    // ---------- Floating button ----------

    void showBubble() {
        if (bubble != null) return;
        int size = dp(54);
        FrameLayout b = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF5B6CF0, 0xFF9B6BE0});
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(dp(2), 0x66FFFFFF);
        b.setBackground(bg);
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(R.drawable.ic_launcher_fg);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        b.addView(iv, new FrameLayout.LayoutParams(size, size));
        b.setAlpha(0.85f);

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        bubbleLp = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = prefs.getInt("bubble_x", dm.widthPixels - size - dp(4));
        bubbleLp.y = prefs.getInt("bubble_y", dp(160));

        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        b.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = bubbleLp.x;
                        startY = bubbleLp.y;
                        moved = false;
                        v.setAlpha(1f);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX;
                        float dy = e.getRawY() - downY;
                        if (Math.abs(dx) > slop || Math.abs(dy) > slop) moved = true;
                        if (moved) {
                            bubbleLp.x = startX + (int) dx;
                            bubbleLp.y = startY + (int) dy;
                            updateBubble();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setAlpha(0.85f);
                        if (moved) snapBubble();
                        else if (e.getActionMasked() == MotionEvent.ACTION_UP) togglePanel();
                        return true;
                }
                return false;
            }
        });
        if (add(b, bubbleLp)) bubble = b;
    }

    void hideBubble() {
        hidePanel();
        remove(bubble);
        bubble = null;
    }

    private void updateBubble() {
        try {
            wm.updateViewLayout(bubble, bubbleLp);
        } catch (Exception ignored) {
        }
    }

    private void snapBubble() {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int size = bubbleLp.width;
        bubbleLp.x = (bubbleLp.x + size / 2 < dm.widthPixels / 2) ? dp(4) : dm.widthPixels - size - dp(4);
        bubbleLp.y = Math.max(dp(24), Math.min(bubbleLp.y, dm.heightPixels - size - dp(48)));
        updateBubble();
        prefs.edit().putInt("bubble_x", bubbleLp.x).putInt("bubble_y", bubbleLp.y).apply();
    }

    // ---------- Floating window (app switcher) ----------

    void togglePanel() {
        if (panel != null) hidePanel();
        else showPanel();
    }

    void hidePanel() {
        remove(panel);
        panel = null;
    }

    private Bitmap iconFor(String pkg) {
        Bitmap b = icons.get(pkg);
        if (b == null) {
            try {
                b = IconUtil.round(ctx.getPackageManager().getApplicationIcon(pkg), dp(52));
            } catch (PackageManager.NameNotFoundException e) {
                return null;
            }
            icons.put(pkg, b);
        }
        return b;
    }

    private TextView message(String text) {
        TextView msg = new TextView(themed);
        msg.setText(text);
        msg.setTextColor(0xFFBDC1C6);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(dp(8), dp(4), dp(8), dp(12));
        return msg;
    }

    void showPanel() {
        if (panel != null) return;
        LinearLayout box = new LinearLayout(themed);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(16), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2202124);
        bg.setCornerRadius(dp(26));
        box.setBackground(bg);

        TextView title = new TextView(themed);
        title.setText("Switch apps");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(10));
        box.addView(title);

        List<String> pkgs = host.recentPackages(8);
        if (pkgs == null) {
            box.addView(message("To show your recent apps, turn on Draw Launcher Navigation "
                    + "(Accessibility) or allow Usage access."));
            box.addView(actionRow(new int[]{R.drawable.ic_settings}, new String[]{"Allow"},
                    new Runnable[]{() -> {
                        hidePanel();
                        host.requestRecentsAccess();
                    }}));
        } else if (pkgs.isEmpty()) {
            box.addView(message("Open some apps and they will appear here"));
        } else {
            int cols = 4;
            int rows = (pkgs.size() + cols - 1) / cols;
            CellLayout grid = new CellLayout(themed);
            grid.setGrid(cols, rows);
            PackageManager pm = ctx.getPackageManager();
            LayoutInflater inf = LayoutInflater.from(themed);
            for (String pkg : pkgs) {
                View cell = inf.inflate(R.layout.item_app, grid, false);
                ImageView icon = cell.findViewById(R.id.icon);
                ViewGroup.LayoutParams ilp = icon.getLayoutParams();
                ilp.width = ilp.height = dp(52);
                icon.setLayoutParams(ilp);
                icon.setImageBitmap(iconFor(pkg));
                TextView label = cell.findViewById(R.id.label);
                try {
                    label.setText(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
                } catch (PackageManager.NameNotFoundException ignored) {
                }
                cell.setOnClickListener(v -> openApp(pkg));
                grid.addView(cell);
            }
            box.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, rows * dp(96)));
        }

        View divider = new View(themed);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        dlp.topMargin = dp(4);
        dlp.bottomMargin = dp(8);
        box.addView(divider, dlp);

        if (host.canNavigate()) {
            box.addView(actionRow(
                    new int[]{R.drawable.ic_back, R.drawable.ic_home, R.drawable.ic_notifications,
                            R.drawable.ic_lock},
                    new String[]{"Back", "Home", "Notifications", "Lock screen"},
                    new Runnable[]{
                            () -> nav(NAV_BACK),
                            () -> nav(NAV_HOME),
                            () -> nav(NAV_NOTIFICATIONS),
                            () -> nav(NAV_LOCK)
                    }));
            box.addView(actionRow(
                    new int[]{R.drawable.ic_moon, R.drawable.ic_close},
                    new String[]{"Black screen", "Close"},
                    new Runnable[]{this::showBlack, this::hidePanel}));
        } else {
            box.addView(actionRow(
                    new int[]{R.drawable.ic_home, R.drawable.ic_moon, R.drawable.ic_close},
                    new String[]{"Home", "Black screen", "Close"},
                    new Runnable[]{() -> nav(NAV_HOME), this::showBlack, this::hidePanel}));
        }

        box.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                hidePanel();
                return true;
            }
            return false;
        });

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Math.min(dm.widthPixels - dp(32), dp(380)),
                ViewGroup.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        lp.dimAmount = 0.45f;
        lp.windowAnimations = android.R.style.Animation_Dialog;
        if (add(box, lp)) panel = box;
        else Toast.makeText(ctx, "Can't show the floating window", Toast.LENGTH_SHORT).show();
    }

    private void nav(int what) {
        hidePanel();
        if (what == NAV_HOME && !host.canNavigate()) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(i);
            } catch (Exception ignored) {
            }
            return;
        }
        // Let the panel close before acting (e.g. Back must reach the app, not the panel).
        main.postDelayed(() -> host.globalAction(what), 120);
    }

    private View actionRow(int[] iconsRes, String[] labels, Runnable[] actions) {
        LinearLayout row = new LinearLayout(themed);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            LinearLayout item = new LinearLayout(themed);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(6), 0, dp(6));
            FrameLayout circle = new FrameLayout(themed);
            GradientDrawable c = new GradientDrawable();
            c.setShape(GradientDrawable.OVAL);
            c.setColor(0xFF3C4043);
            circle.setBackground(c);
            ImageView iv = new ImageView(themed);
            iv.setImageResource(iconsRes[i]);
            iv.setColorFilter(0xFFE8EAED);
            circle.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            item.addView(circle, new LinearLayout.LayoutParams(dp(46), dp(46)));
            TextView t = new TextView(themed);
            t.setText(labels[i]);
            t.setTextColor(0xFFE8EAED);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(4), 0, 0);
            item.addView(t);
            final Runnable r = actions[i];
            item.setOnClickListener(v -> r.run());
            row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return row;
    }

    private void openApp(String pkg) {
        hidePanel();
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            ctx.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(ctx, "Can't open app", Toast.LENGTH_SHORT).show();
        }
    }

    static List<String> emptyIfNull(List<String> l) {
        return l == null ? new ArrayList<>() : l;
    }
}
