package com.drawlauncher.app;

import android.content.ComponentName;
import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/** One thing on the Home screen: an app, a folder or a widget. */
final class HomeItem {
    static final int APP = 0;
    static final int FOLDER = 1;
    static final int WIDGET = 2;

    final int type;
    final AppItem app;
    String folderName;
    final List<AppItem> folderApps;
    Bitmap folderIcon;

    int widgetId;
    ComponentName provider;
    int spanX = 1;
    int spanY = 1;

    /** Start this item on a new page. */
    boolean newPage;

    private HomeItem(int type, AppItem app, String folderName, List<AppItem> folderApps) {
        this.type = type;
        this.app = app;
        this.folderName = folderName;
        this.folderApps = folderApps;
    }

    static HomeItem app(AppItem a) {
        return new HomeItem(APP, a, null, null);
    }

    static HomeItem folder(String name, List<AppItem> apps) {
        return new HomeItem(FOLDER, null, name, new ArrayList<>(apps));
    }

    static HomeItem widget(int id, ComponentName provider, int spanX, int spanY) {
        HomeItem h = new HomeItem(WIDGET, null, null, null);
        h.widgetId = id;
        h.provider = provider;
        h.spanX = Math.max(1, spanX);
        h.spanY = Math.max(1, spanY);
        return h;
    }

    boolean isApp() { return type == APP; }
    boolean isFolder() { return type == FOLDER; }
    boolean isWidget() { return type == WIDGET; }

    String label() {
        if (isFolder()) return folderName;
        if (isApp()) return app.label;
        return "Widget";
    }

    Bitmap icon() {
        return isFolder() ? folderIcon : (isApp() ? app.icon : null);
    }
}
