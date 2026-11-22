package com.winlator.cmod.core;

import android.content.pm.PackageManager;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Thin wrapper around the Shizuku API.
 *
 * <p>Shizuku is optional at runtime: the app must keep working when it is not
 * installed, so every entry point degrades to "not ready" instead of throwing.
 * The API classes are resolved reflectively for the same reason — a hard
 * reference to {@code rikka.shizuku.Shizuku} is fine at compile time but would
 * blow up in environments where the provider is stripped.
 *
 * <p>With permission granted (uid 2000 / shell), {@link #exec(String[])} returns
 * a {@link Process} that can read the whole device logcat and {@code dmesg} —
 * the only way to see every panvk/Mesa line on a retail device.
 */
public final class ShizukuBridge {

    private static final String TAG = "ShizukuBridge";
    public static final int REQUEST_CODE = 0x5A12;

    private static boolean apiProbed = false;
    private static Class<?> shizukuClass;
    private static Method pingBinder;
    private static Method checkSelfPermission;
    private static Method requestPermission;
    private static Method newProcess;
    private static Method addResultListener;
    private static Method removeResultListener;
    private static Object resultListener;

    private ShizukuBridge() {
    }

    private static synchronized void probe() {
        if (apiProbed) return;
        apiProbed = true;
        try {
            shizukuClass = Class.forName("rikka.shizuku.Shizuku");
            pingBinder = shizukuClass.getMethod("pingBinder");
            checkSelfPermission = shizukuClass.getMethod("checkSelfPermission");
            requestPermission = shizukuClass.getMethod("requestPermission", int.class);
            newProcess = findNewProcess(shizukuClass);
            Class<?> listenerClass = Class.forName("rikka.shizuku.Shizuku$OnRequestPermissionResultListener");
            resultListener = java.lang.reflect.Proxy.newProxyInstance(
                    ShizukuBridge.class.getClassLoader(), new Class<?>[]{listenerClass},
                    (proxy, method, args) -> {
                        if ("onRequestPermissionResult".equals(method.getName()) && args != null && args.length >= 2) {
                            int code = (Integer) args[0];
                            int grant = (Integer) args[1];
                            if (code == REQUEST_CODE) {
                                Log.i(TAG, grant == PackageManager.PERMISSION_GRANTED
                                        ? "Shizuku permission granted" : "Shizuku permission denied");
                            }
                        }
                        return null;
                    });
            addResultListener = shizukuClass.getMethod("addRequestPermissionResultListener", listenerClass);
            removeResultListener = shizukuClass.getMethod("removeRequestPermissionResultListener", listenerClass);
        } catch (Throwable t) {
            Log.w(TAG, "Shizuku API unavailable: " + t);
            shizukuClass = null;
        }
    }

    /**
     * Locates {@code Shizuku.newProcess}. It is public up to 13.1.0 and private
     * from 13.1.4 on, so a plain {@code getMethod} throws on current versions and
     * would have disabled the whole bridge. Shizuku ships inside the app, so
     * {@code setAccessible} is allowed here.
     */
    private static Method findNewProcess(Class<?> cls) {
        try {
            Method m = cls.getMethod("newProcess", String[].class, String[].class, String.class);
            Log.i(TAG, "newProcess resolved as public API");
            return m;
        } catch (NoSuchMethodException ignored) {
        }
        try {
            Method m = cls.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Log.i(TAG, "newProcess resolved as declared (private) method");
            return m;
        } catch (Throwable t) {
            Log.w(TAG, "newProcess not found; shell capture unavailable", t);
            return null;
        }
    }

    /** True when the Shizuku service is installed AND running. */
    public static boolean isInstalledAndRunning() {
        probe();
        if (shizukuClass == null || pingBinder == null) return false;
        try {
            return Boolean.TRUE.equals(pingBinder.invoke(null));
        } catch (Throwable t) {
            return false;
        }
    }

    /** True when this app holds the Shizuku permission (can spawn shell). */
    public static boolean hasPermission() {
        probe();
        if (shizukuClass == null || checkSelfPermission == null) return false;
        try {
            Object r = checkSelfPermission.invoke(null);
            return r instanceof Integer && (Integer) r == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Shizuku running and authorized — full capture is possible. */
    public static boolean isReady() {
        return isInstalledAndRunning() && hasPermission();
    }

    /**
     * Asks the user for access. The Shizuku app shows its own dialog; the result
     * arrives through the registered listener (see {@link #probe()}).
     */
    public static boolean requestPermission() {
        probe();
        if (shizukuClass == null || requestPermission == null) return false;
        try {
            if (addResultListener != null && resultListener != null)
                addResultListener.invoke(null, resultListener);
            requestPermission.invoke(null, REQUEST_CODE);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "requestPermission failed", t);
            return false;
        }
    }

    /**
     * Starts a command as shell via Shizuku. Returns {@code null} when Shizuku
     * is not usable, in which case the caller falls back to a plain
     * {@link Runtime#exec(String[])} under the app uid.
     */
    public static Process exec(String[] cmd) {
        if (isReady() && newProcess != null) {
            try {
                Object p = newProcess.invoke(null, cmd, null, null);
                if (p instanceof Process) return (Process) p;
            } catch (Throwable t) {
                Log.w(TAG, "Shizuku exec failed, falling back to app uid", t);
            }
        }
        try {
            return Runtime.getRuntime().exec(cmd);
        } catch (Throwable t) {
            Log.w(TAG, "exec failed: " + (cmd.length > 0 ? cmd[0] : "?"), t);
            return null;
        }
    }

    /** Convenience for the settings UI: a single short status string. */
    public static String statusText() {
        if (!isInstalledAndRunning()) return "未检测到 Shizuku（仅能抓本应用日志）";
        if (!hasPermission()) return "Shizuku 已运行，未授权（点按申请）";
        return "Shizuku 已授权（可抓全量 logcat + dmesg）";
    }
}
