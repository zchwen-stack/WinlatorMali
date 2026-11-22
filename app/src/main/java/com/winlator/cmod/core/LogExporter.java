package com.winlator.cmod.core;

import android.content.Context;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * One-tap diagnostic log capture.
 *
 * <p>Collects, in a single pass:
 * <ul>
 *   <li>the whole logcat ring (all buffers: main, system, crash, events, kernel
 *       if readable) with threadtime stamps, so every Mesa/PanVK line logged by
 *       the guest process is included;</li>
 *   <li>a PanVK-focused extract of the same buffer, matched case-insensitively
 *       against the whole graphics stack vocabulary (panvk, panfrost, mesa,
 *       vulkan, kbase, mali, adrenotools, gralloc, dzn, zink, dxvk, DXVK tags,
 *       the Winlator renderer/wrapper tags and the classic error markers);</li>
 *   <li>dmesg / kernel log (panvk faults surface here as kbase MMU or GPU page
 *       faults, which never reach logcat);</li>
 *   <li>system context: build fingerprint, GPU props, kernel version, memory,
 *       thermal and devfreq state, the app's own process list;</li>
 *   <li>the app's own diagnostic files (crash.log, driver_stderr.log,
 *       panvk_container.log) when present.</li>
 * </ul>
 *
 * <p>Everything is written as plain text (and zipped) into the app's external
 * files dir so it can be pulled with a file manager or shared straight from the
 * settings screen.
 *
 * <p>Two capture modes:
 * <ul>
 *   <li><b>Shizuku</b> — after the user grants access in the Shizuku app, the
 *       commands run as shell (uid 2000). Full logcat of every process plus
 *       {@code dmesg} become readable; this is the only way to see the guest
 *       driver's output on a retail (non-rooted) device.</li>
 *   <li><b>App-only</b> — no Shizuku: {@code Runtime.exec("logcat -d")} runs as
 *       the app uid, which still returns this app's own lines (the compositor,
 *       EGL renderer and container stderr are all logged by this process), so
 *       a usable report is produced either way.</li>
 * </ul>
 */
public final class LogExporter {

    public static final String TAG = "LogExporter";

    /** Directory (under external files) that holds the generated reports. */
    public static final String OUT_DIR = "diagnostics";

    private static final int LOGCAT_TIMEOUT_S = 45;
    private static final int DMESG_TIMEOUT_S = 15;
    /** Cap per-file size so a pathological ring cannot fill the storage. */
    private static final long MAX_SECTION_BYTES = 48L * 1024 * 1024;

    /** Case-insensitive vocabulary of the guest graphics stack. */
    private static final String[] GRAPHICS_KEYS = {
            "panvk", "panfrost", "panthor", "pan_", "kbase", "mali", "midgard", "bifrost",
            "mesa", "vulkan", "vulkaninfo", "vk", " spirv", "nir", "gallium",
            "adrenotools", "adreno", "turnip", "freedreno", "zink", "dzn", "dxvk", "dxgi",
            "d3d11", "d3d12", "vkd3d", "winevulkan", "glx", "egl", "gralloc", "ashmem",
            "ahardwarebuffer", "dmabuf", "dma-buf", "gbm", "bufferqueue", "surfaceflinger",
            "winlator_renderer", "winlator_drawable", "vulkancompositor", "eglrenderer",
            "shproc", "box64", "fex", "hang", "timeout", "gpu fault", "mmu", "page fault",
            "winhandler", "wfm.exe", "wineboot", "wineserver", "wine:", "ntdll",
            "fatal", "signal 11", "sigsegv", "siginfo", "abort", "segfault", "crash",
            "error", "err:", "failed", "cannot", "unable", "denied", "out of memory",
            "vram", "oom"
    };

    private LogExporter() {
    }

    /** Absolute directory that holds the generated reports. */
    public static File outDir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) base = context.getFilesDir();
        File dir = new File(base, OUT_DIR);
        if (!dir.exists() && !dir.mkdirs()) Log.w(TAG, "cannot create " + dir);
        return dir;
    }

    /** Human-readable capture mode for the UI ("Shizuku (shell)" / "App only"). */
    public static String describeMode() {
        return ShizukuBridge.isReady() ? "Shizuku (shell)" : "仅本应用";
    }

    /**
     * Captures everything into {@code <externalFiles>/diagnostics/} and returns
     * the created plain-text report (never null; on hard failure it returns a
     * file that explains what failed).
     *
     * <p>Blocking: call from a worker thread.
     */
    public static File capture(Context context) {
        return capture(context, null);
    }

    /**
     * As {@link #capture(Context)} plus the live X11 layer: a device screenshot, the
     * SurfaceFlinger layer list/latency of the X11 surface view, the window-manager dump
     * and (when called from a running session) the guest X server's window tree.
     * Blocking: call from a worker thread.
     */
    public static File capture(Context context, String xWindowDump) {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File dir = outDir(context);
        File report = new File(dir, "winlator-log-" + stamp + ".txt");
        // One dump feeds both logcat sections: reading the ring twice doubles the
        // capture time and the second read could miss lines the ring already
        // recycled.
        File dump = logcatDump(context);
        try (FileOutputStream fos = new FileOutputStream(report)) {
            writeHeader(fos, context, stamp);
            writeLogcat(fos, dump, false);
            writeLogcat(fos, dump, true);
            writeDmesg(fos);
            writeSystemServices(fos);
            writeX11Layer(fos, context, stamp, xWindowDump);
            writeSystemContext(fos, context);
            writeAppFiles(fos, context);
            writeFooter(fos);
        } catch (Exception e) {
            Log.e(TAG, "capture failed", e);
            try {
                FileUtils.writeString(report, "log capture failed: " + e + "\n");
            } catch (Exception ignored) {
            }
        } finally {
            if (dump != null) dump.delete();
        }
        return report;
    }

    /**
     * Zips the most recent report together with the app's raw diagnostic files,
     * so a single attachment carries everything. Returns the zip file.
     */
    public static File zip(Context context, File report) {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File zipFile = new File(outDir(context), "winlator-log-" + stamp + ".zip");
        List<File> files = new ArrayList<>();
        if (report != null && report.isFile()) files.add(report);
        for (String name : new String[]{"crash.log", "driver_stderr.log", ContainerLogger.LOG_FILE_NAME}) {
            File f = new File(context.getFilesDir(), name);
            if (f.isFile() && f.length() > 0) files.add(f);
        }
        // The X11 layer screenshot captured in the same pass travels with the report,
        // so the black screen can be seen, not only read about.
        File[] pngs = outDir(context).listFiles((dir, name) -> name.startsWith("x11-layer-") && name.endsWith(".png"));
        if (pngs != null) {
            File newest = null;
            for (File png : pngs) if (newest == null || png.lastModified() > newest.lastModified()) newest = png;
            if (newest != null) files.add(newest);
        }
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            for (File f : files) {
                zos.putNextEntry(new ZipEntry(f.getName()));
                try (FileInputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
            }
        } catch (Exception e) {
            Log.e(TAG, "zip failed", e);
            return report;
        }
        return zipFile;
    }

    // ------------------------------------------------------------------
    // Sections
    // ------------------------------------------------------------------

    private static void writeHeader(FileOutputStream fos, Context context, String stamp) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("================ Winlator Mali diagnostic capture ================\n");
        sb.append("captured : ").append(stamp).append('\n');
        sb.append("mode     : ").append(describeMode())
          .append(ShizukuBridge.isReady() ? "" : "  (grant Shizuku for whole-device logcat + dmesg)")
          .append('\n');
        sb.append("package  : ").append(context.getPackageName()).append('\n');
        sb.append("device   : ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
          .append(" / ").append(Build.DEVICE).append('\n');
        sb.append("soc      : ").append(Build.HARDWARE).append("  board=").append(Build.BOARD).append('\n');
        sb.append("android  : ").append(Build.VERSION.RELEASE).append(" (sdk ").append(Build.VERSION.SDK_INT)
          .append(") abi=").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?").append('\n');
        sb.append("kernel   : ").append(System.getProperty("os.version")).append('\n');
        boolean panvkLog = ContainerLogger.isEnabled(context);
        sb.append("panvk-log: ").append(panvkLog ? "enabled" : "DISABLED — enable \"PanVK 容器日志\" and re-run the app to capture driver stderr");
        if (panvkLog) {
            File lf = new File(context.getFilesDir(), ContainerLogger.LOG_FILE_NAME);
            sb.append("  file=").append(lf.isFile() ? lf.length() + " B" : "absent (no container session yet)");
        }
        sb.append('\n');
        sb.append("=================================================================\n\n");
        fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void writeLogcat(FileOutputStream fos, File dump, boolean filtered) throws IOException {
        section(fos, filtered
                ? "SECTION 2/7  logcat — graphics stack extract (panvk/mesa/vulkan/kbase...) "
                : "SECTION 1/7  logcat — ALL buffers, every process");
        if (dump == null || !dump.isFile()) {
            fos.write(("(no logcat output — permission denied or empty buffer; "
                    + "grant Shizuku to read every process's log)\n\n")
                    .getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (!filtered) {
            copyCapped(fos, dump);
        } else {
            // Streamed line by line: a full ring can be tens of MB and
            // materialising it as one String is an OOM on low-RAM phones.
            int matched = 0;
            long written = 0;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(dump), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!matchesGraphics(line)) continue;
                    byte[] b = (line + "\n").getBytes(StandardCharsets.UTF_8);
                    if (written + b.length > MAX_SECTION_BYTES) {
                        fos.write("\n...[truncated at 48 MiB]...\n".getBytes(StandardCharsets.UTF_8));
                        break;
                    }
                    fos.write(b);
                    written += b.length;
                    matched++;
                }
            }
            if (matched == 0) {
                fos.write(("(no graphics-stack lines matched — the guest driver logged nothing, "
                        + "or the ring was cleared after the failure)\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
        }
        fos.write('\n');
        fos.flush();
    }

    /**
     * Dumps the whole logcat ring into a temp file (streamed, capped). Returns
     * null when every buffer is unreadable.
     */
    private static File logcatDump(Context context) {
        String[][] attempts = {
                {"logcat", "-b", "all", "-d", "-v", "threadtime"},
                {"logcat", "-b", "main", "-b", "system", "-b", "crash", "-d", "-v", "threadtime"},
                {"logcat", "-d", "-v", "threadtime"},
        };
        File tmp = new File(context.getCacheDir(), "logcat-dump.txt");
        for (String[] cmd : attempts) {
            Process p = ShizukuBridge.exec(cmd);
            if (p == null) continue;
            long total = 0;
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                long deadline = System.currentTimeMillis() + LOGCAT_TIMEOUT_S * 1000L;
                while ((n = p.getInputStream().read(buf)) > 0) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > MAX_SECTION_BYTES) break;
                    if (System.currentTimeMillis() > deadline) {
                        p.destroy();
                        break;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "logcat dump failed", e);
            } finally {
                try {
                    p.waitFor(5, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
                p.destroy();
            }
            if (total > 0) return tmp;
            tmp.delete();
        }
        return null;
    }

    private static void writeDmesg(FileOutputStream fos) throws IOException {
        section(fos, "SECTION 3/7  kernel log — panvk faults surface here as kbase MMU/GPU page faults");
        String dmesg = exec(new String[]{"dmesg"}, DMESG_TIMEOUT_S);
        if (dmesg.trim().isEmpty()) {
            // Shell holds READ_LOGS, so the kernel ring comes through logcat even
            // when /dev/kmsg is unreadable (dmesg_restrict on retail kernels).
            dmesg = exec(new String[]{"logcat", "-b", "kernel", "-d", "-v", "threadtime"},
                    DMESG_TIMEOUT_S);
        }
        if (dmesg.trim().isEmpty()) {
            dmesg = "(kernel log unreadable: needs Shizuku (shell) or root on this device)\n";
        } else {
            StringBuilder out = new StringBuilder();
            for (String line : dmesg.split("\n", -1)) {
                String l = line.toLowerCase(Locale.US);
                if (l.contains("kbase") || l.contains("mali") || l.contains("gpu")
                        || l.contains("mmu") || l.contains("fault") || l.contains("panfrost")
                        || l.contains("ion") || l.contains("dmabuf") || l.contains("dma-buf")
                        || l.contains("oom") || l.contains("lowmemorykiller")
                        || l.contains("binder") || l.contains("sigsegv") || l.contains("segfault")
                        || l.contains("panic") || l.contains("watchdog")) {
                    out.append(line).append('\n');
                }
            }
            if (out.length() == 0) out.append(dmesg);
            writeCapped(fos, out.toString());
        }
    }

    /**
     * SurfaceFlinger / activity dumps. They carry the GLES/Vulkan driver strings
     * and the process state right after a crash; both are shell-only, so this is
     * skipped in app-only mode instead of writing empty sections.
     */
    private static void writeSystemServices(FileOutputStream fos) throws IOException {
        if (!ShizukuBridge.isReady()) return;
        section(fos, "SECTION 4/7  dumpsys (SurfaceFlinger / meminfo / activity)");
        StringBuilder sb = new StringBuilder();
        sb.append("--- SurfaceFlinger (driver + display) ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "dumpsys SurfaceFlinger 2>/dev/null | grep -iE 'GLES|Vulkan|driver|GPU|Display|refresh' | head -40"}, 25));
        sb.append("\n--- meminfo (this app) ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "dumpsys meminfo " + android.os.Process.myPid() + " 2>/dev/null | head -40"}, 20));
        sb.append("\n--- activity processes ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "dumpsys activity processes 2>/dev/null | grep -iE 'winlator|wine|box64' | head -20"}, 20));
        sb.append("\n--- recent app crashes / ANR (dropbox) ---\n");
        // The ring can roll over long before the user taps capture; dropbox keeps
        // the last crash of every package, including the native tombstone path.
        sb.append(exec(new String[]{"sh", "-c",
                "dumpsys dropbox --print data_app_crash 2>/dev/null | tail -200"}, 30));
        sb.append(exec(new String[]{"sh", "-c",
                "dumpsys dropbox --print data_app_anr 2>/dev/null | tail -120"}, 30));
        sb.append(exec(new String[]{"sh", "-c",
                "dumpsys dropbox --print SYSTEM_TOMBSTONE 2>/dev/null | tail -150"}, 30));
        writeCapped(fos, sb.toString());
    }

    /**
     * The X11 display layer itself, the part a normal log cannot show: whether the
     * SurfaceView is on screen, which SurfaceFlinger layer backs it, and whether the
     * guest X server has any mapped window at all. A screenshot is taken through
     * Shizuku (shell) because an app uid cannot read the framebuffer.
     */
    private static void writeX11Layer(FileOutputStream fos, Context context, String stamp, String xWindowDump)
            throws IOException {
        section(fos, "SECTION 5/7  X11 display layer (screenshot / SurfaceFlinger / X11 windows)");
        StringBuilder sb = new StringBuilder();

        File shot = captureScreenshot(context, stamp);
        if (shot != null && shot.isFile()) {
            sb.append("screenshot: ").append(shot.getName())
              .append(" (").append(shot.length()).append(" B)\n");
        } else {
            sb.append("screenshot: unavailable (needs Shizuku/shell: an app uid cannot read the framebuffer)\n");
        }

        if (ShizukuBridge.isReady()) {
            sb.append("\n--- SurfaceFlinger layer list ---\n");
            sb.append(exec(new String[]{"sh", "-c",
                    "dumpsys SurfaceFlinger --list 2>/dev/null | head -80"}, 20));

            sb.append("\n--- SurfaceFlinger layers of this app ---\n");
            sb.append(exec(new String[]{"sh", "-c",
                    "dumpsys SurfaceFlinger --list 2>/dev/null | grep -iE '"
                            + context.getPackageName() + "|winlator|SurfaceView' | head -20"}, 20));

            // The latency of the surface view's layer is the compositor's own record:
            // a layer that never receives frames (or is absent) is the black screen.
            String layers = exec(new String[]{"sh", "-c",
                    "dumpsys SurfaceFlinger --list 2>/dev/null | grep -iE '"
                            + context.getPackageName() + "|SurfaceView' | head -3"}, 20);
            for (String layer : layers.split("\n")) {
                layer = layer.trim();
                if (layer.isEmpty()) continue;
                sb.append("\n--- latency: ").append(layer).append(" ---\n");
                final String l = layer.replace("\"", "");
                sb.append(exec(new String[]{"sh", "-c",
                        "dumpsys SurfaceFlinger --latency '" + l + "' 2>/dev/null | head -8"}, 15));
            }

            sb.append("\n--- dumpsys window (this app) ---\n");
            sb.append(exec(new String[]{"sh", "-c",
                    "dumpsys window windows 2>/dev/null | grep -iE '"
                            + context.getPackageName() + "|winlator|SurfaceView|mCurrentFocus' -A 6 | head -120"}, 25));
            sb.append("\n--- dumpsys display ---\n");
            sb.append(exec(new String[]{"sh", "-c",
                    "dumpsys display 2>/dev/null | grep -iE 'mDisplayId|state|refresh|Mode|layer' | head -30"}, 20));
        } else {
            sb.append("SurfaceFlinger/window dumps skipped: Shizuku not granted\n");
        }

        sb.append("\n--- guest X11 window tree ---\n");
        if (xWindowDump != null && !xWindowDump.isEmpty()) {
            sb.append(xWindowDump);
            sb.append('\n');
        } else {
            sb.append("(not captured: no live session in this process; "
                    + "use the in-session menu \"黑屏诊断抓取\")\n");
        }
        writeCapped(fos, sb.toString());
    }

    /**
     * Device framebuffer through the shell. `screencap -p` writes into
     * /data/local/tmp (shell-only), then base64 carries the bytes back through the
     * Shizuku Process stream (the API only exposes text pipes).
     */
    private static File captureScreenshot(Context context, String stamp) {
        if (!ShizukuBridge.isReady()) return null;
        String b64 = exec(new String[]{"sh", "-c",
                "screencap -p /data/local/tmp/winlator-x11.png >/dev/null 2>&1; "
                        + "base64 /data/local/tmp/winlator-x11.png 2>/dev/null; "
                        + "rm -f /data/local/tmp/winlator-x11.png"}, 40);
        if (b64 == null || b64.trim().isEmpty()) return null;
        try {
            // exec() prefixes any shell stderr line with "[stderr] " and appends
            // "[timeout ...]" markers: keep only the base64 payload.
            StringBuilder payload = new StringBuilder();
            for (String line : b64.split("\n")) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("[stderr]") || line.startsWith("[timeout")) continue;
                payload.append(line);
            }
            String clean = payload.toString().replaceAll("[^A-Za-z0-9+/=]", "");
            byte[] png = Base64.decode(clean, Base64.DEFAULT);
            if (png.length < 8 || png[0] != (byte) 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G')
                return null;
            File out = new File(outDir(context), "x11-layer-" + stamp + ".png");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(png);
            }
            return out;
        } catch (Exception e) {
            Log.w(TAG, "screenshot decode failed", e);
            return null;
        }
    }

    private static void writeSystemContext(FileOutputStream fos, Context context) throws IOException {
        section(fos, "SECTION 6/7  system context");

        StringBuilder sb = new StringBuilder();
        sb.append("--- gpu / driver properties ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "getprop | grep -iE 'gpu|mali|kgsl|vulkan|graphic|egl|hwui|panfrost|soc' "}, 20));
        sb.append("\n--- full getprop ---\n");
        sb.append(exec(new String[]{"getprop"}, 20));
        sb.append("\n--- memory ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "cat /proc/meminfo | head -20; echo; free -m 2>/dev/null"}, 10));
        sb.append("\n--- devfreq (GPU clock) ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "for d in /sys/class/devfreq/*; do echo \"$d\"; cat $d/cur_freq 2>/dev/null; "
                        + "cat $d/max_freq 2>/dev/null; done 2>/dev/null | head -40"}, 15));
        sb.append("\n--- thermal ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "for z in /sys/class/thermal/thermal_zone*; do "
                        + "t=$(cat $z/temp 2>/dev/null); n=$(cat $z/type 2>/dev/null); "
                        + "[ -n \"$t\" ] && echo \"$n $t\"; done 2>/dev/null | head -30"}, 15));
        sb.append("\n--- app processes ---\n");
        sb.append(exec(new String[]{"sh", "-c",
                "ps -A 2>/dev/null | grep -iE 'winlator|wine|box64|wineserver|conhost' | head -40"}, 15));
        sb.append("\n--- vulkan / mesa env in this process ---\n");
        for (String key : new String[]{"MESA_DEBUG", "MESA_LOG", "PANVK_DEBUG", "VK_LOADER_DEBUG",
                "VK_ICD_FILENAMES", "MESA_VK_DEVICE_SELECT", "GALLIUM_HUD", "MESA_SHADER_CACHE_DISABLE"}) {
            String v = System.getenv(key);
            if (v != null) sb.append(key).append('=').append(v).append('\n');
        }
        sb.append("(unset variables are omitted)\n");
        sb.append("\n--- files dir listing ---\n");
        File filesDir = context.getFilesDir();
        File[] children = filesDir != null ? filesDir.listFiles() : null;
        if (children != null) {
            for (File f : children) {
                sb.append(f.getName()).append(f.isDirectory() ? "/" : "")
                  .append(' ').append(f.length()).append(" B\n");
            }
        }
        writeCapped(fos, sb.toString());
    }

    private static void writeAppFiles(FileOutputStream fos, Context context) throws IOException {
        section(fos, "SECTION 7/7  app diagnostic files");
        File filesDir = context.getFilesDir();
        if (filesDir == null) {
            fos.write("(no files dir)\n\n".getBytes(StandardCharsets.UTF_8));
            return;
        }
        for (String name : new String[]{"crash.log", "driver_stderr.log", ContainerLogger.LOG_FILE_NAME}) {
            File f = new File(filesDir, name);
            if (!f.isFile()) {
                fos.write(("--- " + name + ": absent ---\n\n").getBytes(StandardCharsets.UTF_8));
                continue;
            }
            fos.write(("--- " + name + " (" + f.length() + " B) ---\n").getBytes(StandardCharsets.UTF_8));
            String content = FileUtils.readString(f);
            if (content == null) content = "(unreadable)";
            writeCapped(fos, content + "\n");
        }
    }

    private static void writeFooter(FileOutputStream fos) throws IOException {
        fos.write("\n================ end of capture ================\n"
                .getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void section(FileOutputStream fos, String title) throws IOException {
        fos.write(("\n\n##### " + title + " #####\n").getBytes(StandardCharsets.UTF_8));
    }

    private static void writeCapped(FileOutputStream fos, String text) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        if (data.length > MAX_SECTION_BYTES) {
            fos.write(data, 0, (int) MAX_SECTION_BYTES);
            fos.write("\n...[truncated at 48 MiB]...\n".getBytes(StandardCharsets.UTF_8));
        } else {
            fos.write(data);
        }
        fos.write('\n');
        fos.flush();
    }

    /** Streams a file into the report, stopping at the per-section cap. */
    private static void copyCapped(FileOutputStream fos, File src) throws IOException {
        long total = 0;
        try (FileInputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (total + n > MAX_SECTION_BYTES) {
                    int keep = (int) (MAX_SECTION_BYTES - total);
                    if (keep > 0) fos.write(buf, 0, keep);
                    fos.write("\n...[truncated at 48 MiB]...\n".getBytes(StandardCharsets.UTF_8));
                    break;
                }
                fos.write(buf, 0, n);
                total += n;
            }
        }
        fos.write('\n');
        fos.flush();
    }

    private static boolean matchesGraphics(String line) {
        String l = line.toLowerCase(Locale.US);
        for (String key : GRAPHICS_KEYS) {
            if (l.contains(key)) return true;
        }
        return false;
    }

    /**
     * Runs a command through Shizuku when authorized, otherwise as this app's
     * uid. Never throws; returns stdout+stderr (empty string on failure).
     */
    private static String exec(String[] cmd, int timeoutSeconds) {
        Process process = null;
        try {
            process = ShizukuBridge.exec(cmd);
            if (process == null) return "";
            final Process proc = process;
            StringBuilder sb = new StringBuilder();
            Thread errReader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(proc.getErrorStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        synchronized (sb) {
                            if (sb.length() < MAX_SECTION_BYTES) sb.append("[stderr] ").append(line).append('\n');
                        }
                    }
                } catch (IOException ignored) {
                }
            });
            errReader.setDaemon(true);
            errReader.start();

            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                    if (sb.length() > MAX_SECTION_BYTES) break;
                }
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                sb.append("[timeout after ").append(timeoutSeconds).append(" s]\n");
            }
            errReader.join(1000);
            return sb.toString();
        } catch (Exception e) {
            Log.w(TAG, "exec failed for " + cmd[0], e);
            return "";
        } finally {
            if (process != null) process.destroy();
        }
    }
}
