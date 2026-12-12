package com.drawlauncher.app;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/** Isang bagay sa home screen: app o folder. */
final class HomeItem {
    final AppItem app;
    String folderName;
    final List<AppItem> folderApps;
    Bitmap folderIcon;

    private HomeItem(AppItem app, String folderName, List<AppItem> folderApps) {
        this.app = app;
        this.folderName = folderName;
        this.folderApps = folderApps;
    }

    static HomeItem app(AppItem a) {
        return new HomeItem(a, null, null);
    }

    static HomeItem folder(String name, List<AppItem> apps) {
        return new HomeItem(null, name, new ArrayList<>(apps));
    }

    boolean isFolder() {
        return app == null;
    }

    String label() {
        return isFolder() ? folderName : app.label;
    }

    Bitmap icon() {
        return isFolder() ? folderIcon : app.icon;
    }
}
