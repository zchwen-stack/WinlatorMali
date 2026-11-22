package com.winlator.cmod.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.os.SystemClock;
import android.util.Log;

import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xserver.ScreenInfo;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Animated GIF wallpaper for Wine's desktop.
 *
 * <p>Wine's explorer only reads a static BMP once, so a GIF used to freeze on its first
 * frame. The frames are decoded here, written alternately to two BMP files and announced
 * through a one-line manifest. {@code wallpaper_anim.exe} (assets, x86_64 PE, started in
 * the same Wine session) calls SystemParametersInfoW(SPI_SETDESKWALLPAPER) whenever the
 * manifest token changes; user32 broadcasts WM_SETTINGCHANGE and explorer reloads the
 * wallpaper, so the desktop animates in real time.
 *
 * <p>Only active when the user wallpaper is a real (multi-frame) GIF; a PNG/JPG keeps the
 * existing static path and this engine does nothing.
 */
public abstract class GifWallpaperEngine {
    private static final String TAG = "GifWallpaperEngine";
    public static final String MANIFEST = "wallpaper_anim.txt";
    /** Two files, alternating, so Wine's bitmap cache can never serve the previous frame. */
    public static final String FRAME_A = "wallpaper_a.bmp";
    public static final String FRAME_B = "wallpaper_b.bmp";

    private static volatile boolean running;
    private static volatile boolean active;
    private static Thread thread;
    private static File cacheDir;

    public static boolean isActive() {
        return active;
    }

    /** True when the file exists and decodes to an animation (Movie.duration() > 0). */
    public static boolean isAnimatedGif(File file) {
        if (file == null || !file.isFile()) return false;
        try {
            Movie movie = Movie.decodeFile(file.getPath());
            return movie != null && movie.duration() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void start(Context context, ScreenInfo screenInfo) {
        stop();
        File gif = WineThemeManager.getUserWallpaperFile(context);
        if (!isAnimatedGif(gif)) return;
        final Movie movie;
        try {
            movie = Movie.decodeFile(gif.getPath());
        } catch (Throwable t) {
            return;
        }
        if (movie == null) return;

        final ImageFs imageFs = ImageFs.find(context);
        cacheDir = new File(imageFs.getRootDir(), ImageFs.CACHE_PATH);
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) return;

        // Wine's PaintDesktop only fills the desktop background when the wallpaper bitmap is
        // SMALLER than the desktop (user32/desktop.c: FillRect then a centered BitBlt). A
        // 960-px-wide frame on a 1280-px desktop therefore gets a black clear on every frame -
        // that is the flicker. Frames must be exactly screen-sized: then PaintDesktop skips the
        // fill and does a single full-window BitBlt.
        final int outWidth = Math.max(1, screenInfo.width);
        final int outHeight = Math.max(1, screenInfo.height);
        running = true;
        active = true;
        thread = new Thread(() -> renderLoop(movie, outWidth, outHeight), "gif-wallpaper");
        thread.setDaemon(true);
        thread.start();
        Log.i(TAG, "GIF wallpaper: " + outWidth + "x" + outHeight + " from " + gif);
    }

    private static void renderLoop(Movie movie, int width, int height) {
        Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        // Scale to COVER the screen (aspect preserved, edges cropped): a letterboxed frame would
        // be smaller than the desktop in one dimension and bring the black clear back.
        float scale = Math.max(width / (float) Math.max(1, movie.width()),
                height / (float) Math.max(1, movie.height()));
        float dx = (width - movie.width() * scale) / 2f;
        float dy = (height - movie.height() * scale) / 2f;
        int duration = Math.max(1, movie.duration());
        long startedAt = SystemClock.uptimeMillis();
        boolean flip = false;
        while (running) {
            long elapsed = SystemClock.uptimeMillis() - startedAt;
            movie.setTime((int) (elapsed % duration));
            canvas.drawColor(Color.BLACK, PorterDuff.Mode.SRC);
            canvas.save();
            canvas.translate(dx, dy);
            canvas.scale(scale, scale);
            movie.draw(canvas, 0, 0);
            canvas.restore();

            File out = new File(cacheDir, flip ? FRAME_B : FRAME_A);
            try {
                MSBitmap.create(frame, out);
                writeManifest(flip ? "B" : "A");
            } catch (Throwable t) {
                Log.w(TAG, "GIF wallpaper frame failed", t);
            }
            flip = !flip;

            long spent = SystemClock.uptimeMillis() - elapsed - startedAt;
            long sleep = Math.max(16, 100 - spent); // ~10 fps; each frame is a full-screen BMP
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        writeManifest("QUIT");
    }

    private static void writeManifest(String token) {
        if (cacheDir == null) return;
        File tmp = new File(cacheDir, MANIFEST + ".tmp");
        File dst = new File(cacheDir, MANIFEST);
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write((token + "\n").getBytes());
        } catch (Exception e) {
            return;
        }
        if (!tmp.renameTo(dst)) {
            // Some filesystems refuse rename over an existing file.
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(dst);
        }
    }

    public static void stop() {
        running = false;
        active = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            try {
                t.join(600);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // Tell the Wine helper to exit even when the render loop already stopped.
        writeManifest("QUIT");
    }

    /** Windows-visible manifest path (Z: is the guest root in this imagefs). */
    public static String manifestGuestPath() {
        return "Z:\\home\\xuser\\.cache\\" + MANIFEST;
    }
}
