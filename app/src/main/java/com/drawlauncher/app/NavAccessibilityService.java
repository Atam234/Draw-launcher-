package com.drawlauncher.app;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Draw Launcher Navigation": an app switcher and navigation buttons that work on every phone,
 * plus the floating window and black screen without needing "Display over other apps".
 * It only looks at which app is open (to list recent apps); it does not read screen content.
 */
public class NavAccessibilityService extends AccessibilityService implements OverlayUi.Host {

    static volatile NavAccessibilityService instance;

    private static final String KEY_RECENTS = "a11y_recents";
    private static final int MAX_RECENTS = 20;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String> recents = new ArrayList<>();
    private final Map<String, Boolean> launchable = new HashMap<>();
    private final Set<String> skip = new HashSet<>();
    /** Home apps other than this launcher: the phone's own launcher, which owns its Recents screen. */
    private final Set<String> otherHomes = new HashSet<>();
    private long lastRecentsTrigger;
    private SharedPreferences prefs;
    private OverlayUi ui;
    private boolean audioPolling;
    private AccessibilityButtonController.AccessibilityButtonCallback buttonCallback;

    static boolean isEnabled(Context c) {
        String enabled = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName me = new ComponentName(c, NavAccessibilityService.class);
        for (String s : enabled.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(s))) return true;
        }
        return false;
    }

    static Intent settingsIntent() {
        return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        prefs = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        ui = new OverlayUi(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, this);

        String saved = prefs.getString(KEY_RECENTS, "");
        if (!saved.isEmpty()) recents.addAll(Arrays.asList(saved.split(",")));

        skip.add(getPackageName());
        skip.add("com.android.systemui");
        skip.add("android");
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : getPackageManager().queryIntentActivities(home, 0)) {
            if (ri.activityInfo == null) continue;
            skip.add(ri.activityInfo.packageName);
            if (!ri.activityInfo.packageName.equals(getPackageName())) {
                otherHomes.add(ri.activityInfo.packageName);
            }
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            for (InputMethodInfo info : imm.getInputMethodList()) skip.add(info.getPackageName());
        }

        // The Accessibility button in the navigation bar opens the app switcher.
        AccessibilityButtonController abc = getAccessibilityButtonController();
        buttonCallback = new AccessibilityButtonController.AccessibilityButtonCallback() {
            @Override
            public void onClicked(AccessibilityButtonController controller) {
                ui.togglePanel();
            }
        };
        abc.registerAccessibilityButtonCallback(buttonCallback, main);

        // Hand over from the overlay-permission service if it was running.
        FloatingService.sync(this);
        applyState();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence p = event.getPackageName();
        if (p == null) return;
        if (event.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            // Some phones only show a toast ("Recents not available") when Square is pressed.
            String tp = p.toString();
            CharSequence tc = event.getClassName();
            String text = String.valueOf(event.getText()).toLowerCase();
            if (tc != null && tc.toString().contains("Toast")
                    && (otherHomes.contains(tp) || tp.equals("com.android.systemui"))
                    && prefs.getBoolean("recents_button", false)) {
                log(tp, "Toast: " + text);
                if (otherHomes.contains(tp) || text.contains("recent")) onRecentsButton();
            }
            return;
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        String pkg = p.toString();
        CharSequence c = event.getClassName();
        String cls = c == null ? "" : c.toString();
        log(pkg, cls);
        if (isRecentsScreen(pkg, cls)) {
            onRecentsButton();
            return;
        }
        if (skip.contains(pkg) || !isLaunchable(pkg)) return;
        if (!recents.isEmpty() && recents.get(0).equals(pkg)) return;
        recents.remove(pkg);
        recents.add(0, pkg);
        while (recents.size() > MAX_RECENTS) recents.remove(recents.size() - 1);
        prefs.edit().putString(KEY_RECENTS, String.join(",", recents)).apply();
    }

    /**
     * The Square (Recents) button opens the phone's own launcher's Recents screen, which does not
     * work on many phones while another launcher is the default. Spot it and show our switcher.
     */
    private boolean isRecentsScreen(String pkg, String cls) {
        if (!prefs.getBoolean("recents_button", false)) return false;
        if (pkg.equals(getPackageName())) return false;
        String lc = cls.toLowerCase();
        // Quickstep's Recents screen (com.android.quickstep.RecentsActivity), used on Vivo and others.
        if (lc.contains("quickstep") || lc.endsWith("recentsactivity")) return true;
        boolean recentsName = lc.contains("recent") || lc.contains("overview") || lc.contains("taskview")
                || lc.contains("multitask");
        if (otherHomes.contains(pkg)) {
            // The phone's own launcher only shows up now for its Recents screen.
            return !lc.contains("settings") && !lc.contains("chooser") && !lc.contains("dialog");
        }
        if (pkg.equals("com.android.systemui")) return recentsName;
        return recentsName && (pkg.contains("launcher") || pkg.contains(".home"));
    }

    private void onRecentsButton() {
        long now = System.currentTimeMillis();
        if (now - lastRecentsTrigger < 1200 || ui == null) return;
        lastRecentsTrigger = now;
        log("Draw Launcher", "-> app switcher opened");
        // Leave the broken Recents screen, then show our app switcher on top.
        performGlobalAction(GLOBAL_ACTION_HOME);
        main.postDelayed(() -> {
            if (ui != null) ui.showPanel();
        }, 350);
    }

    private final List<String> eventLog = new ArrayList<>();

    /** Keeps the last screens opened, shown in Settings → Recents button test. */
    private void log(String pkg, String cls) {
        String line = pkg + " / " + cls;
        if (!eventLog.isEmpty() && eventLog.get(eventLog.size() - 1).equals(line)) return;
        eventLog.add(line);
        while (eventLog.size() > 12) eventLog.remove(0);
        prefs.edit().putString("a11y_log", String.join("\n", eventLog)).apply();
    }

    private boolean isLaunchable(String pkg) {
        Boolean b = launchable.get(pkg);
        if (b == null) {
            b = getPackageManager().getLaunchIntentForPackage(pkg) != null;
            launchable.put(pkg, b);
        }
        return b;
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        instance = null;
        main.removeCallbacksAndMessages(null);
        if (ui != null) ui.destroy();
        super.onDestroy();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        if (ui != null) ui.destroy();
        return super.onUnbind(intent);
    }

    /** Shows or hides the floating button and keep-alive to match the settings. */
    void applyState() {
        if (ui == null) return;
        if (prefs.getBoolean("floating_bubble", false)) ui.showBubble();
        else ui.hideBubble();
        boolean audio = prefs.getBoolean("audio_mode", false);
        if (audio && !audioPolling) {
            audioPolling = true;
            main.post(audioPoll);
        } else if (!audio && audioPolling) {
            audioPolling = false;
            main.removeCallbacks(audioPoll);
            ui.setKeepOn(false);
        }
    }

    void showBlack() {
        if (ui != null) ui.showBlack();
    }

    void hideBlack() {
        if (ui != null) ui.hideBlack();
    }

    void showSwitcher() {
        if (ui != null) ui.showPanel();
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

    // ---------- OverlayUi.Host ----------

    @Override
    public List<String> recentPackages(int max) {
        List<String> out = new ArrayList<>();
        PackageManager pm = getPackageManager();
        for (String pkg : recents) {
            if (pm.getLaunchIntentForPackage(pkg) == null) continue;
            out.add(pkg);
            if (out.size() >= max) break;
        }
        // Fill in from Usage access if allowed and the list is still short.
        if (out.size() < max && RecentApps.hasAccess(this)) {
            for (String pkg : RecentApps.packages(this, max)) {
                if (!out.contains(pkg)) out.add(pkg);
                if (out.size() >= max) break;
            }
        }
        return out;
    }

    @Override
    public void requestRecentsAccess() {
        startActivity(RecentApps.accessSettings());
    }

    @Override
    public boolean canNavigate() {
        return true;
    }

    @Override
    public void globalAction(int action) {
        switch (action) {
            case OverlayUi.NAV_BACK: performGlobalAction(GLOBAL_ACTION_BACK); break;
            case OverlayUi.NAV_HOME: performGlobalAction(GLOBAL_ACTION_HOME); break;
            case OverlayUi.NAV_NOTIFICATIONS: performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
            case OverlayUi.NAV_LOCK:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
                }
                break;
        }
    }

    /** Locks the screen (used by the double-tap gesture). */
    boolean lockScreen() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    @Override
    public void onOverlayClosed() {
    }
}
