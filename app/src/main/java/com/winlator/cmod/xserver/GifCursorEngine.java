package com.winlator.cmod.xserver;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.util.Log;


import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Animated GIF cursor overlay (Nahida pack): every live X server cursor that
 * matches a wine/DMZ theme shape is repainted at ~16fps with the current frame
 * of the matching GIF — text fields get the beam animation, busy windows the
 * busy one, move/resize windows the move set, etc.
 *
 * <p>Shape identification is a weighted 17-dimension nearest-neighbour match
 * against the reference feature vectors of the DMZ Xcursor theme that the wine
 * rootfs ships (imagefs /usr/share/icons/dmz, forced through the root window
 * RESOURCE_MANAGER by DesktopHelper.setupXResources with Xcursor.size=20, so
 * wine system cursors always arrive as those exact 20x20 bitmaps). Cursors that
 * do not confidently match any DMZ shape (game/app custom cursors) are left
 * untouched instead of being replaced by a wrong animation.
 *
 * <p>The on-screen cursor size follows the "gif_cursor_scale" preference
 * (applied by GLRenderer in GL mode and natively by DisplayX), the frame itself
 * is painted aspect-preserving into each cursor drawable. Two extra
 * preferences pick the animation style of the move family and the busy family,
 * which makes all 25 GIFs of the pack reachable.
 */
public class GifCursorEngine {
    private static final String TAG = "GifCursorEngine";
    private static final long FRAME_INTERVAL_MS = 60;
    public static final String PREF_SCALE = "gif_cursor_scale";
    public static final String PREF_MOVE_STYLE = "gif_cursor_move_style";
    public static final String PREF_BUSY_STYLE = "gif_cursor_busy_style";

    private static volatile float cursorScale = 1.0f;
    /** Paint the busy animation on every cursor (used while Wine is still loading). */
    private static volatile boolean forceBusy = false;
    private static volatile int moveStyle = 0;
    private static volatile int busyStyle = 0;

    private static final String GIF_DEFAULT = "arrow.gif";

    // ------------------------------------------------------------------
    // DMZ reference feature vectors (17 dims, extracted from the 20x20 Xcur
    // images of /usr/share/icons/dmz/cursors with an alpha threshold of 64):
    //   [0]  hxr    hotspotX / width
    //   [1]  hyr    hotspotY / height
    //   [2]  fill   visible pixel count / area
    //   [3]  crowr  middle row visible count / width
    //   [4]  ccolr  middle column visible count / height
    //   [5]  hm     1 when horizontally mirror symmetric
    //   [6]  vm     1 when vertically mirror symmetric
    //   [7]  dm     1 when main-diagonal symmetric
    //   [8]  da     1 when anti-diagonal symmetric
    //   [9]  topc   density of the top-centre third
    //   [10] botc   density of the bottom-centre third
    //   [11] lefc   density of the left-centre third
    //   [12] rigc   density of the right-centre third
    //   [13] tl     density of the top-left quadrant
    //   [14] tr     density of the top-right quadrant
    //   [15] bl     density of the bottom-left quadrant
    //   [16] br     density of the bottom-right quadrant
    // ------------------------------------------------------------------
    private static final String[] SHAPE_NAMES = {
        "left_ptr", "xterm", "watch", "left_ptr_watch", "cross", "hand2",
        "question_arrow", "not-allowed", "fleur", "v_double_arrow",
        "h_double_arrow", "top_left_corner", "top_right_corner", "icon"
    };

    private static final float[][] SHAPE_REFS = {
        {0.0000f, 0.0000f, 0.3600f, 0.6000f, 0.2000f, 0, 0, 0, 0, 0.0238f, 0.4490f, 1.0000f, 0.0000f, 0.6400f, 0.0100f, 0.7300f, 0.0600f},
        {0.5000f, 0.5000f, 0.3600f, 0.2000f, 1.0000f, 1, 1, 0, 0, 0.8571f, 0.8163f, 0.0000f, 0.0000f, 0.3600f, 0.3600f, 0.3600f, 0.3600f},
        {0.5000f, 0.5000f, 0.5500f, 0.3500f, 1.0000f, 0, 1, 0, 0, 1.0000f, 1.0000f, 0.0714f, 0.3061f, 0.5000f, 0.6000f, 0.5000f, 0.6000f},
        {0.0000f, 0.0000f, 0.5800f, 0.9500f, 0.2000f, 0, 0, 0, 0, 0.0238f, 0.5918f, 1.0000f, 0.6531f, 0.6400f, 0.1900f, 0.7300f, 0.7600f},
        {0.5000f, 0.5000f, 0.3600f, 1.0000f, 1.0000f, 1, 1, 1, 1, 0.5714f, 0.5714f, 0.5714f, 0.5714f, 0.3600f, 0.3600f, 0.3600f, 0.3600f},
        {0.3000f, 0.0000f, 0.5650f, 0.8000f, 0.8000f, 0, 0, 0, 0, 0.5952f, 1.0000f, 0.5714f, 0.6939f, 0.5500f, 0.3800f, 0.6000f, 0.7300f},
        {0.4000f, 0.4000f, 0.3475f, 0.2500f, 0.9000f, 0, 0, 0, 0, 0.9048f, 0.7143f, 0.0952f, 0.1429f, 0.4300f, 0.4500f, 0.2500f, 0.2600f},
        {0.5000f, 0.5000f, 0.5100f, 0.4500f, 0.4500f, 0, 0, 1, 1, 0.5238f, 0.4490f, 0.5238f, 0.4490f, 0.6100f, 0.4100f, 0.4100f, 0.6100f},
        {0.5000f, 0.5000f, 0.5000f, 1.0000f, 1.0000f, 1, 1, 1, 1, 0.8333f, 0.7959f, 0.8333f, 0.7959f, 0.5000f, 0.5000f, 0.5000f, 0.5000f},
        {0.5000f, 0.5000f, 0.3800f, 0.2500f, 1.0000f, 0, 1, 0, 0, 0.8333f, 0.8571f, 0.0476f, 0.0816f, 0.3300f, 0.4300f, 0.3300f, 0.4300f},
        {0.5000f, 0.5000f, 0.3800f, 1.0000f, 0.2500f, 1, 0, 0, 0, 0.0714f, 0.0612f, 0.8571f, 0.8776f, 0.4300f, 0.4300f, 0.3300f, 0.3300f},
        {0.5000f, 0.5000f, 0.4000f, 0.7000f, 0.7000f, 0, 0, 1, 1, 0.5000f, 0.4082f, 0.5000f, 0.4082f, 0.6400f, 0.1600f, 0.1600f, 0.6400f},
        {0.5000f, 0.5000f, 0.4000f, 0.7000f, 0.7000f, 0, 0, 1, 1, 0.4048f, 0.5102f, 0.4048f, 0.5102f, 0.1600f, 0.6400f, 0.6400f, 0.1600f},
        {0.5000f, 0.5000f, 0.7200f, 0.6000f, 0.6000f, 1, 1, 1, 1, 0.8571f, 0.7347f, 0.8571f, 0.7347f, 0.7200f, 0.7200f, 0.7200f, 0.7200f}
    };

    private static final float[] WEIGHTS = {3, 3, 1, 1, 1, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1};
    // Second pass ignores the hotspot (libXcursor guarantees the mask and the
    // hotspot come from the same Xcur chunk, but the mask may be shifted by
    // anti-aliasing rounding in themed bitmaps).
    private static final float[] WEIGHTS_STRUCT = {0, 0, 1, 1, 1, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1};
    // Re-run the structural pass when the full-feature distance is ambiguous.
    private static final float FALLBACK_DIST = 0.35f;
    // Accept as a DMZ cursor only below this distance. Measured separation:
    // real DMZ cursors score <= 0.12, unrelated blob cursors >= 0.99.
    private static final float MATCH_ACCEPT = 0.45f;

    // Move-family directories inside assets/cursors (each holds move/ns/we/
    // nesw/nwse GIFs).
    private static final String[] MOVE_STYLE_DIRS = {"移动（e笑", "移动（四叶", "移动（头叶"};
    // The "move" GIF of each style has a style-specific file name.
    private static final String[] MOVE_STYLE_MOVE_GIF = {"move（e.gif", "move（四叶实心.gif", "move.gif"};
    // Busy-family animations for watch / left_ptr_watch. "watch" is the plain
    // hourglass (Windows IDC_WAIT), "left_ptr_watch" the arrow plus hourglass
    // (IDC_APPSTARTING / "working"). Both shapes must resolve to a real file:
    // the busy-pack GIF keeps a space before its parenthesis, so a name without
    // it silently failed to load and the pointer froze on the previous frame.
    private static final String[] BUSY_STYLE_GIFS = {"busy.gif", "busy （草晶蝶.gif", "working.gif", "working（兰.gif"};
    private static final String[] BUSY_GIFS = {"busy.gif", "busy （草晶蝶.gif"};
    private static final String[] WORKING_GIFS = {"working.gif", "working（兰.gif"};

    private final XServer xServer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Movie> movies = new HashMap<>();
    private final ArrayList<Cursor> snapshot = new ArrayList<>();

    private int tickCount = 0;
    private volatile boolean running = false;

    // Per-size paint surface. The desktop pointer and a 32x32 glyph cursor can
    // alternate every frame while Wine starts; a single shared bitmap was
    // recycled and reallocated on each switch, which made the animation stutter.
    private final Map<Long, FrameSurface> surfaces = new HashMap<>();

    private static final class FrameSurface {
        final Bitmap bitmap;
        final Canvas canvas = new Canvas();
        final int[] pixels;
        final ByteBuffer buffer;

        FrameSurface(int w, int h) {
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            canvas.setBitmap(bitmap);
            pixels = new int[w * h];
            buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        }

        void recycle() {
            canvas.setBitmap(null);
            bitmap.recycle();
        }
    }

    private android.content.res.AssetManager assets;

    public GifCursorEngine(XServer xServer, Context context) {
        this.xServer = xServer;
        if (context != null) assets = context.getAssets();
        try {
            SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(context);
            setCursorScale(sp.getFloat(PREF_SCALE, 1.0f));
            moveStyle = clampStyle(sp.getInt(PREF_MOVE_STYLE, 0), MOVE_STYLE_DIRS.length);
            busyStyle = clampStyle(sp.getInt(PREF_BUSY_STYLE, 0), BUSY_STYLE_GIFS.length);
        } catch (Exception ignored) {}
    }

    public static float getCursorScale() {
        return cursorScale;
    }

    public static void setCursorScale(float value) {
        cursorScale = Math.max(0.5f, Math.min(3.0f, value));
        // DisplayX mode scales the cursor SurfaceControl natively; GL mode
        // reads getCursorScale() per frame.
        try { nativeSetScale(cursorScale); } catch (Throwable ignored) {}
    }

    public static void setForceBusy(boolean value) {
        forceBusy = value;
    }

    public static boolean isForceBusy() {
        return forceBusy;
    }

    public static void setMoveStyle(int value) {
        moveStyle = clampStyle(value, MOVE_STYLE_DIRS.length);
    }

    public static void setBusyStyle(int value) {
        busyStyle = clampStyle(value, BUSY_STYLE_GIFS.length);
    }

    private static int clampStyle(int value, int count) {
        return Math.max(0, Math.min(count - 1, value));
    }

    private static native void nativeSetScale(float scale);

    private static native void nativeRequestCursorRepaint();

    public void start() {
        if (running) return;
        running = true;
        handler.postDelayed(this::tick, FRAME_INTERVAL_MS);
    }

    public void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        for (FrameSurface s : surfaces.values()) s.recycle();
        surfaces.clear();
        movies.clear();
    }

    private Movie movieFor(String gif) {
        Movie m = movies.get(gif);
        if (m == null && assets != null) {
            try (InputStream is = assets.open("cursors/" + gif)) {
                m = Movie.decodeStream(is);
                if (m != null) movies.put(gif, m);
            } catch (Exception e) {
                Log.w(TAG, "gif load " + gif, e);
            }
        }
        if (m == null) m = movies.get(GIF_DEFAULT);
        return m;
    }

    // ------------------------------------------------------------------
    // Shape classification
    // ------------------------------------------------------------------

    /**
     * Classify a live cursor against the DMZ reference shapes. Returns the DMZ
     * shape name, or null when no shape matches confidently (custom cursor —
     * the caller then keeps the original pixels).
     */
    // Cursor-font glyph id (cursorfont.h, verified against mirror/libX11) ->
    // DMZ shape name. This is the CreateGlyphCursor path (opcode 94) that
    // wine takes for every standard cursor when Xcursor is unavailable, so
    // the mapping is exact — no pixel heuristic runs for these cursors.
    private static final java.util.HashMap<Integer, String> GLYPH_SHAPES = new java.util.HashMap<>();
    private static void initGlyphShapes() {
        if (!GLYPH_SHAPES.isEmpty()) return;
        GLYPH_SHAPES.put(68, "left_ptr");          // XC_left_ptr
        GLYPH_SHAPES.put(94, "left_ptr");          // XC_right_ptr
        GLYPH_SHAPES.put(152, "xterm");            // XC_xterm
        GLYPH_SHAPES.put(150, "watch");            // XC_watch
        GLYPH_SHAPES.put(30, "cross");             // XC_cross
        GLYPH_SHAPES.put(32, "cross");             // XC_cross_reverse
        GLYPH_SHAPES.put(34, "cross");             // XC_crosshair
        GLYPH_SHAPES.put(36, "cross");             // XC_diamond_cross
        GLYPH_SHAPES.put(42, "cross");             // XC_double_arrow
        GLYPH_SHAPES.put(60, "hand2");             // XC_hand2
        GLYPH_SHAPES.put(92, "question_arrow");    // XC_question_arrow
        GLYPH_SHAPES.put(52, "fleur");             // XC_fleur — window drag
        GLYPH_SHAPES.put(116, "v_double_arrow");   // XC_sb_v_double_arrow
        GLYPH_SHAPES.put(114, "v_double_arrow");   // XC_sb_up_arrow
        GLYPH_SHAPES.put(106, "v_double_arrow");   // XC_sb_down_arrow
        GLYPH_SHAPES.put(108, "h_double_arrow");   // XC_sb_h_double_arrow
        GLYPH_SHAPES.put(110, "h_double_arrow");   // XC_sb_left_arrow
        GLYPH_SHAPES.put(112, "h_double_arrow");   // XC_sb_right_arrow
        GLYPH_SHAPES.put(134, "top_left_corner");  // XC_top_left_corner (NW-SE)
        GLYPH_SHAPES.put(14, "top_left_corner");   // XC_bottom_right_corner (NW-SE)
        GLYPH_SHAPES.put(136, "top_right_corner"); // XC_top_right_corner (NE-SW)
        GLYPH_SHAPES.put(12, "top_right_corner");  // XC_bottom_left_corner (NE-SW)
        GLYPH_SHAPES.put(64, "icon");              // XC_icon
        GLYPH_SHAPES.put(24, "icon");              // XC_circle
        GLYPH_SHAPES.put(120, "fleur");            // XC_sizing — drag family
    }

    static String classify(Cursor c) {
        if (c.glyph >= 0) {
            initGlyphShapes();
            String shape = GLYPH_SHAPES.get(c.glyph);
            return shape != null ? shape : "left_ptr";
        }
        return classifyPixmap(c);
    }

    static String classifyPixmap(Cursor c) {
        if (c == null || c.cursorImage == null) return null;
        float[] f = features(c);
        if (f == null) return null;

        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < SHAPE_REFS.length; i++) {
            float d = dist(f, SHAPE_REFS[i], WEIGHTS);
            if (d < bestDist) { bestDist = d; best = i; }
        }
        if (best < 0) return null;

        if (bestDist >= FALLBACK_DIST) {
            int best2 = -1;
            float bestDist2 = Float.MAX_VALUE;
            for (int i = 0; i < SHAPE_REFS.length; i++) {
                float d = dist(f, SHAPE_REFS[i], WEIGHTS_STRUCT);
                if (d < bestDist2) { bestDist2 = d; best2 = i; }
            }
            if (best2 >= 0 && bestDist2 < bestDist) {
                bestDist = bestDist2;
                best = best2;
            }
        }

        if (bestDist >= MATCH_ACCEPT) return null;
        return SHAPE_NAMES[best];
    }

    private static float dist(float[] a, float[] b, float[] w) {
        float d = 0;
        for (int i = 0; i < a.length; i++) {
            float diff = a[i] - b[i];
            d += w[i] * diff * diff;
        }
        return d;
    }

    /**
     * Extract the 17 reference features from the (already recoloured) cursor
     * image. Visibility is "any colour byte non-zero", which is layout
     * independent (the drawable memory is BGRA while DMZ cursors are
     * monochrome, so R/G/B order never matters here).
     */
    private static float[] features(Cursor c) {
        Drawable d = c.cursorImage;
        if (d == null) return null;
        return features(d.getData(), d.width, d.height, d.getStride(), c.hotSpotX, c.hotSpotY);
    }

    /** Same 17 features straight from a raw BGRA buffer (native X++ cursor readback). */
    static float[] features(ByteBuffer data, int w, int h, int stride, int hotX, int hotY) {
        if (w <= 0 || h <= 0 || data == null) return null;
        int cap = data.capacity();
        int rowBytes = stride * 4;
        if (cap < rowBytes * h) stride = w; // defensive: unexpected buffer size
        if (cap < w * 4 * h) return null;

        int n = 0;
        int crow = 0, ccol = 0;
        int topc = 0, botc = 0, lefc = 0, rigc = 0, tl = 0, tr = 0, bl = 0, br = 0;
        int y13 = h / 3, y23 = 2 * h / 3, x13 = w / 3, x23 = 2 * w / 3, y12 = h / 2, x12 = w / 2;
        int topcArea = y13 * (x23 - x13);
        int botcArea = (h - y23) * (x23 - x13);
        int lefcArea = (y23 - y13) * x13;
        int rigcArea = (y23 - y13) * (w - x23);
        int tlArea = y12 * x12, trArea = y12 * (w - x12), blArea = (h - y12) * x12, brArea = (h - y12) * (w - x12);
        boolean hm = true, vm = true, dm = true, da = true;
        boolean square = w == h;

        for (int y = 0; y < h; y++) {
            int row = y * rowBytes;
            for (int x = 0; x < w; x++) {
                int i = row + x * 4;
                boolean vis = data.get(i) != 0 || data.get(i + 1) != 0 || data.get(i + 2) != 0 || data.get(i + 3) != 0;
                if (!vis) continue;
                n++;
                if (y == h / 2) crow++;
                if (x == w / 2) ccol++;
                if (y < y13 && x >= x13 && x < x23) topc++;
                else if (y >= y23 && x >= x13 && x < x23) botc++;
                if (y >= y13 && y < y23) {
                    if (x < x13) lefc++;
                    else if (x >= x23) rigc++;
                }
                if (y < y12 && x < x12) tl++;
                else if (y < y12 && x >= x12) tr++;
                else if (y >= y12 && x < x12) bl++;
                else br++;
            }
        }
        if (n == 0) return null;

        // Symmetry tests (row-wise mirror compares pixel visibility).
        for (int y = 0; y < h && (hm || vm || dm || da); y++) {
            for (int x = 0; x < w; x++) {
                boolean a = vis(data, rowBytes, w, h, x, y);
                if (hm && a != vis(data, rowBytes, w, h, w - 1 - x, y)) hm = false;
                if (vm && a != vis(data, rowBytes, w, h, x, h - 1 - y)) vm = false;
                if (square && dm && a != vis(data, rowBytes, w, h, y, x)) dm = false;
                if (square && da && a != vis(data, rowBytes, w, h, h - 1 - x, w - 1 - y)) da = false;
            }
        }

        float[] f = new float[17];
        f[0] = (float) hotX / w;
        f[1] = (float) hotY / h;
        f[2] = (float) n / (w * h);
        f[3] = (float) crow / w;
        f[4] = (float) ccol / h;
        f[5] = hm ? 1 : 0;
        f[6] = vm ? 1 : 0;
        f[7] = square && dm ? 1 : 0;
        f[8] = square && da ? 1 : 0;
        f[9] = topcArea > 0 ? (float) topc / topcArea : 0;
        f[10] = botcArea > 0 ? (float) botc / botcArea : 0;
        f[11] = lefcArea > 0 ? (float) lefc / lefcArea : 0;
        f[12] = rigcArea > 0 ? (float) rigc / rigcArea : 0;
        f[13] = tlArea > 0 ? (float) tl / tlArea : 0;
        f[14] = trArea > 0 ? (float) tr / trArea : 0;
        f[15] = blArea > 0 ? (float) bl / blArea : 0;
        f[16] = brArea > 0 ? (float) br / brArea : 0;
        return f;
    }

    private static boolean vis(ByteBuffer data, int rowBytes, int w, int h, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return false;
        int i = y * rowBytes + x * 4;
        return data.get(i) != 0 || data.get(i + 1) != 0 || data.get(i + 2) != 0 || data.get(i + 3) != 0;
    }

    // ------------------------------------------------------------------
    // GIF mapping
    // ------------------------------------------------------------------

    /** Shape of a raw BGRA cursor buffer (native X++ readback), null when no confident match. */
    static String classifyRaw(ByteBuffer data, int w, int h, int stride, int hotX, int hotY) {
        float[] f = features(data, w, h, stride, hotX, hotY);
        if (f == null) return null;

        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < SHAPE_REFS.length; i++) {
            float d = dist(f, SHAPE_REFS[i], WEIGHTS);
            if (d < bestDist) { bestDist = d; best = i; }
        }
        if (best < 0) return null;

        if (bestDist >= FALLBACK_DIST) {
            int best2 = -1;
            float bestDist2 = Float.MAX_VALUE;
            for (int i = 0; i < SHAPE_REFS.length; i++) {
                float d = dist(f, SHAPE_REFS[i], WEIGHTS_STRUCT);
                if (d < bestDist2) { bestDist2 = d; best2 = i; }
            }
            if (best2 >= 0 && bestDist2 < bestDist) {
                bestDist = bestDist2;
                best = best2;
            }
        }

        if (bestDist >= MATCH_ACCEPT) return null;
        return SHAPE_NAMES[best];
    }

    /** DMZ shape -> GIF asset path (style preferences applied). */
    static String gifForShape(String shape) {
        if (shape == null) return GIF_DEFAULT;
        switch (shape) {
            case "left_ptr": return "arrow.gif";
            case "xterm": return "beam.gif";
            case "cross": return "cross.gif";
            case "hand2": return "link.gif";
            case "question_arrow": return "link散猫猫.gif";
            case "not-allowed": return "no.gif";
            case "icon": return "working.gif";
            case "watch": {
                // Hourglass: Windows IDC_WAIT -> the busy pack.
                return BUSY_GIFS[clampStyle(busyStyle, BUSY_STYLE_GIFS.length) % BUSY_GIFS.length];
            }
            case "left_ptr_watch": {
                // Arrow + hourglass: Windows IDC_APPSTARTING ("working").
                return WORKING_GIFS[clampStyle(busyStyle, BUSY_STYLE_GIFS.length) % WORKING_GIFS.length];
            }
            case "fleur":
            case "v_double_arrow":
            case "h_double_arrow":
            case "top_left_corner":
            case "top_right_corner": {
                String dir = MOVE_STYLE_DIRS[clampStyle(moveStyle, MOVE_STYLE_DIRS.length)];
                String file;
                switch (shape) {
                    case "fleur": file = MOVE_STYLE_MOVE_GIF[clampStyle(moveStyle, MOVE_STYLE_DIRS.length)]; break;
                    case "v_double_arrow": file = "ns.gif"; break;
                    case "h_double_arrow": file = "we.gif"; break;
                    // top_left_corner is the "\" (NW-SE) arrow, top_right_corner the "/" (NE-SW) one.
                    case "top_left_corner": file = "nwse.gif"; break;
                    default: file = "nesw.gif"; break;
                }
                return dir + "/" + file;
            }
            default: return GIF_DEFAULT;
        }
    }

    // ------------------------------------------------------------------
    // Repaint loop
    // ------------------------------------------------------------------

    private void tick() {
        if (!running) return;
        try {
            boolean anyPainted = false;
            try (XLock ignored = xServer.lock(XServer.Lockable.CURSOR_MANAGER)) {
                snapshot.clear();
                CursorManager cm = xServer.cursorManager;
                snapshot.addAll(cm.getVisibleCursors());
                for (Cursor c : snapshot) {
                    Drawable d = c.cursorImage;
                    if (d == null || d.width <= 0 || d.height <= 0) continue;
                    String shape;
                    if (forceBusy) {
                        // Wine is still starting: show the "working" (arrow +
                        // hourglass) animation on the desktop pointer until the
                        // first window really paints. This is the X cursor, not
                        // the preloader spinner.
                        shape = "left_ptr_watch";
                    } else {
                        shape = c.gifShape;
                        if (shape == null && !c.gifShapeResolved) {
                            shape = classify(c);
                            c.gifShape = shape;
                            c.gifShapeResolved = true;
                        }
                    }
                    if (shape == null) continue; // custom cursor: keep original pixels
                    Movie m = movieFor(gifForShape(shape));
                    if (m != null && m.duration() > 0) {
                        int t = (int) ((tickCount * FRAME_INTERVAL_MS) % m.duration());
                        m.setTime(t);
                        paintFrame(d, m);
                        anyPainted = true;
                    }
                }
            }

            if (anyPainted && xServer.isDisplayX()) {
                // DisplayX latches the cursor AHB only on bind; re-latch it so
                // the freshly painted GIF frame reaches the SurfaceControl.
                try { nativeRequestCursorRepaint(); } catch (Throwable ignored) {}
            }
            else if (anyPainted) {
                // Native EGL renderer path: request a frame. The cursor drawables are
                // AHardwareBuffer-backed and the freshly painted GIF frame is already in
                // that shared memory, so the EGLImage textures sample the new pixels.
                com.winlator.cmod.widget.XServerView view = xServer.getRenderer();
                if (view != null) {
                    // Vulkan keeps its own cursor texture: it only changes when the X
                    // cursor object does, so re-upload every animated frame explicitly.
                    com.winlator.cmod.renderer.vulkan.VulkanRenderer vr = view.getVulkanRenderer();
                    if (vr != null) {
                        try { vr.refreshCursorImage(); } catch (Throwable ignored) {}
                    }
                    view.requestRender();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "tick", e);
        }
        tickCount++;
        if (running) handler.postDelayed(this::tick, FRAME_INTERVAL_MS);
    }

    private void paintFrame(Drawable d, Movie movie) {
        int w = d.width, h = d.height;
        long key = ((long)w << 32) | (h & 0xffffffffL);
        FrameSurface fs = surfaces.get(key);
        if (fs == null) {
            fs = new FrameSurface(w, h);
            surfaces.put(key, fs);
        }
        fs.bitmap.eraseColor(0);
        float scale = Math.min(w / (float) movie.width(), h / (float) movie.height());
        fs.canvas.save();
        fs.canvas.translate((w - movie.width() * scale) / 2f, (h - movie.height() * scale) / 2f);
        fs.canvas.scale(scale, scale);
        movie.draw(fs.canvas, 0, 0);
        fs.canvas.restore();

        fs.bitmap.getPixels(fs.pixels, 0, w, 0, 0, w, h);

        // X cursor pixels are 0xAARRGGBB words, i.e. B,G,R,A in little-endian
        // memory (see Drawable.fillRect's unpackColor and the native copyAreaOp).
        // getPixels() hands back ARGB ints, so the blue channel is written first;
        // writing R,G,B,A here swapped red and blue in every coloured GIF frame.
        fs.buffer.rewind();
        for (int p : fs.pixels) {
            fs.buffer.put((byte) (p & 0xff));
            fs.buffer.put((byte) (p >>> 8 & 0xff));
            fs.buffer.put((byte) (p >>> 16 & 0xff));
            fs.buffer.put((byte) (p >>> 24 & 0xff));
        }
        fs.buffer.rewind();
        d.drawImage((short) 0, (short) 0, (short) 0, (short) 0, (short) w, (short) h, (byte) 32, fs.buffer, (short) w, (short) h);
    }
}
