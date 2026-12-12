package com.drawlauncher.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.List;

/**
 * Shows the floating window, keep-alive and black screen using "Display over other apps".
 * When Draw Launcher Navigation (Accessibility) is on, that service does all of this instead,
 * and this one stops.
 */
public class FloatingService extends Service implements OverlayUi.Host {

    static final String ACTION_SYNC = "com.drawlauncher.app.SYNC";
    static final String ACTION_BLACK_ON = "com.drawlauncher.app.BLACK_ON";
    static final String ACTION_BLACK_OFF = "com.drawlauncher.app.BLACK_OFF";

    private static final String CHANNEL = "floating";
    private static final int NOTIFICATION_ID = 7;

    static volatile boolean running;
    static volatile boolean blackShowing;

    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private OverlayUi ui;
    private boolean audioPolling;

    // ---------- Helpers used by the launcher, settings and tile ----------

    private static boolean wantsService(Context c) {
        if (NavAccessibilityService.instance != null) return false;
        SharedPreferences p = c.getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        return Settings.canDrawOverlays(c)
                && (p.getBoolean("floating_bubble", false) || p.getBoolean("audio_mode", false));
    }

    /** Starts, updates or stops the floating features to match the settings. */
    static void sync(Context c) {
        NavAccessibilityService a11y = NavAccessibilityService.instance;
        if (a11y != null) a11y.applyState();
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

    /** True if the floating window can be shown (Accessibility on, or overlay permission). */
    static boolean canFloat(Context c) {
        return NavAccessibilityService.instance != null || Settings.canDrawOverlays(c);
    }

    /** Turns black screen mode on. */
    static void blackScreen(Context c) {
        NavAccessibilityService a11y = NavAccessibilityService.instance;
        if (a11y != null) {
            a11y.showBlack();
            return;
        }
        if (!Settings.canDrawOverlays(c)) {
            Toast.makeText(c, "Turn on \"Draw Launcher Navigation\" in Accessibility",
                    Toast.LENGTH_LONG).show();
            try {
                c.startActivity(NavAccessibilityService.settingsIntent());
            } catch (Exception ignored) {
            }
            return;
        }
        start(c, ACTION_BLACK_ON);
    }

    static void blackScreenOff(Context c) {
        NavAccessibilityService a11y = NavAccessibilityService.instance;
        if (a11y != null) a11y.hideBlack();
        else start(c, ACTION_BLACK_OFF);
    }

    // ---------- Service ----------

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        ui = new OverlayUi(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, this);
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
        if (ACTION_BLACK_ON.equals(action) && Settings.canDrawOverlays(this)) ui.showBlack();
        else if (ACTION_BLACK_OFF.equals(action)) ui.hideBlack();
        applyState();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        ui.destroy();
        blackShowing = false;
        super.onDestroy();
    }

    private void applyState() {
        boolean canDraw = Settings.canDrawOverlays(this) && NavAccessibilityService.instance == null;
        boolean bubbleOn = canDraw && prefs.getBoolean("floating_bubble", false);
        boolean audioOn = canDraw && prefs.getBoolean("audio_mode", false);
        if (bubbleOn) ui.showBubble();
        else ui.hideBubble();
        if (audioOn && !audioPolling) {
            audioPolling = true;
            main.post(audioPoll);
        } else if (!audioOn && audioPolling) {
            audioPolling = false;
            main.removeCallbacks(audioPoll);
            ui.setKeepOn(false);
        }
        if (!bubbleOn && !audioOn && !ui.isBlackShowing()) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private final Runnable audioPoll = new Runnable() {
        @Override
        public void run() {
            if (!audioPolling) return;
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            ui.setKeepOn(am != null && am.isMusicActive());
            main.postDelayed(this, 3000);
        }
    };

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

    // ---------- OverlayUi.Host ----------

    @Override
    public List<String> recentPackages(int max) {
        return RecentApps.hasAccess(this) ? RecentApps.packages(this, max) : null;
    }

    @Override
    public void requestRecentsAccess() {
        try {
            startActivity(NavAccessibilityService.settingsIntent());
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean canNavigate() {
        return false;
    }

    @Override
    public void globalAction(int action) {
    }

    @Override
    public void onOverlayClosed() {
        applyState();
    }
}
