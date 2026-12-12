# Draw Launcher

A simple Android **Home screen launcher with no app drawer**: every app sits directly on the
Home screen pages, with round icons and names, over your own wallpaper.

## Install
1. Open the **Releases** page of this repo on your phone and download `DrawLauncher.apk`.
2. Open the file. If asked, allow "Install unknown apps" for your browser or Files app.
3. Press **Home** and choose **Draw Launcher** → **Always**.
   (Or: Settings → Apps → Default apps → Home app → Draw Launcher.)

## Features
- All apps on the Home screen pages: swipe left/right to change page.
- Long-press and drag an icon to move it; drag to the screen edge to move it to another page.
- Drop an icon on another icon to make a folder. Inside a folder, drag apps to reorder them or drag one out to put it back on the Home screen.
- Drop an icon on another icon to make a folder. Tap the folder name to rename it.
- Long-press an icon without moving it: App info, Remove from Home.
- Long-press an empty spot: **Home settings, Widgets, Wallpapers**, Lock layout.
- **Widgets**: add any widget from your apps, then long-press it to move it, **Resize** it or **Remove** it.

### Home settings (saved permanently)
- **App icon badges**: Dots / Numbers / Off (needs notification access).
- **Desktop icon size**: Small / Medium / Large / Extra large.
- **Home screen grid**: 4, 5 or 6 columns. **Show app names** on/off.
- **Add icon to Home screen** for new apps on/off.
- **Allow Home screen rotation**.
- **Lock Home screen layout**: on = nothing can be moved; off = long-press and drag to move.
- **Motion**: animations for folders, icon presses and page swipes (also in the long-press menu).
- **Show Uninstall in menus**: off by default, so apps can't be uninstalled from the Home screen.
- Apps inside folders always show their names.
- **App suggestion bar**: your most used apps at the top.
- **Hidden apps** and **Sort apps alphabetically**.
- **Gestures**: swipe down, swipe up and double tap → Notification panel / App search / Home settings / Nothing.

### Draw Launcher Navigation (Accessibility, recommended)
On some phones the Recents (square) button only works with the stock launcher. Turn on
**Draw Launcher Navigation** in Accessibility to get an app switcher, Back / Home / Notifications /
Lock buttons, the floating window and black screen on any phone, without "Display over other apps".
An Accessibility button may appear in the navigation bar: tap it to switch apps.

### Floating window & audio
- **Floating window**: a draggable button over all apps. Tap it for your recent apps, Home and Black screen
  (needs "Display over other apps" and "Usage access").
- **Recent apps** also from the long-press menu or a gesture.
- **Open in pop-up window** (app long-press menu) on phones that support floating app windows.
- **Keep audio playing**: while music or video plays, the screen does not time out, so playback continues.
- **Black screen**: the screen goes black and touch is locked while audio keeps playing; double-tap to wake.
  Start it from the floating window, the Quick Settings tile, a gesture or Home settings.
  Note: pressing the power button still locks the phone, and apps like YouTube pause by their own rules.

App search only searches the apps on your phone. It never does web searches.

## Build
`./gradlew assembleRelease` (needs the Android SDK). GitHub Actions builds the APK on every push.
If the `LAUNCHER_KEYSTORE_B64` and `LAUNCHER_KEYSTORE_PASSWORD` secrets exist, the APK is signed with that
permanent key so each update installs over the previous one.
