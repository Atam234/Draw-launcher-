package com.drawlauncher.app;

import android.content.ComponentName;
import android.graphics.Bitmap;

/** Isang app na ipinapakita sa home screen. */
final class AppItem {
    final ComponentName component;
    final String label;
    final String searchKey;
    final Bitmap icon;
    boolean pinned;
    boolean hidden;

    AppItem(ComponentName component, String label, Bitmap icon) {
        this.component = component;
        this.label = label;
        this.searchKey = label.toLowerCase(java.util.Locale.ROOT);
        this.icon = icon;
    }

    String key() {
        return component.flattenToString();
    }
}
