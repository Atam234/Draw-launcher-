package com.drawlauncher.app;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.preference.MultiSelectListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.provider.Settings;
import android.view.MenuItem;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Home settings screen. All choices are saved permanently. */
@SuppressWarnings("deprecation")
public class SettingsActivity extends Activity {

    static final String PREFS = "launcher";
    /** Bumped on every change so the Home screen knows to re-apply settings. */
    static final String KEY_VERSION = "settings_version";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new HomeSettingsFragment())
                    .commit();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public static class HomeSettingsFragment extends PreferenceFragment
            implements SharedPreferences.OnSharedPreferenceChangeListener {

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            getPreferenceManager().setSharedPreferencesName(PREFS);
            addPreferencesFromResource(R.xml.home_settings);

            fillHiddenApps();

            Preference about = findPreference("about");
            try {
                String v = getActivity().getPackageManager()
                        .getPackageInfo(getActivity().getPackageName(), 0).versionName;
                about.setSummary("Draw Launcher " + v);
            } catch (PackageManager.NameNotFoundException ignored) {
            }

            findPreference("wallpaper").setOnPreferenceClickListener(p -> {
                try {
                    startActivity(Intent.createChooser(
                            new Intent(Intent.ACTION_SET_WALLPAPER), "Choose wallpaper"));
                } catch (Exception e) {
                    toast("Can't open wallpaper picker");
                }
                return true;
            });
            findPreference("black_now").setOnPreferenceClickListener(p -> {
                FloatingService.blackScreen(getActivity());
                return true;
            });
            findPreference("nav_service").setOnPreferenceClickListener(p -> {
                showNavServiceHelp();
                return true;
            });
            findPreference("recents_test").setOnPreferenceClickListener(p -> {
                boolean on = NavAccessibilityService.isEnabled(getActivity());
                boolean running = NavAccessibilityService.instance != null;
                String log = prefs().getString("a11y_log", "");
                String msg = "Draw Launcher Navigation turned on: " + (on ? "YES" : "NO")
                        + "\nDraw Launcher Navigation running: " + (running ? "YES" : "NO")
                        + "\nSquare button opens app switcher: "
                        + (prefs().getBoolean("recents_button", false) ? "YES" : "NO");
                if (!on) {
                    msg += "\n\nTurn on Draw Launcher Navigation in Accessibility first.";
                } else if (!running) {
                    msg += "\n\nIt is turned on but the phone stopped it. Turn it off and on again in "
                            + "Accessibility, and allow Draw Launcher to run in the background "
                            + "(Settings > Battery > Background power consumption).";
                } else {
                    msg += "\n\nPress the Square button, come back here and take a screenshot of this list:\n\n"
                            + (log.isEmpty() ? "(nothing recorded yet)" : log);
                }
                android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(getActivity())
                        .setTitle("Recents button test")
                        .setMessage(msg)
                        .setPositiveButton("OK", null);
                if (running) {
                    b.setNeutralButton("Open switcher now", (d, w) -> {
                        NavAccessibilityService s = NavAccessibilityService.instance;
                        if (s != null) s.showSwitcher();
                    });
                } else {
                    b.setNeutralButton("Open Accessibility", (d, w) -> open(NavAccessibilityService.settingsIntent()));
                }
                b.show();
                return true;
            });
            findPreference("default_launcher").setOnPreferenceClickListener(p -> {
                open(new Intent(Settings.ACTION_HOME_SETTINGS));
                return true;
            });
            findPreference("sort_az").setOnPreferenceClickListener(p -> {
                new android.app.AlertDialog.Builder(getActivity())
                        .setTitle("Sort apps alphabetically?")
                        .setMessage("All icons will be arranged A to Z and folders will be removed.")
                        .setPositiveButton("Sort", (d, w) -> {
                            prefs().edit().remove("home_layout").apply();
                            bump();
                            toast("Apps sorted");
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                return true;
            });
        }

        private void fillHiddenApps() {
            MultiSelectListPreference hidden = (MultiSelectListPreference) findPreference("hidden");
            PackageManager pm = getActivity().getPackageManager();
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> infos = pm.queryIntentActivities(i, 0);
            final Collator collator = Collator.getInstance();
            List<String[]> apps = new ArrayList<>();
            String self = getActivity().getPackageName();
            for (ResolveInfo ri : infos) {
                if (ri.activityInfo == null || self.equals(ri.activityInfo.packageName)) continue;
                String key = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
                CharSequence l = ri.loadLabel(pm);
                apps.add(new String[]{l == null ? key : l.toString(), key});
            }
            Collections.sort(apps, (a, b) -> collator.compare(a[0], b[0]));
            CharSequence[] entries = new CharSequence[apps.size()];
            CharSequence[] values = new CharSequence[apps.size()];
            for (int k = 0; k < apps.size(); k++) {
                entries[k] = apps.get(k)[0];
                // Same format as ComponentName.flattenToString() (full class name).
                values[k] = new android.content.ComponentName(
                        apps.get(k)[1].split("/")[0], apps.get(k)[1].split("/")[1]).flattenToString();
            }
            hidden.setEntries(entries);
            hidden.setEntryValues(values);
            updateHiddenSummary();
        }

        private void updateHiddenSummary() {
            int n = prefs().getStringSet("hidden", Collections.emptySet()).size();
            findPreference("hidden").setSummary(n == 0
                    ? "Choose apps to hide from the Home screen"
                    : n + (n == 1 ? " app hidden" : " apps hidden"));
        }

        @Override
        public void onResume() {
            super.onResume();
            prefs().registerOnSharedPreferenceChangeListener(this);
            findPreference("nav_service").setSummary(NavAccessibilityService.isEnabled(getActivity())
                    ? "On: app switcher, Back/Home buttons, floating window and black screen work"
                    : "Off. Tap to turn on (recommended): makes the app switcher, floating window and black screen work on any phone");
            FloatingService.sync(getActivity());
        }

        @Override
        public void onPause() {
            prefs().unregisterOnSharedPreferenceChangeListener(this);
            super.onPause();
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
            if (key == null || KEY_VERSION.equals(key)) return;
            if ("hidden".equals(key)) updateHiddenSummary();
            if ("icon_badges".equals(key) && !"off".equals(sp.getString(key, "dots"))
                    && !BadgeService.hasAccess(getActivity())) {
                toast("Allow notification access for Draw Launcher to show badges");
                open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            }
            if (("floating_bubble".equals(key) || "audio_mode".equals(key)) && sp.getBoolean(key, false)) {
                if (!NavAccessibilityService.isEnabled(getActivity())) {
                    showNavServiceHelp();
                }
                if (android.os.Build.VERSION.SDK_INT >= 33
                        && android.provider.Settings.canDrawOverlays(getActivity())) {
                    getActivity().requestPermissions(
                            new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                }
            }
            FloatingService.sync(getActivity());
            bump();
        }

        private void showNavServiceHelp() {
            new android.app.AlertDialog.Builder(getActivity())
                    .setTitle("Turn on Draw Launcher Navigation")
                    .setMessage("1. Tap \"Open Accessibility\".\n"
                            + "2. Find \"Draw Launcher Navigation\" (it may be under \"Installed apps\" or \"Downloaded apps\").\n"
                            + "3. Turn it on and allow.\n\n"
                            + "This makes the app switcher, Back/Home buttons, floating window and black screen work. "
                            + "An Accessibility button may also appear in your navigation bar: tap it to switch apps.\n\n"
                            + "If your phone says the setting is restricted: open App info for Draw Launcher, tap the ⋮ menu, "
                            + "choose \"Allow restricted settings\", then try again.")
                    .setPositiveButton("Open Accessibility",
                            (d, w) -> open(NavAccessibilityService.settingsIntent()))
                    .setNeutralButton("Use overlay instead", (d, w) -> {
                        if (!android.provider.Settings.canDrawOverlays(getActivity())) {
                            open(FloatingService.overlaySettings(getActivity()));
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }

        private SharedPreferences prefs() {
            return getPreferenceManager().getSharedPreferences();
        }

        private void bump() {
            prefs().edit().putLong(KEY_VERSION, System.currentTimeMillis()).apply();
        }

        private void open(Intent i) {
            try {
                startActivity(i);
            } catch (Exception e) {
                toast("Can't open settings");
            }
        }

        private void toast(String s) {
            Toast.makeText(getActivity(), s, Toast.LENGTH_SHORT).show();
        }
    }
}
