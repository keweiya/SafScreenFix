package com.keweiya.safscreenfix;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Settings bridge between the module UI and LSPosed remote preferences (group "settings"). */
public final class SettingsStore {
    public static final String REMOTE_GROUP = "settings";
    private static final String KEY_SAF = "saf_fix";
    private static final String KEY_CAPTURE = "capture_auto";
    private static final String KEY_EXCLUDED = "capture_excluded";

    public interface Listener {
        void onStateChanged(State state);
    }

    public static final class State {
        public final boolean safFix;
        public final boolean captureAuto;
        public final boolean connected;
        public final boolean busy;
        public final boolean synced;
        public final Set<String> excluded;
        public final String frameworkInfo;
        public final String message;

        State(boolean safFix, boolean captureAuto, Set<String> excluded,
                boolean connected, boolean busy, boolean synced,
                String frameworkInfo, String message) {
            this.safFix = safFix;
            this.captureAuto = captureAuto;
            this.excluded = excluded;
            this.connected = connected;
            this.busy = busy;
            this.synced = synced;
            this.frameworkInfo = frameworkInfo;
            this.message = message;
        }
    }

    private static SettingsStore instance;

    public static synchronized SettingsStore get(Context context) {
        if (instance == null) instance = new SettingsStore(context.getApplicationContext());
        return instance;
    }

    private final SharedPreferences local;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<Listener> listeners = new HashSet<>();
    private final Object lock = new Object();
    private XposedService service;
    private volatile boolean safFix = true;
    private volatile boolean captureAuto = true;
    private volatile Set<String> excluded = new TreeSet<>();
    private volatile boolean pending;
    private volatile boolean busy;
    private volatile String frameworkInfo = "API 102";
    private volatile State state;

    private SettingsStore(Context context) {
        local = context.getSharedPreferences("settings_editor", Context.MODE_PRIVATE);
        safFix = local.getBoolean("local_saf_fix", true);
        captureAuto = local.getBoolean("local_capture_auto", true);
        excluded = parse(local.getString("local_excluded", ""));
        pending = local.getBoolean("local_pending", false);
        state = new State(safFix, captureAuto, new TreeSet<>(excluded),
                false, false, false, frameworkInfo, "正在连接 LSPosed 服务…");
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(final XposedService incoming) {
                synchronized (lock) {
                    service = incoming;
                }
                worker.execute(() -> onConnected(incoming));
            }

            @Override public void onServiceDied(XposedService dead) {
                synchronized (lock) {
                    if (service == dead) service = null;
                }
                publish("框架连接已断开，重连后自动同步");
            }
        });
    }

    public void addListener(Listener listener) {
        synchronized (listeners) {
            listeners.add(listener);
        }
        listener.onStateChanged(state);
    }

    public void removeListener(Listener listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    public void setSafFix(boolean enabled) {
        worker.execute(() -> {
            safFix = enabled;
            pending = true;
            persist();
            pushIfConnected();
        });
    }

    public void setCaptureAuto(boolean enabled) {
        worker.execute(() -> {
            captureAuto = enabled;
            pending = true;
            persist();
            pushIfConnected();
        });
    }

    public void setExcluded(Set<String> packages) {
        worker.execute(() -> {
            excluded = new TreeSet<>(packages);
            pending = true;
            persist();
            pushIfConnected();
        });
    }

    public void toggleExcluded(String pkg, boolean exclude) {
        if (pkg == null || pkg.isEmpty()) return;
        worker.execute(() -> {
            Set<String> next = new TreeSet<>(excluded);
            if (exclude) next.add(pkg);
            else next.remove(pkg);
            excluded = next;
            pending = true;
            persist();
            pushIfConnected();
        });
    }

    public void retrySync() {
        worker.execute(() -> {
            XposedService current;
            synchronized (lock) {
                current = service;
            }
            if (current == null) {
                publish("未连接，请在 LSPosed 中确认已启用模块");
                return;
            }
            if (pending) push(current);
            else pull(current);
        });
    }

    public Set<String> getExcludedSnapshot() {
        return new TreeSet<>(excluded);
    }

    private void pushIfConnected() {
        XposedService current;
        synchronized (lock) {
            current = service;
        }
        if (current == null) {
            publish("已存本地，连接框架后自动同步");
            return;
        }
        push(current);
    }

    private void onConnected(XposedService incoming) {
        if (!current(incoming)) return;
        try {
            String name = incoming.getFrameworkName();
            String ver = incoming.getFrameworkVersion();
            int api = incoming.getApiVersion();
            if (name != null && !name.isEmpty()) {
                frameworkInfo = name + (ver != null && !ver.isEmpty() ? " " + ver : "");
            } else {
                frameworkInfo = "API " + api;
            }
        } catch (Throwable ignored) {
            frameworkInfo = "API 102";
        }
        if (pending) push(incoming);
        else pull(incoming);
    }

    private boolean current(XposedService candidate) {
        synchronized (lock) {
            return service == candidate;
        }
    }

    private void push(XposedService target) {
        if (!current(target)) return;
        busy = true;
        publish("正在同步配置…");
        String message;
        try {
            SharedPreferences remote = target.getRemotePreferences(REMOTE_GROUP);
            SharedPreferences.Editor editor = remote.edit();
            editor.putBoolean(KEY_SAF, safFix);
            editor.putBoolean(KEY_CAPTURE, captureAuto);
            editor.putString(KEY_EXCLUDED, join(excluded));
            if (!editor.commit()) throw new IllegalStateException("commit returned false");
            target.getApiVersion();
            pending = false;
            persist();
            message = "配置已实时同步至目标进程";
        } catch (Throwable error) {
            message = "同步失败：" + error.getMessage();
        }
        busy = false;
        publish(message);
    }

    private void pull(XposedService target) {
        if (!current(target)) return;
        busy = true;
        publish("正在读取框架配置…");
        String message;
        try {
            SharedPreferences remote = target.getRemotePreferences(REMOTE_GROUP);
            boolean newSaf = remote.getBoolean(KEY_SAF, true);
            boolean newCapture = remote.getBoolean(KEY_CAPTURE, true);
            Set<String> newExcluded = parse(remote.getString(KEY_EXCLUDED, ""));
            target.getApiVersion();
            safFix = newSaf;
            captureAuto = newCapture;
            excluded = newExcluded;
            pending = false;
            persist();
            message = "已连接并同步，更改即时生效";
        } catch (Throwable error) {
            message = "读取失败：" + error.getMessage();
        }
        busy = false;
        publish(message);
    }

    private void persist() {
        local.edit()
                .putBoolean("local_saf_fix", safFix)
                .putBoolean("local_capture_auto", captureAuto)
                .putString("local_excluded", join(excluded))
                .putBoolean("local_pending", pending)
                .commit();
    }

    private void publish(String message) {
        boolean connected;
        synchronized (lock) {
            connected = service != null;
        }
        final State snapshot = new State(safFix, captureAuto, new TreeSet<>(excluded),
                connected, busy, connected && !pending, frameworkInfo, message);
        state = snapshot;
        main.post(() -> {
            ArrayList<Listener> copy;
            synchronized (listeners) {
                copy = new ArrayList<>(listeners);
            }
            for (Listener listener : copy) listener.onStateChanged(snapshot);
        });
    }

    private static String join(Set<String> items) {
        StringBuilder builder = new StringBuilder();
        for (String item : new TreeSet<>(items)) {
            if (item.isEmpty() || item.contains("\n")) continue;
            if (builder.length() > 0) builder.append('\n');
            builder.append(item);
        }
        return builder.toString();
    }

    private static Set<String> parse(String value) {
        Set<String> result = new TreeSet<>();
        if (value == null) return result;
        for (String line : value.split("\n")) {
            String item = line.trim();
            if (!item.isEmpty()) result.add(item);
        }
        return result;
    }
}
