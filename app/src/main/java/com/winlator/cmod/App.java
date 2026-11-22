package com.winlator.cmod;

import android.app.Application;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Global crash capture: every uncaught exception lands in filesDir/crash.log
 * (timestamp + full stack trace) before the default handler runs, so
 * black-screen/startup crashes can be exported from Settings for triage
 * even when no logcat is available.
 */
public class App extends Application {
    private static final String CRASH_LOG = "crash.log";

    private static android.content.Context appContext;

    /** Process-wide application context (null before onCreate). */
    public static android.content.Context getContext() {
        return appContext;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        // CN download acceleration needs the context before MainActivity runs.
        com.winlator.cmod.contents.Downloader.init(this);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                File f = new File(getFilesDir(), CRASH_LOG);
                StringWriter sw = new StringWriter();
                throwable.printStackTrace(new PrintWriter(sw));
                String entry = "---- " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                        + " thread=" + thread.getName() + " ----\n" + sw + "\n";
                try (FileOutputStream fos = new FileOutputStream(f, true)) {
                    fos.write(entry.getBytes());
                }
            } catch (Exception e) {
                Log.e("App", "crash capture failed", e);
            }
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
        purgeRemovedGlPackage();
    }

    /**
     * Earlier builds could install a third-party Mesa GL package under files/panfrost
     * (26 MB of .so plus a probe.json). That backend is gone, so the leftovers are
     * dead weight: delete them once, off the main thread.
     */
    private void purgeRemovedGlPackage() {
        final File dir = new File(getFilesDir(), "panfrost");
        if (!dir.exists()) return;
        new Thread(() -> {
            deleteRecursively(dir);
            Log.i("App", "removed leftover files/panfrost");
        }, "purge-gl-package").start();
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
