package com.winlator.cmod.core;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import com.winlator.cmod.R;

/**
 * One soft click for every tappable control of the main UI (Bannerulator's TV mode feel):
 * buttons, menu items, list rows and checkboxes play {@code res/raw/ui_click.wav} on press.
 * Games are untouched: the X server activity never installs this.
 *
 * <p>SoundPool keeps the sample decoded, so a tap costs no disk I/O and only a few
 * milliseconds of mixing; it is loaded lazily on the first press and never blocks the UI
 * thread beyond that.
 */
public final class UiSounds {
    private static final String TAG = "UiSounds";
    private static SoundPool pool;
    private static int clickId;
    private static boolean loaded;
    private static long lastPlayed;

    private UiSounds() {}

    private static synchronized void ensure(Context context) {
        if (loaded) return;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            pool = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build();
            pool.setOnLoadCompleteListener((p, sampleId, status) -> { if (status != 0) Log.w(TAG, "click sample load failed"); });
            clickId = pool.load(context, R.raw.ui_click, 1);
            loaded = true;
        } catch (Throwable t) {
            Log.w(TAG, "sound pool unavailable", t);
        }
    }

    /** Plays the click (rate-limited to one per 40 ms so a drag over a list does not rattle). */
    public static void click(Context context) {
        if (context == null) return;
        ensure(context.getApplicationContext());
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastPlayed < 40) return;
        lastPlayed = now;
        try {
            if (pool != null && clickId != 0) pool.play(clickId, 0.8f, 0.8f, 1, 0, 1.0f);
        } catch (Throwable ignored) {}
    }

    /**
     * Call from {@link Activity#dispatchTouchEvent}: plays when the press lands on a clickable
     * (or long-clickable) view, including the children of a clickable row.
     */
    public static boolean onTouch(Activity activity, MotionEvent event) {
        if (event == null || event.getActionMasked() != MotionEvent.ACTION_DOWN) return false;
        try {
            View decor = activity.getWindow().getDecorView();
            View hit = findHit(decor, event.getX(), event.getY(), 0);
            for (View v = hit; v != null; ) {
                if (v.isClickable() || v.isLongClickable()) {
                    if (v.isEnabled()) click(activity);
                    return true;
                }
                ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static View findHit(View view, float x, float y, int depth) {
        if (view == null || depth > 60) return null;
        if (x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) return null;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            // Top-most child first.
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = group.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) continue;
                View hit = findHit(child, x - child.getLeft(), y - child.getTop(), depth + 1);
                if (hit != null) return hit;
            }
        }
        return view;
    }
}
