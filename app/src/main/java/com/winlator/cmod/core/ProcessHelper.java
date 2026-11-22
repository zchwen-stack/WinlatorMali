package com.winlator.cmod.core;

import android.os.Process;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilenameFilter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;

public abstract class ProcessHelper {
    public static final boolean PRINT_DEBUG = true; // FIXME change to false
    private static final ArrayList<Callback<String>> debugCallbacks = new ArrayList<>();

    /**
     * Mirror the guest's stdout/stderr into {@link #guestTail} and logcat even when the debug dialog
     * is closed. Off for normal play (the streams go to /dev/null); the Wayland launch path turns it
     * on, because "wine never opened a window" is only ever explained by one or two lines on stderr
     * (a missing winewayland.drv, a failed wl_display_connect) and nothing else records them.
     */
    public static volatile boolean captureGuestOutput = false;

    /**
     * The tail of the guest's own output (wine + the Windows program). When a session hangs before drawing
     * anything, this is the only place that says why - wine with WINEDEBUG=err+all stays silent unless something
     * actually failed, and the session log on disk is filtered down to graphics keywords.
     */
    private static final java.util.ArrayDeque<String> guestTail = new java.util.ArrayDeque<>();
    private static final int GUEST_TAIL_LINES = 160;

    public static void rememberGuestLine(String line) {
        if (line == null || line.isEmpty()) return;
        synchronized (guestTail) {
            guestTail.addLast(line.length() > 400 ? line.substring(0, 400) : line);
            while (guestTail.size() > GUEST_TAIL_LINES) guestTail.removeFirst();
        }
    }

    /** Last {@code maxLines} guest output lines, oldest first ("" when the guest printed nothing yet). */
    public static String recentGuestOutput(int maxLines) {
        StringBuilder sb = new StringBuilder();
        synchronized (guestTail) {
            int skip = Math.max(0, guestTail.size() - Math.max(1, maxLines));
            int i = 0;
            for (String line : guestTail) {
                if (i++ < skip) continue;
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    public static void clearGuestOutput() {
        synchronized (guestTail) {
            guestTail.clear();
        }
    }
    private static final byte SIGCONT = 18;
    private static final byte SIGSTOP = 19;
    private static final byte SIGTERM = 15;
    private static final byte SIGKILL = 9;

    public static void suspendProcess(int pid) {
        Process.sendSignal(pid, SIGSTOP);
        Log.d("ProcessHelper", "Process suspended with pid: " + pid);
    }

    public static void resumeProcess(int pid) {
        Process.sendSignal(pid, SIGCONT);
        Log.d("ProcessHelper", "Process resumed with pid: " + pid);
    }

    public static void terminateProcess(int pid) {
        Process.sendSignal(pid, SIGTERM);
        Log.d("ProcessHelper", "Process terminated with pid: " + pid);
    }

    public static void killProcess(int pid) {
        Process.sendSignal(pid, SIGKILL);
        Log.d("ProcessHelper", "Process killed with pid: " + pid);
    }

    public static void terminateAllWineProcesses() {
        for (String process : listRunningWineProcesses()) {
            terminateProcess(Integer.parseInt(process));
        }
    }

    public static void killAllWineProcesses() {
        for (String process : listRunningWineProcesses()) {
            killProcess(Integer.parseInt(process));
        }
    }

    public static void pauseAllWineProcesses() {
        for (String process : listRunningWineProcesses()) {
            suspendProcess(Integer.parseInt(process));
        }
    }

    public static void resumeAllWineProcesses() {
        for (String process : listRunningWineProcesses()) {
            resumeProcess(Integer.parseInt(process));
        }
    }

    /** From upstream: run {@code command} like exec() and block until it exits or {@code timeoutMs} passes (then kill it). */
    public static int execAndWait(String command, String[] envp, File workingDir, long timeoutMs) {
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final int[] status = {-1};
        int pid = exec(command, envp, workingDir, (s) -> { status[0] = s; done.countDown(); });
        if (pid <= 0) return -1;
        try {
            if (!done.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                killProcess(pid);
                return -1;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
        return status[0];
    }

    /** From upstream: terminate every wine process, wait up to {@code graceMs}, then kill survivors when asked. */
    public static void terminateAllWineProcessesAndWait(int graceMs, boolean forceKill) {
        resumeAllWineProcesses();
        terminateAllWineProcesses();
        long start = System.currentTimeMillis();
        while (!listRunningWineProcesses().isEmpty() && System.currentTimeMillis() - start < graceMs) {
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        if (forceKill) {
            for (String process : listRunningWineProcesses()) killProcess(Integer.parseInt(process));
        }
    }

    public static int exec(String command) {
        return exec(command, null);
    }

    public static int exec(String command, String[] envp) {
        return exec(command, envp, null);
    }

    public static int exec(String command, String[] envp, File workingDir) {
        return exec(command, envp, workingDir, null);
    }

    public static int exec(String command, String[] envp, File workingDir, Callback<Integer> terminationCallback) {
        Log.d("ProcessHelper", "env: " + Arrays.toString(envp) + "\ncmd: " + command);

        // Store env vars for future use
        EnvironmentManager.setEnvVars(envp);

        int pid = -1;
        try {
            Log.d("ProcessHelper", "Splitting command: " + command);
            String[] splitCommand = splitCommand(command);
            Log.d("ProcessHelper", "Split command result: " + Arrays.toString(splitCommand));
            Log.d("ProcessHelper", "Starting process...");
            ProcessBuilder pb = new ProcessBuilder(splitCommand);
            pb.directory(workingDir);
            pb.environment().putAll(EnvironmentManager.getEnvVars());
            if (debugCallbacks.isEmpty() && !captureGuestOutput) {
                File null_file = new File("/dev/null");
                pb.redirectError(null_file);
                pb.redirectOutput(null_file);
            }
            java.lang.Process process = pb.start();

            // Accessing hidden field
            Log.d("ProcessHelper", "Accessing hidden field to get PID");
            Field pidField = process.getClass().getDeclaredField("pid");
            pidField.setAccessible(true);
            pid = pidField.getInt(process);
            pidField.setAccessible(false);
            Log.d("ProcessHelper", "Process started with pid: " + pid);

            if (!debugCallbacks.isEmpty() || captureGuestOutput) {
                createDebugThread(process.getInputStream());
                createDebugThread(process.getErrorStream());
            }

            if (terminationCallback != null) createWaitForThread(process, terminationCallback);

        }
        catch (Exception e) {
            Log.e("ProcessHelper", "错误 executing command: " + command, e);
        }
        return pid;
    }

    public static boolean setLinuxAffinity(int linuxPid, int mask) {
        if (linuxPid <= 0 || mask == 0) return false;
        try {
            java.lang.Process p = Runtime.getRuntime().exec(new String[]{
                "/system/bin/taskset", "-a", "-p", Integer.toHexString(mask & 0xff), Integer.toString(linuxPid)
            });
            return p.waitFor() == 0;
        } catch (Exception e) {
            Log.w("ProcessHelper", "setLinuxAffinity failed pid=" + linuxPid, e);
            return false;
        }
    }

    private static void createDebugThread(final InputStream inputStream) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (PRINT_DEBUG) System.out.println(line);
                    rememberGuestLine(line);
                    // Also mirror every guest line to logcat under one tag. This is what makes the
                    // Proton/Wine startup log capturable from a phone shell (Shizuku) without root,
                    // without setprop and without opening any in-app log screen:
                    //   logcat -d -v time -s WineOutput:V > /sdcard/Download/proton_wine.log
                    Log.i("WineOutput", line);
                    if (!isKnownGraphicsNoise(line)) {
                        synchronized (debugCallbacks) {
                            if (!debugCallbacks.isEmpty()) {
                                for (Callback<String> callback : debugCallbacks) callback.call(line);
                            }
                        }
                    }
                }
            }
            catch (IOException e) {
                Log.e("ProcessHelper", "错误 in debug thread", e);
            }
        });
    }

    private static void createWaitForThread(java.lang.Process process, final Callback<Integer> terminationCallback) {
        Executors.newSingleThreadExecutor().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    int status = process.waitFor();
                    terminationCallback.call(status);
                }
                catch (InterruptedException e) {
                    Log.e("ProcessHelper", "错误 waiting for process termination", e);
                }
            }
        });
    }

    /**
     * Known-harmless graphics stack chatter that cannot be silenced at the source:
     * the bundled Mesa GLX library predates MESA_LOG_LEVEL (its binary contains no
     * such string, verified via strings), and the panvk non-conformance notice is
     * an unconditional fprintf. Every pattern below was verified against the exact
     * format strings inside the shipped driver binaries:
     *
     * <ul>
     *   <li>{@code "WARNING: %s is not a conformant Vulkan implementation, testing
     *       use only."} - libvulkan_panfrost.so (Mesa 26.3-devel). Expected: the
     *       wrapper advertises Vulkan 1.4 on top of a non-conformant Mesa driver;
     *       printed once per dxvk/vkd3d instance creation. No effect on rendering.</li>
     *   <li>{@code "Window %u has no colormap!"} and
     *       {@code "MakeCurrent: incompatible visuals for context and
     *       readbuffer/drawbuffer"} - libGL.so.1.5.0 (Mesa 20.x, zink). X11
     *       TrueColor visual fallbacks when wine creates its windows; benign.</li>
     *   <li>{@code "threaded context %u created"} - libGL.so.1.5.0 (Mesa 20.x,
     *       zink). Informational notice at threaded-context creation.</li>
     * </ul>
     *
     * Filtering happens only on the user-facing consumers (container log file and
     * debug dialog); the raw stream is still printed to logcat via PRINT_DEBUG.
     * A "threaded context" line is dropped only when it also says "created", so
     * genuine failures such as "should not be enabled for video APIs" survive.
     */
    private static boolean isKnownGraphicsNoise(String line) {
        if (line == null || line.isEmpty()) return false;
        return line.contains("is not a conformant Vulkan implementation")
            || line.contains("has no colormap")
            || line.contains("MakeCurrent: incompatible visuals")
            || (line.contains("threaded context") && line.contains("created"));
    }

    public static void removeAllDebugCallbacks() {
        synchronized (debugCallbacks) {
            debugCallbacks.clear();
            Log.d("ProcessHelper", "All debug callbacks removed");
        }
    }

    public static void addDebugCallback(Callback<String> callback) {
        synchronized (debugCallbacks) {
            if (!debugCallbacks.contains(callback)) debugCallbacks.add(callback);
            Log.d("ProcessHelper", "Added debug callback: " + callback.toString());
        }
    }

    public static void removeDebugCallback(Callback<String> callback) {
        synchronized (debugCallbacks) {
            debugCallbacks.remove(callback);
            Log.d("ProcessHelper", "已移除 debug callback: " + callback.toString());
        }
    }

    public static String[] splitCommand(String command) {
        ArrayList<String> result = new ArrayList<>();
        boolean startedQuotes = false;
        String value = "";
        char currChar, nextChar;
        for (int i = 0, count = command.length(); i < count; i++) {
            currChar = command.charAt(i);

            if (startedQuotes) {
                if (currChar == '"') {
                    startedQuotes = false;
                    if (!value.isEmpty()) {
                        value += '"';
                        result.add(value);
                        value = "";
                    }
                }
                else value += currChar;
            }
            else if (currChar == '"') {
                startedQuotes = true;
                value += '"';
            }
            else {
                nextChar = i < count-1 ? command.charAt(i+1) : '\0';
                if (currChar == ' ' || (currChar == '\\' && nextChar == ' ')) {
                    if (currChar == '\\') {
                        value += ' ';
                        i++;
                    }
                    else if (!value.isEmpty()) {
                        result.add(value);
                        value = "";
                    }
                }
                else {
                    value += currChar;
                    if (i == count-1) {
                        result.add(value);
                        value = "";
                    }
                }
            }
        }

        return result.toArray(new String[0]);
    }

    public static String getAffinityMaskAsHexString(String cpuList) {
        String[] values = cpuList.split(",");
        int affinityMask = 0;
        for (String value : values) {
            byte index = Byte.parseByte(value);
            affinityMask |= (int)Math.pow(2, index);
        }
        return Integer.toHexString(affinityMask);
    }

    public static int getAffinityMask(String cpuList) {
        if (cpuList == null || cpuList.isEmpty()) return 0;
        String[] values = cpuList.split(",");
        int affinityMask = 0;
        for (String value : values) {
            byte index = Byte.parseByte(value);
            affinityMask |= (int)Math.pow(2, index);
        }
        return affinityMask;
    }

    public static int getAffinityMask(boolean[] cpuList) {
        int affinityMask = 0;
        for (int i = 0; i < cpuList.length; i++) {
            if (cpuList[i]) affinityMask |= (int)Math.pow(2, i);
        }
        return affinityMask;
    }

    public static int getAffinityMask(int from, int to) {
        int affinityMask = 0;
        for (int i = from; i < to; i++) affinityMask |= (int)Math.pow(2, i);
        return affinityMask;
    }

    public static ArrayList<String> listRunningWineProcesses(){
        File proc = new File("/proc");
        String[] filters = {"wine", "exe", "box86", "box64", "fex", "pulseaudio", "wineserver", "Xvfb", "Xwayland"};
        String[] allPids;
        ArrayList<String> filteredPids = new ArrayList<String>();
        List<String> filterList = Arrays.asList(filters);
        allPids = proc.list(new FilenameFilter(){
            public boolean accept(File proc, String filename){
                return new File(proc, filename).isDirectory() && filename.matches("[0-9]+");
            }
        });

        if (allPids == null) return filteredPids;

        for (int index = 0; index < allPids.length; index++){
            String data = "";
            try (FileInputStream fr = new FileInputStream(proc + "/" + allPids[index] + "/stat");
                 BufferedReader br = new BufferedReader(new InputStreamReader(fr))) {
                data = br.readLine();
            }
            catch (IOException e) {}
            if (data != null) {
                for (String filter : filterList) {
                    if (data.contains(filter)) {
                        filteredPids.add(allPids[index]);
                        break;
                    }
                }
            }
        }
        return filteredPids;
    }

    /**
     * Names the processes behind {@link #listRunningWineProcesses()} — "explorer.exe(1234), services.exe(1230)...".
     * A session that maps no window is diagnosed by what is missing from this list, so the count alone is not
     * enough: eight services and no explorer means the shell never started, while explorer plus winhandler means
     * the desktop exists and only the picture is missing.
     */
    public static String describeRunningWineProcesses() {
        StringBuilder names = new StringBuilder();
        for (String pid : listRunningWineProcesses()) {
            String name = "";
            try (BufferedReader reader = new BufferedReader(new java.io.FileReader("/proc/" + pid + "/comm"))) {
                name = reader.readLine();
            } catch (Throwable ignored) {}
            if (names.length() > 0) names.append(", ");
            names.append(name == null || name.trim().isEmpty() ? "?" : name.trim()).append('(').append(pid).append(')');
        }
        return names.toString();
    }
}
