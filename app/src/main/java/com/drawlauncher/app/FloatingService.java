package com.drawlauncher.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the floating window (a bubble over all apps with recent apps and quick actions),
 * the "keep audio playing" screen keep-alive, and the black screen mode.
 */
public class FloatingService extends Service {

    static final String ACTION_SYNC = "com.drawlauncher.app.SYNC";
    static final String ACTION_BLACK_ON = "com.drawlauncher.app.BLACK_ON";
    static final String ACTION_BLACK_OFF = "com.drawlauncher.app.BLACK_OFF";

    private static final String CHANNEL = "floating";
    private static final int NOTIFICATION_ID = 7;

    static volatile boolean running;
    static volatile boolean blackShowing;

    private WindowManager wm;
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Context themed;

    private View bubble;
    private WindowManager.LayoutParams bubbleLp;
    private View panel;
    private View black;
    private View keepOn;
    private boolean audioPolling;
    private final Map<String, Bitmap> icons = new HashMap<>();

    // ---------- Helpers used by the launcher, settings and tile ----------

    static boolean wantsService(Context c) {
        SharedPreferences p = c.getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        return Settings.canDrawOverlays(c)
                && (p.getBoolean("floating_bubble", false) || p.getBoolean("audio_mode", false));
    }

    /** Starts, updates or stops the service to match the settings. */
    static void sync(Context c) {
        if (wantsService(c)) {
            start(c, ACTION_SYNC);
        } else if (running) {
            try {
                c.startService(new Intent(c, FloatingService.class).setAction(ACTION_SYNC));
            } catch (Exception ignored) {
            }
        }
    }

    static void start(Context c, String action) {
        Intent i = new Intent(c, FloatingService.class).setAction(action);
        try {
            c.startForegroundService(i);
        } catch (Exception ignored) {
        }
    }

    static Intent overlaySettings(Context c) {
        return new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Turns on black screen mode, asking for the overlay permission if needed. */
    static void blackScreen(Context c) {
        if (!Settings.canDrawOverlays(c)) {
            Toast.makeText(c, "Allow \"Display over other apps\" for Draw Launcher",
                    Toast.LENGTH_LONG).show();
            try {
                c.startActivity(overlaySettings(c));
            } catch (Exception ignored) {
            }
            return;
        }
        start(c, ACTION_BLACK_ON);
    }

    // ---------- Service ----------

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        themed = new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground();
        running = true;
        String action = intent == null ? ACTION_SYNC : intent.getAction();
        if (ACTION_BLACK_ON.equals(action)) showBlack();
        else if (ACTION_BLACK_OFF.equals(action)) hideBlack();
        applyState();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        removeView(bubble);
        removeView(panel);
        removeView(black);
        removeView(keepOn);
        bubble = panel = black = keepOn = null;
        blackShowing = false;
        super.onDestroy();
    }

    private void applyState() {
        boolean canDraw = Settings.canDrawOverlays(this);
        boolean bubbleOn = canDraw && prefs.getBoolean("floating_bubble", false);
        boolean audioOn = canDraw && prefs.getBoolean("audio_mode", false);
        if (bubbleOn) showBubble();
        else {
            hidePanel();
            removeView(bubble);
            bubble = null;
        }
        if (audioOn && !audioPolling) {
            audioPolling = true;
            main.post(audioPoll);
        } else if (!audioOn && audioPolling) {
            audioPolling = false;
            main.removeCallbacks(audioPoll);
            removeView(keepOn);
            keepOn = null;
        }
        if (!bubbleOn && !audioOn && black == null) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void goForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Floating window & audio",
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, SettingsActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent blackPi = PendingIntent.getForegroundService(this, 1,
                new Intent(this, FloatingService.class).setAction(ACTION_BLACK_ON),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("Draw Launcher")
                .setContentText("Floating window / Keep audio playing is on")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Black screen", blackPi).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private static int overlayType() {
        return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
    }

    private void removeView(View v) {
        if (v == null) return;
        try {
            wm.removeView(v);
        } catch (Exception ignored) {
        }
    }

    // ---------- Keep audio playing ----------

    /** While music or video is playing, keep the screen from timing out. */
    private final Runnable audioPoll = new Runnable() {
        @Override
        public void run() {
            if (!audioPolling) return;
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            boolean playing = am != null && am.isMusicActive();
            if (playing && keepOn == null) {
                keepOn = new View(FloatingService.this);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1, overlayType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                lp.alpha = 0f;
                try {
                    wm.addView(keepOn, lp);
                } catch (Exception e) {
                    keepOn = null;
                }
            } else if (!playing && keepOn != null) {
                removeView(keepOn);
                keepOn = null;
            }
            main.postDelayed(this, 3000);
        }
    };

    // ---------- Black screen ----------

    private void showBlack() {
        if (black != null || !Settings.canDrawOverlays(this)) return;
        hidePanel();
        FrameLayout v = new FrameLayout(this);
        v.setBackgroundColor(Color.BLACK);
        TextView hint = new TextView(this);
        hint.setText("Black screen: audio keeps playing\nDouble-tap to wake");
        hint.setTextColor(0xFF5F6368);
        hint.setGravity(Gravity.CENTER);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        v.addView(hint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        main.postDelayed(() -> hint.animate().alpha(0f).setDuration(800).start(), 3000);

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                hideBlack();
                applyState();
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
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
                dm.widthPixels, dm.heightPixels + dp(200), overlayType(),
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
        try {
            wm.addView(v, lp);
            black = v;
            blackShowing = true;
        } catch (Exception e) {
            Toast.makeText(this, "Can't start black screen", Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars(View v) {
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void hideBlack() {
        removeView(black);
        black = null;
        blackShowing = false;
    }

    // ---------- Floating bubble ----------

    private void showBubble() {
        if (bubble != null) return;
        int size = dp(54);
        FrameLayout b = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF5B6CF0, 0xFF9B6BE0});
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(dp(2), 0x66FFFFFF);
        b.setBackground(bg);
        b.setElevation(dp(6));
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_launcher_fg);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        b.addView(iv, new FrameLayout.LayoutParams(size, size));
        b.setAlpha(0.85f);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        bubbleLp = new WindowManager.LayoutParams(size, size, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = prefs.getInt("bubble_x", dm.widthPixels - size - dp(4));
        bubbleLp.y = prefs.getInt("bubble_y", dp(160));

        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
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
        try {
            wm.addView(b, bubbleLp);
            bubble = b;
        } catch (Exception ignored) {
        }
    }

    private void updateBubble() {
        try {
            wm.updateViewLayout(bubble, bubbleLp);
        } catch (Exception ignored) {
        }
    }

    private void snapBubble() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int size = bubbleLp.width;
        bubbleLp.x = (bubbleLp.x + size / 2 < dm.widthPixels / 2) ? dp(4) : dm.widthPixels - size - dp(4);
        bubbleLp.y = Math.max(dp(24), Math.min(bubbleLp.y, dm.heightPixels - size - dp(48)));
        updateBubble();
        prefs.edit().putInt("bubble_x", bubbleLp.x).putInt("bubble_y", bubbleLp.y).apply();
    }

    // ---------- Floating panel ----------

    private void togglePanel() {
        if (panel != null) hidePanel();
        else showPanel();
    }

    private void hidePanel() {
        removeView(panel);
        panel = null;
    }

    private Bitmap iconFor(String pkg) {
        Bitmap b = icons.get(pkg);
        if (b == null) {
            try {
                b = IconUtil.round(getPackageManager().getApplicationIcon(pkg), dp(52));
            } catch (PackageManager.NameNotFoundException e) {
                return null;
            }
            icons.put(pkg, b);
        }
        return b;
    }

    private void showPanel() {
        if (panel != null) return;
        LinearLayout box = new LinearLayout(themed);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(16), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2202124);
        bg.setCornerRadius(dp(26));
        box.setBackground(bg);

        TextView title = new TextView(themed);
        title.setText("Recent apps");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(10));
        box.addView(title);

        if (!RecentApps.hasAccess(this)) {
            TextView msg = new TextView(themed);
            msg.setText("To show your recent apps, allow \"Usage access\" for Draw Launcher.");
            msg.setTextColor(0xFFBDC1C6);
            msg.setGravity(Gravity.CENTER);
            msg.setPadding(dp(8), 0, dp(8), dp(10));
            box.addView(msg);
            box.addView(actionRow(new int[]{R.drawable.ic_settings},
                    new String[]{"Allow"}, new Runnable[]{() -> {
                        hidePanel();
                        try {
                            startActivity(RecentApps.accessSettings());
                        } catch (Exception ignored) {
                        }
                    }}));
        } else {
            List<String> pkgs = RecentApps.packages(this, 8);
            if (pkgs.isEmpty()) {
                TextView msg = new TextView(themed);
                msg.setText("No recent apps yet");
                msg.setTextColor(0xFFBDC1C6);
                msg.setGravity(Gravity.CENTER);
                msg.setPadding(0, dp(8), 0, dp(16));
                box.addView(msg);
            } else {
                int cols = 4;
                int rows = (pkgs.size() + cols - 1) / cols;
                CellLayout grid = new CellLayout(themed);
                grid.setGrid(cols, rows);
                PackageManager pm = getPackageManager();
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
        }

        View divider = new View(themed);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        dlp.topMargin = dp(4);
        dlp.bottomMargin = dp(8);
        box.addView(divider, dlp);

        box.addView(actionRow(
                new int[]{R.drawable.ic_home, R.drawable.ic_moon, R.drawable.ic_close},
                new String[]{"Home", "Black screen", "Close"},
                new Runnable[]{
                        () -> {
                            hidePanel();
                            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            try {
                                startActivity(i);
                            } catch (Exception ignored) {
                            }
                        },
                        () -> {
                            hidePanel();
                            showBlack();
                        },
                        this::hidePanel
                }));

        box.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                hidePanel();
                return true;
            }
            return false;
        });

        DisplayMetrics dm = getResources().getDisplayMetrics();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Math.min(dm.widthPixels - dp(32), dp(380)),
                ViewGroup.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        lp.dimAmount = 0.45f;
        lp.windowAnimations = android.R.style.Animation_Dialog;
        try {
            wm.addView(box, lp);
            panel = box;
        } catch (Exception ignored) {
        }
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
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Can't open app", Toast.LENGTH_SHORT).show();
        }
    }
}
