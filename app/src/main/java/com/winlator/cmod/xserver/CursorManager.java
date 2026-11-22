package com.winlator.cmod.xserver;

import android.util.SparseArray;

import java.nio.IntBuffer;
import java.util.ArrayList;

public class CursorManager extends XResourceManager {
    private final SparseArray<Cursor> cursors = new SparseArray<>();
    private final DrawableManager drawableManager;
    private final ArrayList<OnCursorModificationListener> listeners = new ArrayList<>();

    public interface OnCursorModificationListener {
        default void onCreateCursor(Cursor cursor) {}
        default void onFreeCursor(Cursor cursor) {}
    }

    public CursorManager(DrawableManager drawableManager) {
        this.drawableManager = drawableManager;
    }

    public Cursor getCursor(int id) {
        return cursors.get(id);
    }

    public java.util.ArrayList<Cursor> getVisibleCursors() {
        java.util.ArrayList<Cursor> out = new java.util.ArrayList<>();
        for (int i = 0; i < cursors.size(); i++) {
            Cursor c = cursors.valueAt(i);
            if (c != null && c.isVisible()) out.add(c);
        }
        return out;
    }

    /**
     * Creates a cursor backed by an empty drawable of the given geometry —
     * the CreateGlyphCursor path. The GIF engine paints the real pixels frame
     * by frame, keyed on the stored glyph id (see GifCursorEngine).
     */
    public Cursor createEmptyCursor(int id, short width, short height, short hotX, short hotY, int glyph) {
        if (cursors.indexOfKey(id) >= 0) return null;
        Drawable drawable = drawableManager.createDrawable(0, width, height, null);
        Cursor cursor = new Cursor(id, hotX, hotY, drawable, drawable, null);
        cursor.glyph = glyph;
        cursors.put(id, cursor);
        triggerOnCreateResourceListener(cursor);
        triggerOnCreateCursor(cursor);
        return cursor;
    }

    public Cursor createCursor(int id, short x, short y, Pixmap sourcePixmap, Pixmap maskPixmap) {
        if (cursors.indexOfKey(id) >= 0) return null;
        Drawable drawable = drawableManager.createDrawable(0, sourcePixmap.drawable.width, sourcePixmap.drawable.height, sourcePixmap.drawable.visual);
        Cursor cursor = new Cursor(id, x, y, drawable, sourcePixmap.drawable, maskPixmap != null ? maskPixmap.drawable : null);
        cursors.put(id, cursor);
        triggerOnCreateResourceListener(cursor);
        triggerOnCreateCursor(cursor);
        return cursor;
    }

    public void freeCursor(int id) {
        Cursor cursor = cursors.get(id);
        triggerOnFreeResourceListener(cursor);
        triggerOnFreeCursor(cursor);
        cursors.remove(id);
    }

    public void addOnCursorModificationListener(OnCursorModificationListener listener) {
        listeners.add(listener);
    }

    public void removeOnCursorModificationListener(OnCursorModificationListener listener) {
        listeners.remove(listener);
    }

    private void triggerOnCreateCursor(Cursor cursor) {
        for (int i = listeners.size() - 1; i >= 0; i--) {
            listeners.get(i).onCreateCursor(cursor);
        }
    }

    private void triggerOnFreeCursor(Cursor cursor) {
        if (cursor != null) {
            for (int i = listeners.size() - 1; i >= 0; i--) {
                listeners.get(i).onFreeCursor(cursor);
            }
        }
    }

    private static boolean isEmptyMaskImage(Drawable maskImage) {
        IntBuffer maskData = maskImage.getData().asIntBuffer();
        boolean result = true;
        for (int i = 0; i < maskData.capacity(); i++) {
            if (maskData.get(i) != 0x000000) {
                result = false;
                break;
            }
        }
        return result;
    }

    public void recolorCursor(Cursor cursor, byte foreRed, byte foreGreen, byte foreBlue, byte backRed, byte backGreen, byte backBlue) {
        if (cursor.maskImage != null) {
            boolean visible = !isEmptyMaskImage(cursor.maskImage);
            cursor.setVisible(visible);
            if (visible) {
                cursor.cursorImage.drawAlphaMaskedBitmap(foreRed, foreGreen, foreBlue, backRed, backGreen, backBlue, cursor.sourceImage, cursor.maskImage);
                triggerOnCreateCursor(cursor);
            }
        }
    }
}
