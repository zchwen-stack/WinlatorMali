package com.winlator.cmod.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Per-container PanVK / graphics diagnostics log.
 *
 * <p>When enabled in settings, every container session truncates
 * {@code filesDir/panvk_container.log} and writes a fresh header, then captures
 * the guest process stderr (wine + DXVK/vkd3d + Mesa/PanVK) through the
 * ProcessHelper debug callback, keeping the lines that mention the graphics
 * stack: dxgi, d3d11/d3d12, vulkan, mesa, panvk/panfrost, radv/turnip/zink and
 * the classic error markers (err:, error, fail, cannot, ...).
 *
 * <p>The log is also attached to the "export diagnostics" share action in
 * settings, next to crash.log and driver_stderr.log.
 */
public class ContainerLogger {
    public static final String PREF_ENABLED = "panvk_container_log";
    /** Advanced setting: next sessions record every Wine channel and force the container log on. */
    public static final String PREF_FULL_WINE_DEBUG = "full_wine_debug";
    public static final String LOG_FILE_NAME = "panvk_container.log";

    private static final String TAG = "ContainerLogger";
    // Mirror next to the internal file, under /sdcard/Android/data/<pkg>/files/, so the log can be
    // pulled with a plain shell (Shizuku / adb, UID 2000) on a non-root device. The app-private file
    // is only readable with root; this copy is what makes on-phone diagnosis possible.
    private static File externalLogFile;
    // A black screen happens late: err+all fills 8 MB long before the failure, and the cap then
    // dropped exactly the lines that explained it. 32 MB holds a full boot + launch.
    private static final long MAX_LOG_BYTES = 32L * 1024 * 1024;
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static final SimpleDateFormat HEADER_FMT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private static final Callback<String> GUEST_CALLBACK = ContainerLogger::onGuestLine;

    private static volatile File logFile;
    private static volatile boolean sessionActive = false;
    private static volatile boolean sizeCapped = false;
    /** Set by the Wayland display path, which always needs the guest's stderr. */
    private static volatile boolean forceEnabled = false;

    /** Force the capture on (Wayland sessions) or back to the user's preference. */
    public static void setForceEnabled(boolean enabled) {
        forceEnabled = enabled;
    }

    public static boolean isEnabled(Context context) {
        if (context == null) return false;
        // A Wayland session has to be diagnosable: the driver that fails to load says so on
        // stderr, and without the capture that line is nowhere. The capture is opt-in for normal
        // sessions (it pipes the guest's output), so the Wayland path asks for it explicitly.
        if (forceEnabled) return true;
        try {
            SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(context);
            // Off by default, as in Bannerlator: the capture is opt-in. It is not only a disk
            // cost - registering the debug callback makes ProcessHelper pipe the guest's
            // stdout/stderr through a reader thread instead of pointing it at /dev/null, and it
            // turns WINEDEBUG on for the whole session. With the callback live the pipe can
            // back up and stall the guest, which is exactly what a plain launch must not do.
            if (sp.getBoolean(PREF_ENABLED, false)) return true;
            // Black-screen diagnosis: the "full Wine log" switch also turns the container
            // capture on, because +all without a reader is useless.
            if (sp.getBoolean(PREF_FULL_WINE_DEBUG, false)) return true;
            // Shell-side switch (no app UI needed): a Shizuku/adb shell can create this empty file,
            // then every Proton/Wine line is captured and mirrored to logcat tag WineOutput.
            try {
                File flag = new File(context.getExternalFilesDir(null), "enable_wine_log");
                return flag.isFile();
            } catch (Throwable t) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Start a new session: truncate the previous log and write the header.
     * Called right before the guest (wine) process is launched.
     */
    public static void startSession(Context context, String containerName, String graphicsDriver,
                                    String dxwrapper, String wineDebug) {
        if (context == null || !isEnabled(context)) return;
        try {
            logFile = new File(context.getFilesDir(), LOG_FILE_NAME);
            sizeCapped = false;
            externalLogFile = null;
            try {
                File extDir = context.getExternalFilesDir(null);
                if (extDir != null) {
                    extDir.mkdirs();
                    externalLogFile = new File(extDir, LOG_FILE_NAME);
                }
            } catch (Throwable ignored) {}
            StringBuilder sb = new StringBuilder();
            sb.append("==== Winlator container graphics log ====\n");
            sb.append("time: ").append(HEADER_FMT.format(new Date())).append('\n');
            sb.append("container: ").append(containerName != null ? containerName : "?").append('\n');
            sb.append("graphics driver: ").append(graphicsDriver != null ? graphicsDriver : "?").append('\n');
            sb.append("dxwrapper: ").append(dxwrapper != null && !dxwrapper.isEmpty() ? dxwrapper : "none").append('\n');
            sb.append("WINEDEBUG: ").append(wineDebug != null ? wineDebug : "-all").append('\n');
            sb.append("========================================\n");
            write(sb.toString(), false);
            sessionActive = true;
        } catch (Exception e) {
            Log.w(TAG, "startSession failed", e);
        }
    }

    /** Attach the guest stderr capture (must run before the guest process starts). */
    public static void attach() {
        if (!sessionActive) return;
        ProcessHelper.addDebugCallback(GUEST_CALLBACK);
    }

    public static void detach() {
        ProcessHelper.removeDebugCallback(GUEST_CALLBACK);
    }

    /** End the session and write a footer. */
    public static void endSession(String reason) {
        if (!sessionActive) return;
        sessionActive = false;
        try {
            write("==== session end: " + (reason != null ? reason : "exit") + " at "
                    + HEADER_FMT.format(new Date()) + " ====\n", true);
        } catch (Exception ignored) {}
    }

    /**
     * Guest stderr line (called from the ProcessHelper debug thread). EVERY line is kept: the old
     * keyword filter (err:/dxgi/...) looked sensible but a black screen is usually decided by an
     * ordinary-looking line ("wine: ...", "explorer: ...", a module that silently did not load),
     * and filtering it out is why the log showed nothing useful.
     */
    public static void onGuestLine(String line) {
        if (line == null || line.isEmpty()) return;
        append("[" + TIME_FMT.format(new Date()) + "] " + line + "\n");
    }

    /** App-side launch context into the same log (layer, translator, launch command). */
    public static void note(String message) {
        if (message == null || message.isEmpty() || !sessionActive) return;
        append("[" + TIME_FMT.format(new Date()) + "] [launcher] " + message + "\n");
    }

    private static void append(String text) {
        if (!sessionActive) return;
        try {
            write(text, true);
        } catch (Exception ignored) {}
    }

    private static void write(String text, boolean appendMode) throws IOException {
        File file = logFile;
        if (file == null) return;
        if (appendMode && sizeCapped) return;
        if (appendMode && file.length() > MAX_LOG_BYTES) {
            sizeCapped = true;
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                w.write("[" + TIME_FMT.format(new Date()) + "] ==== log truncated: reached "
                        + (MAX_LOG_BYTES / (1024 * 1024)) + " MB cap ====\n");
            }
            return;
        }
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file, appendMode), StandardCharsets.UTF_8)) {
            w.write(text);
        }
        // Same bytes to the externally readable copy (Android/data/<pkg>/files), best effort.
        File ext = externalLogFile;
        if (ext != null) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(ext, appendMode), StandardCharsets.UTF_8)) {
                w.write(text);
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Extra WINEDEBUG channel list appended when the container log is on:
     * every channel's error class plus the full dxgi/d3d11/d3d12/vkd3d stacks.
     * The seh channel is capped at warn class — its trace level floods the log
     * with one register_module_exception_directory line per loaded module.
     */
    public static String wineDebugChannelsForLog(String userChannels) {
        StringBuilder sb = new StringBuilder("err+all");
        if (userChannels != null && !userChannels.isEmpty()) {
            for (String ch : userChannels.split(",")) {
                ch = ch.trim();
                if (!ch.isEmpty()) sb.append(",+").append(ch);
            }
        }
        sb.append(",+dxgi,+d3d11,+d3d12,+vkd3d,warn+seh");
        return sb.toString();
    }

    /** True for the PanVK (and PanVK+wrapper) drivers. */
    public static boolean isPanVKDriver(String graphicsDriver) {
        // Exact: "panvk+wrapper" is the wrapper path and must not be mistaken for the standalone
        // PanVK 26.3.1 driver (their debug/environment handling differs).
        return com.winlator.cmod.container.Container.isPanVK(graphicsDriver);
    }
}
