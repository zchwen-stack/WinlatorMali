package com.winlator.cmod.xserver.requests;

import static com.winlator.cmod.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;

import com.winlator.cmod.xconnector.XInputStream;
import com.winlator.cmod.xconnector.XOutputStream;
import com.winlator.cmod.xconnector.XStreamLock;
import com.winlator.cmod.xserver.Cursor;
import com.winlator.cmod.xserver.Pixmap;
import com.winlator.cmod.xserver.XClient;
import com.winlator.cmod.xserver.errors.BadIdChoice;
import com.winlator.cmod.xserver.errors.BadMatch;
import com.winlator.cmod.xserver.errors.BadPixmap;
import com.winlator.cmod.xserver.errors.XRequestError;

import java.io.IOException;

public abstract class CursorRequests {
    public static void createCursor(XClient client, XInputStream inputStream, XOutputStream outputStream) throws XRequestError {
        int cursorId = inputStream.readInt();
        int sourcePixmapId = inputStream.readInt();
        int maskPixmapId = inputStream.readInt();

        if (!client.isValidResourceId(cursorId)) throw new BadIdChoice(cursorId);

        Pixmap sourcePixmap = client.xServer.pixmapManager.getPixmap(sourcePixmapId);
        if (sourcePixmap == null) throw new BadPixmap(sourcePixmapId);

        Pixmap maskPixmap = client.xServer.pixmapManager.getPixmap(maskPixmapId);
        if (maskPixmap != null && (
            maskPixmap.drawable.visual.depth != 1 ||
            maskPixmap.drawable.width != sourcePixmap.drawable.width ||
            maskPixmap.drawable.height != sourcePixmap.drawable.height)) {
            throw new BadMatch();
        }

        byte foreRed = (byte)inputStream.readShort();
        byte foreGreen = (byte)inputStream.readShort();
        byte foreBlue = (byte)inputStream.readShort();
        byte backRed = (byte)inputStream.readShort();
        byte backGreen = (byte)inputStream.readShort();
        byte backBlue = (byte)inputStream.readShort();
        short x = inputStream.readShort();
        short y = inputStream.readShort();

        Cursor cursor = client.xServer.cursorManager.createCursor(cursorId, x, y, sourcePixmap, maskPixmap);
        if (cursor == null) throw new BadIdChoice(cursorId);
        client.xServer.cursorManager.recolorCursor(cursor, foreRed, foreGreen, foreBlue, backRed, backGreen, backBlue);
        client.registerAsOwnerOfResource(cursor);
    }

    // ------------------------------------------------------------------
    // CreateGlyphCursor (opcode 94). Glyph ids follow the X11 cursorfont.h
    // numbering (verified against mirror/libX11): left_ptr=68, xterm=152,
    // watch=150, fleur=52, sb_h_double_arrow=108, sb_v_double_arrow=116,
    // top_left_corner=134, top_right_corner=136 ... The geometric table gives
    // each glyph a conventional drawable size + hotspot; the semantic shape
    // lives in Cursor.glyph and is resolved by GifCursorEngine directly.
    // ------------------------------------------------------------------
    private static final short[][] GLYPH_GEOMETRY = new short[256][];

    private static void initGlyphGeometry() {
        // {glyphId, width, height, hotX, hotY}
        short[][] defs = {
            {12, 32, 32, 16, 16},   // bottom_left_corner (nesw)
            {14, 32, 32, 16, 16},   // bottom_right_corner (nwse)
            {24, 32, 32, 16, 16},   // circle
            {30, 32, 32, 16, 16},   // cross
            {32, 32, 32, 16, 16},   // cross_reverse
            {34, 32, 32, 16, 16},   // crosshair
            {36, 32, 32, 16, 16},   // diamond_cross
            {42, 32, 32, 16, 16},   // double_arrow
            {52, 32, 32, 16, 16},   // fleur (window drag)
            {60, 32, 32, 10, 6},    // hand2
            {64, 32, 32, 16, 16},   // icon
            {68, 32, 32, 3, 3},     // left_ptr
            {92, 32, 32, 6, 6},     // question_arrow
            {94, 32, 32, 29, 3},    // right_ptr
            {106, 32, 32, 16, 16},  // sb_down_arrow
            {108, 32, 32, 16, 16},  // sb_h_double_arrow
            {110, 32, 32, 16, 16},  // sb_left_arrow
            {112, 32, 32, 16, 16},  // sb_right_arrow
            {114, 32, 32, 16, 16},  // sb_up_arrow
            {116, 32, 32, 16, 16},  // sb_v_double_arrow
            {120, 32, 32, 16, 16},  // sizing
            {134, 32, 32, 16, 16},  // top_left_corner (nwse)
            {136, 32, 32, 16, 16},  // top_right_corner (nesw)
            {150, 32, 32, 16, 16},  // watch
            {152, 32, 32, 15, 15},  // xterm
        };
        for (short[] d : defs) GLYPH_GEOMETRY[d[0]] = d;
    }

    public static void createGlyphCursor(XClient client, XInputStream inputStream, XOutputStream outputStream) throws XRequestError {
        if (GLYPH_GEOMETRY[0] == null) initGlyphGeometry();
        int cursorId = inputStream.readInt();
        int sourceFontId = inputStream.readInt();
        int maskFontId = inputStream.readInt();
        int sourceChar = inputStream.readShort() & 0xffff;
        int maskChar = inputStream.readShort() & 0xffff;
        inputStream.readShort(); // foreRed
        inputStream.readShort(); // foreGreen
        inputStream.readShort(); // foreBlue
        inputStream.readShort(); // backRed
        inputStream.readShort(); // backGreen
        inputStream.readShort(); // backBlue

        if (!client.isValidResourceId(cursorId)) throw new BadIdChoice(cursorId);

        short[] geo = GLYPH_GEOMETRY[sourceChar & 0xff];
        short w = geo != null ? geo[1] : 32;
        short h = geo != null ? geo[2] : 32;
        short hx = geo != null ? geo[3] : 16;
        short hy = geo != null ? geo[4] : 16;

        Cursor cursor = client.xServer.cursorManager.createEmptyCursor(cursorId, w, h, hx, hy, sourceChar & 0xff);
        if (cursor == null) throw new BadIdChoice(cursorId);
        client.registerAsOwnerOfResource(cursor);
    }

    public static void freeCursor(XClient client, XInputStream inputStream, XOutputStream outputStream) throws XRequestError {
        client.xServer.cursorManager.freeCursor(inputStream.readInt());
    }

    public static void getPointerMaping(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        try (XStreamLock lock = outputStream.lock()) {
            byte[] buttonsMap = {1, 2, 3};
            byte n = (byte) buttonsMap.length;
            int padLen = -n & 3;

            outputStream.writeByte(RESPONSE_CODE_SUCCESS);
            outputStream.writeByte(n);
            outputStream.writeShort(client.getSequenceNumber());
            outputStream.writeInt((n + padLen) / 4);
            outputStream.writePad(24);

            for (byte b: buttonsMap)
                outputStream.writeByte(b);
            outputStream.writePad(padLen);
        }
    }
}
