package com.drawlauncher.app;

import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Recently used apps, read with the "Usage access" permission. */
final class RecentApps {
    private RecentApps() {}

    @SuppressWarnings("deprecation")
    static boolean hasAccess(Context c) {
        AppOpsManager aom = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        if (aom == null) return false;
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode = aom.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), c.getPackageName());
        } else {
            mode = aom.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), c.getPackageName());
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    static Intent accessSettings() {
        return new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Package names of launchable apps, most recently used first. */
    static List<String> packages(Context c, int max) {
        List<String> out = new ArrayList<>();
        UsageStatsManager usm = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return out;
        long now = System.currentTimeMillis();
        List<UsageStats> stats;
        try {
            stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 3L * 24 * 3600 * 1000, now);
        } catch (Exception e) {
            return out;
        }
        if (stats == null) return out;
        List<UsageStats> list = new ArrayList<>(stats);
        Collections.sort(list, (a, b) -> Long.compare(b.getLastTimeUsed(), a.getLastTimeUsed()));

        PackageManager pm = c.getPackageManager();
        Set<String> skip = new HashSet<>();
        skip.add(c.getPackageName());
        skip.add("com.android.systemui");
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : pm.queryIntentActivities(home, 0)) {
            if (ri.activityInfo != null) skip.add(ri.activityInfo.packageName);
        }
        Set<String> seen = new HashSet<>();
        for (UsageStats s : list) {
            String pkg = s.getPackageName();
            if (s.getLastTimeUsed() <= 0 || skip.contains(pkg) || !seen.add(pkg)) continue;
            if (pm.getLaunchIntentForPackage(pkg) == null) continue;
            out.add(pkg);
            if (out.size() >= max) break;
        }
        return out;
    }
}
