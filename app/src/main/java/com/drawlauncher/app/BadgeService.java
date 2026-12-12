package com.drawlauncher.app;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Counts notifications per app so the Home screen can show icon badges. */
public class BadgeService extends NotificationListenerService {

    private static volatile Map<String, Integer> counts = Collections.emptyMap();
    private static Runnable listener;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static int countFor(String pkg) {
        Integer c = counts.get(pkg);
        return c == null ? 0 : c;
    }

    static void setListener(Runnable r) {
        listener = r;
    }

    static boolean hasAccess(Context ctx) {
        String enabled = Settings.Secure.getString(ctx.getContentResolver(),
                "enabled_notification_listeners");
        if (enabled == null) return false;
        ComponentName me = new ComponentName(ctx, BadgeService.class);
        for (String s : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(s);
            if (me.equals(cn)) return true;
        }
        return false;
    }

    @Override
    public void onListenerConnected() {
        recount();
    }

    @Override
    public void onListenerDisconnected() {
        counts = Collections.emptyMap();
        notifyChanged();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        recount();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        recount();
    }

    private void recount() {
        Map<String, Integer> map = new HashMap<>();
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                for (StatusBarNotification sbn : active) {
                    Notification n = sbn.getNotification();
                    if (n == null) continue;
                    if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) continue;
                    if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                    int add = n.number > 0 ? n.number : 1;
                    Integer cur = map.get(sbn.getPackageName());
                    map.put(sbn.getPackageName(), (cur == null ? 0 : cur) + add);
                }
            }
        } catch (Exception ignored) {
        }
        counts = map;
        notifyChanged();
    }

    private static void notifyChanged() {
        MAIN.post(() -> {
            Runnable r = listener;
            if (r != null) r.run();
        });
    }
}
