package com.winlator.cmod.xserver;

public class Cursor extends XResource {
    public final int hotSpotX;
    public final int hotSpotY;
    public final Drawable cursorImage;
    public final Drawable sourceImage;
    public final Drawable maskImage;
    // Cached DMZ shape classification (e.g. "xterm", "fleur"), null when the
    // cursor does not match any DMZ theme shape (custom app cursors keep their
    // original pixels instead of being repainted with a GIF).
    public String gifShape;
    public boolean gifShapeResolved;
    /**
     * Cursor-font glyph id (cursorfont.h numbering) when this cursor came in
     * via CreateGlyphCursor (opcode 94) — wine's font-cursor path for standard
     * cursors. -1 for pixmap cursors, which keep the DMZ heuristic.
     */
    public int glyph = -1;
    private boolean visible = true;

    public Cursor(int id, int hotSpotX, int hotSpotY, Drawable cursorImage, Drawable sourceImage, Drawable maskImage) {
        super(id);
        this.hotSpotX = hotSpotX;
        this.hotSpotY = hotSpotY;
        this.cursorImage = cursorImage;
        this.sourceImage = sourceImage;
        this.maskImage = maskImage;
    }

    public boolean isVisible() {
        return visible;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }
}
