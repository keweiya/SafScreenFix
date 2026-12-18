package com.keweiya.safscreenfix;

import android.content.SharedPreferences;
import android.util.Log;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import io.github.libxposed.api.XposedModule;

/** libxposed API 102 entry: SAF folder-picker fix + MediaProjection consent auto-grant. */
public final class ModuleMain extends XposedModule {
    static final String TAG = "SafScreenFix";
    static final String PREFS_GROUP = "settings";
    static final String KEY_SAF_FIX = "saf_fix";
    static final String KEY_CAPTURE_AUTO = "capture_auto";
    static final String KEY_CAPTURE_EXCLUDED = "capture_excluded";
    static final String TARGET_EXTERNAL_STORAGE = "com.android.externalstorage";
    static final String TARGET_SYSTEMUI = "com.android.systemui";

    private final Set<String> installed = new HashSet<>();
    private volatile boolean safFixEnabled = true;
    private volatile boolean captureAutoEnabled = true;
    private volatile Set<String> captureExcluded = Collections.emptySet();
    private SharedPreferences preferences;
    private String process = "unknown";
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (prefs, key) -> reloadPreferences();

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        process = param.getProcessName();
        initializePreferences();
        info("Module loaded in " + process + "; framework=" + getFrameworkName()
                + " " + getFrameworkVersion());
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!param.isFirstPackage()) return;
        initializePreferences();
        String pkg = param.getPackageName();
        ClassLoader loader = param.getClassLoader();
        if (TARGET_EXTERNAL_STORAGE.equals(pkg)) {
            synchronized (installed) {
                if (!installed.add("saf:" + pkg)) return;
            }
            try {
                SafFix.install(this, loader);
            } catch (Throwable error) {
                warn("SAF hook initialization failed", error);
            }
        } else if (TARGET_SYSTEMUI.equals(pkg)) {
            synchronized (installed) {
                if (!installed.add("capture:" + pkg)) return;
            }
            try {
                CaptureAuto.install(this, loader);
            } catch (Throwable error) {
                warn("Capture hook initialization failed", error);
            }
        }
    }

    private synchronized void initializePreferences() {
        if (preferences != null) return;
        try {
            SharedPreferences remote = getRemotePreferences(PREFS_GROUP);
            remote.registerOnSharedPreferenceChangeListener(preferenceListener);
            preferences = remote;
            reloadPreferences();
        } catch (Throwable error) {
            warn("Remote preferences unavailable; retry on next initialization", error);
        }
    }

    private synchronized void reloadPreferences() {
        if (preferences == null) return;
        try {
            safFixEnabled = preferences.getBoolean(KEY_SAF_FIX, true);
            captureAutoEnabled = preferences.getBoolean(KEY_CAPTURE_AUTO, true);
            String excluded = preferences.getString(KEY_CAPTURE_EXCLUDED, "");
            Set<String> set = new HashSet<>();
            if (excluded != null) {
                for (String line : excluded.split("\n")) {
                    String item = line.trim();
                    if (!item.isEmpty()) set.add(item);
                }
            }
            captureExcluded = set;
            info("Configuration: saf_fix=" + safFixEnabled + ", capture_auto=" + captureAutoEnabled
                    + ", excluded=" + set.size());
        } catch (Throwable error) {
            warn("Invalid configuration; feature interception disabled", error);
            safFixEnabled = false;
            captureAutoEnabled = false;
        }
    }

    boolean safFixEnabled() {
        return safFixEnabled;
    }

    boolean captureAutoEnabled() {
        return captureAutoEnabled;
    }

    boolean isCaptureExcluded(String pkg) {
        return pkg != null && captureExcluded.contains(pkg);
    }

    void info(String message) {
        try {
            log(Log.INFO, TAG, "[" + process + "] " + message);
        } catch (Throwable ignored) {
            Log.i(TAG, message);
        }
    }

    void warn(String message, Throwable error) {
        try {
            log(Log.WARN, TAG, "[" + process + "] " + message, error);
        } catch (Throwable ignored) {
            Log.w(TAG, message, error);
        }
    }
}
