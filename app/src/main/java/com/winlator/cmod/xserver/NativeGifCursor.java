package com.winlator.cmod.xserver;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.winlator.cmod.widget.NativeX11View;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;

/**
 * Animated GIF cursor for the X++ display server.
 *
 * <p>The X++ path owns cursors in C++ (libludashix11), so the Java cursor repainting used on the
 * X11 path cannot reach it. This driver reads the native cursor image back (pixels + hotspot),
 * classifies its shape with the same DMZ reference table {@link GifCursorEngine} uses, renders
 * the matching GIF frame at the native cursor size and pushes it back as a cursor frame override.
 */
public final class NativeGifCursor {
    private static final String TAG = "NativeGifCursor";
    private static final long FRAME_INTERVAL_MS = 60;
    private static final long SHAPE_INTERVAL_MS = 250;

    private final NativeX11View view;
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final HashMap<String, Movie> movies = new HashMap<>();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private boolean running;
    private long lastShapeAt;
    private String shape;
    private int[] pixels = new int[0];
    private int cursorWidth, cursorHeight;
    private Bitmap frame;

    public NativeGifCursor(NativeX11View view, Context context) {
        this.view = view;
        this.context = context;
    }

    public void start() {
        if (running) return;
        running = true;
        handler.postDelayed(this::tick, 300);
    }

    public void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        try {
            view.clearGifCursorFrame();
        } catch (Throwable ignored) {}
        if (frame != null) {
            frame.recycle();
            frame = null;
        }
        movies.clear();
    }

    private void tick() {
        if (!running) return;
        try {
            updateShape();
            drawFrame();
        } catch (Throwable t) {
            Log.w(TAG, "gif cursor tick failed", t);
        }
        if (running) handler.postDelayed(this::tick, FRAME_INTERVAL_MS);
    }

    private void updateShape() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastShapeAt < SHAPE_INTERVAL_MS && cursorWidth > 0) return;
        lastShapeAt = now;

        int[] snapshot = view.getCursorSnapshot();
        if (snapshot == null || snapshot.length < 4) {
            // No X cursor right now (hidden by the game): let the real one disappear too.
            shape = null;
            cursorWidth = 0;
            cursorHeight = 0;
            view.clearGifCursorFrame();
            return;
        }
        int w = snapshot[0], h = snapshot[1], hotX = snapshot[2], hotY = snapshot[3];
        if (w <= 0 || h <= 0 || snapshot.length < 4 + w * h) return;

        if (pixels.length != w * h) pixels = new int[w * h];
        System.arraycopy(snapshot, 4, pixels, 0, w * h);
        cursorWidth = w;
        cursorHeight = h;

        ByteBuffer buffer = ByteBuffer.allocate(pixels.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asIntBuffer().put(pixels);
        buffer.position(0);
        String matched = GifCursorEngine.classifyRaw(buffer, w, h, w, hotX, hotY);
        if (matched != null) shape = matched;
    }

    private void drawFrame() {
        if (cursorWidth <= 0 || cursorHeight <= 0) return;
        String gif = GifCursorEngine.gifForShape(shape);
        Movie movie = movieFor(gif);
        if (movie == null) return;

        if (frame == null || frame.getWidth() != cursorWidth || frame.getHeight() != cursorHeight) {
            if (frame != null) frame.recycle();
            frame = Bitmap.createBitmap(cursorWidth, cursorHeight, Bitmap.Config.ARGB_8888);
        }
        frame.eraseColor(0);

        int duration = movie.duration();
        if (duration <= 0) duration = 1000;
        movie.setTime((int) (android.os.SystemClock.uptimeMillis() % duration));

        Canvas canvas = new Canvas(frame);
        int mw = movie.width(), mh = movie.height();
        if (mw > 0 && mh > 0) {
            float scale = Math.min((float) cursorWidth / mw, (float) cursorHeight / mh);
            float dx = (cursorWidth - mw * scale) * 0.5f;
            float dy = (cursorHeight - mh * scale) * 0.5f;
            canvas.save();
            canvas.translate(dx, dy);
            canvas.scale(scale, scale);
            movie.draw(canvas, 0, 0, paint);
            canvas.restore();
        }

        int[] out = new int[cursorWidth * cursorHeight];
        frame.getPixels(out, 0, cursorWidth, 0, 0, cursorWidth, cursorHeight);
        view.setGifCursorFrame(out, cursorWidth, cursorHeight);
    }

    private Movie movieFor(String gif) {
        Movie m = movies.get(gif);
        if (m == null) {
            try (InputStream is = context.getAssets().open("cursors/" + gif)) {
                m = Movie.decodeStream(is);
                if (m != null) movies.put(gif, m);
            } catch (Exception e) {
                Log.w(TAG, "gif load " + gif, e);
            }
        }
        if (m == null) {
            try (InputStream is = context.getAssets().open("cursors/arrow.gif")) {
                m = Movie.decodeStream(is);
                if (m != null) movies.put(gif, m);
            } catch (Exception ignored) {}
        }
        return m;
    }
}
