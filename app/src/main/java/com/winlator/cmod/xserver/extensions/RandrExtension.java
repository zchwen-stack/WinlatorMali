package com.winlator.cmod.xserver.extensions;

import static com.winlator.cmod.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;

import com.winlator.cmod.xconnector.XInputStream;
import com.winlator.cmod.xconnector.XOutputStream;
import com.winlator.cmod.xconnector.XStreamLock;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.XClient;
import com.winlator.cmod.xserver.errors.BadImplementation;
import com.winlator.cmod.xserver.errors.XRequestError;

import java.io.IOException;

/**
 * RandR 1.2 server: one CRTC, one output and the mode table the container advertises.
 *
 * <p>1.2 is what Wine 10/11 and Mesa's X11 WSI actually negotiate: they enumerate display
 * devices through GetScreenResources / GetOutputInfo / GetCrtcInfo and change the mode with
 * SetCrtcConfig. Every reply length below is the exact payload the protocol promises - Xlib
 * reads the announced reply in full, so a reply that declares more bytes than it writes
 * blocks the client forever (the "session alive, no window" Proton 11 hang). The old 1.0/1.1
 * requests (GetScreenInfo, SetScreenConfigAndRate) are kept for older clients.
 */
public class RandrExtension implements Extension {
    public static final byte MAJOR_OPCODE = -105;

    private static final byte FIRST_EVENT_ID = 65;
    private static final short RR_ROTATE_0 = 1;
    private static final byte SET_OF_ROTATIONS = (byte)RR_ROTATE_0;
    private static final int CONNECTION_CONNECTED = 1;

    // Ids handed out to 1.2 clients. RandR ids are opaque XIDs; they never enter the resource
    // table, so they only need to be stable and distinct from each other.
    private static final int CRTC_ID = 0x00A1B2C3;
    private static final int OUTPUT_ID = 0x00D4E5F6;
    private static final int MODE_ID_BASE = 0x00C00000;
    private static final String OUTPUT_NAME = "Winlator";

    private static abstract class ClientOpcodes {
        private static final byte QUERY_VERSION = 0;
        private static final byte SET_SCREEN_CONFIG = 2;
        private static final byte SELECT_INPUT = 4;
        private static final byte GET_SCREEN_INFO = 5;
        private static final byte GET_SCREEN_SIZE_RANGE = 6;
        private static final byte SET_SCREEN_SIZE = 7;
        private static final byte GET_SCREEN_RESOURCES = 8;
        private static final byte GET_OUTPUT_INFO = 9;
        private static final byte LIST_OUTPUT_PROPERTIES = 10;
        private static final byte GET_OUTPUT_PROPERTY = 15;
        private static final byte GET_CRTC_INFO = 20;
        private static final byte SET_CRTC_CONFIG = 21;
        private static final byte GET_CRTC_GAMMA_SIZE = 22;
        private static final byte GET_CRTC_GAMMA = 23;
        private static final byte SET_CRTC_GAMMA = 24;
        private static final byte GET_SCREEN_RESOURCES_CURRENT = 25;
        private static final byte SET_OUTPUT_PRIMARY = 30;
        private static final byte GET_OUTPUT_PRIMARY = 31;
    }

    private static final short[][] COMMON_MODES = {
        // 4:3
        {320, 240}, {400, 300}, {512, 384}, {640, 480}, {800, 600}, {1024, 768},
        {1152, 864}, {1280, 960}, {1400, 1050}, {1600, 1200}, {1920, 1440},
        {2048, 1536}, {2560, 1920}, {3200, 2400},
        // 5:4
        {1280, 1024}, {1400, 1120}, {1600, 1280}, {1920, 1536}, {2560, 2048},
        // 16:9
        {640, 360}, {854, 480}, {960, 540}, {1024, 576}, {1152, 648}, {1280, 720},
        {1360, 768}, {1366, 768}, {1440, 810}, {1536, 864}, {1600, 900}, {1760, 990},
        {1920, 1080}, {2048, 1152}, {2176, 1224}, {2304, 1296}, {2400, 1350},
        {2560, 1440}, {2732, 1536}, {2880, 1620}, {3072, 1728}, {3200, 1800},
        {3840, 2160}, {4096, 2304}, {5120, 2880}, {6144, 3456}, {7680, 4320},
        // 16:10
        {1280, 800}, {1440, 900}, {1680, 1050}, {1920, 1200}, {2048, 1280},
        {2560, 1600}, {2880, 1800}, {3840, 2400}, {5120, 3200},
        // 3:2
        {1152, 768}, {1440, 960}, {1500, 1000}, {1728, 1152}, {1920, 1280},
        {2160, 1440}, {2256, 1504}, {2496, 1664}, {3000, 2000}, {3840, 2560},
        // 21:9 / 32:9 ultrawide
        {2560, 1080}, {3440, 1440}, {3840, 1600}, {5120, 2160},
        {3840, 1080}, {5120, 1440},
        // odd laptop / TV panels Unity still asks for
        {1024, 600}, {1280, 768}, {1360, 1024}, {1600, 1024}, {1680, 945},
        {1920, 822}, {2560, 1080}, {3840, 1600},
        // portrait
        {720, 1280}, {1080, 1920}, {1200, 1920}, {1440, 2560}, {1600, 2560},
        {960, 1280}, {1024, 1280}
    };

    private final ScreenInfo screenInfo;
    private volatile short[] refreshRates = {60};
    private volatile short currentRate = 60;

    // The mode table the X server advertises (container size first, then the common modes).
    // index 0 is always the real screen; a switch changes only the *reported* size - Unity
    // games verify the switch through RandR and otherwise abort with
    // "Couldn't switch to requested monitor resolution".
    private final short[][] modes;
    private final String[] modeNames;
    private final int modeNamesBytes;
    private volatile int currentMode = 0;
    // configTimestamp handed out by SET_SCREEN_CONFIG / SET_CRTC_CONFIG: wine waits for it to
    // change to consider the modeset applied.
    private volatile int configTimestamp = 1;

    public RandrExtension(ScreenInfo screenInfo) {
        this.screenInfo = screenInfo;
        java.util.ArrayList<short[]> list = new java.util.ArrayList<>();
        list.add(new short[]{(short)screenInfo.width, (short)screenInfo.height});
        for (short[] m : COMMON_MODES) {
            if (m[0] == screenInfo.width && m[1] == screenInfo.height) continue;
            boolean duplicate = false;
            for (short[] have : list) {
                if (have[0] == m[0] && have[1] == m[1]) { duplicate = true; break; }
            }
            if (!duplicate) list.add(m);
        }
        this.modes = list.toArray(new short[0][]);
        this.modeNames = new String[modes.length];
        int bytes = 0;
        for (int i = 0; i < modes.length; i++) {
            modeNames[i] = modes[i][0] + "x" + modes[i][1];
            bytes += (modeNames[i].length() + 3) & ~3;
        }
        this.modeNamesBytes = bytes;
    }

    public void setRefreshRates(short[] rates, short activeRate) {
        if (rates == null || rates.length == 0) return;

        short[] copy = rates.clone();
        short current = copy[0];
        for (short rate : copy) {
            if (rate == activeRate) current = activeRate;
        }
        refreshRates = copy;
        currentRate = current;
    }

    @Override
    public String getName() {
        return "RANDR";
    }

    @Override
    public byte getMajorOpcode() {
        return MAJOR_OPCODE;
    }

    @Override
    public byte getFirstErrorId() {
        return 0;
    }

    @Override
    public byte getFirstEventId() {
        return FIRST_EVENT_ID;
    }

    private static int modeId(int index) {
        return MODE_ID_BASE + index;
    }

    private int modeIndexOf(int id) {
        int index = id - MODE_ID_BASE;
        return index >= 0 && index < modes.length ? index : -1;
    }

    private static void writeHeader(XClient client, XOutputStream out, int payloadBytes, int extra) {
        out.writeByte(RESPONSE_CODE_SUCCESS);
        out.writeByte((byte)extra);
        out.writeShort(client.getSequenceNumber());
        out.writeInt((payloadBytes + 3) / 4);
    }

    private static void queryVersion(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(8);

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 0, 0);
            outputStream.writeInt(1);
            outputStream.writeInt(2);
            outputStream.writePad(16);
        }
    }

    private void getScreenInfo(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        int window = inputStream.readInt();
        short[] rates = refreshRates;
        int mode = Math.max(0, Math.min(modes.length - 1, currentMode));

        // xRRGetScreenInfoReply (32 bytes) is followed by nSizes * xScreenSizes (8 bytes each)
        // and then nrateEnts * CARD16. The length field must describe exactly those bytes.
        int bodyBytes = modes.length * 8 + rates.length * 2;
        int padBytes = (4 - bodyBytes % 4) % 4;

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, bodyBytes + padBytes, SET_OF_ROTATIONS);
            outputStream.writeInt(window);                 // root
            outputStream.writeInt(configTimestamp);        // timestamp
            outputStream.writeInt(configTimestamp);        // configTimestamp
            outputStream.writeShort((short)modes.length);  // nSizes
            outputStream.writeShort((short)mode);          // sizeID
            outputStream.writeShort(RR_ROTATE_0);          // rotation
            outputStream.writeShort(currentRate);          // rate
            outputStream.writeShort((short)rates.length);  // nrateEnts
            outputStream.writeShort((short)0);             // pad

            for (short[] m : modes) {
                outputStream.writeShort(m[0]);
                outputStream.writeShort(m[1]);
                outputStream.writeShort(screenInfo.getWidthInMillimeters());
                outputStream.writeShort(screenInfo.getHeightInMillimeters());
            }

            for (short rate : rates) outputStream.writeShort(rate);
            if (padBytes > 0) outputStream.writePad(padBytes);
        }
    }

    private void setScreenConfig(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        int window = inputStream.readInt();
        inputStream.skip(8);
        short requestedSize;
        short requestedRate;
        int remaining = client.getRemainingRequestLength();
        if (remaining >= 8) {
            requestedSize = inputStream.readShort();
            inputStream.readShort();          // rotation
            requestedRate = inputStream.readShort();
            inputStream.skip(2);
        }
        else {
            // RandR 1.0 form: no rate field.
            requestedSize = inputStream.readShort();
            inputStream.readShort();          // rotation
            requestedRate = currentRate;
        }

        // Accept any mode in the advertised table: only the reported size changes; the game
        // then renders fullscreen at its chosen resolution and the view transformation scales
        // it to the actual screen. Never fail the modeset - an out-of-range id keeps the
        // current mode instead of resetting it, and the requested refresh rate is adopted even
        // when the panel never listed it: Unity re-reads both through GetScreenInfo and reports
        // "Couldn't switch to requested monitor resolution" on any mismatch.
        if (requestedSize >= 0 && requestedSize < modes.length) currentMode = requestedSize;
        configTimestamp = (int)(System.currentTimeMillis() / 1000) | 1;

        if (requestedRate > 0) {
            currentRate = requestedRate;
            boolean listed = false;
            for (short rate : refreshRates) {
                if (rate == requestedRate) { listed = true; break; }
            }
            if (!listed) {
                short[] extended = java.util.Arrays.copyOf(refreshRates, refreshRates.length + 1);
                extended[extended.length - 1] = requestedRate;
                refreshRates = extended;
            }
        }

        try (XStreamLock lock = outputStream.lock()) {
            // Fixed 32-byte xRRSetScreenConfigReply. Xlib reads the whole structure no matter
            // what the length field says, so it must be written in full.
            writeHeader(client, outputStream, 0, 0);
            int ts = configTimestamp;
            outputStream.writeInt(ts);                 // newTimestamp
            outputStream.writeInt(ts);                 // newConfigTimestamp
            outputStream.writeInt(window);             // root
            outputStream.writeShort((short)0);         // subpixel
            outputStream.writeShort((short)0);         // pad4
            outputStream.writeInt(0);                  // pad5
            outputStream.writeInt(0);                  // pad6
        }
    }

    private void getScreenSizeRange(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 0, 0);
            outputStream.writeShort((short)320);
            outputStream.writeShort((short)200);
            outputStream.writeShort((short)16384);
            outputStream.writeShort((short)16384);
            outputStream.writePad(16);
        }
    }

    private void setScreenSize(XClient client, XInputStream inputStream) throws IOException {
        inputStream.skip(16);
    }

    private void getScreenResources(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);

        // 32-byte reply + 1 crtc id + 1 output id + nModes * 32-byte mode info + mode names.
        int payload = 4 + 4 + modes.length * 32 + modeNamesBytes;

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, payload, 0);
            outputStream.writeInt(configTimestamp);        // timestamp
            outputStream.writeInt(configTimestamp);        // configTimestamp
            outputStream.writeShort((short)1);             // nCrtcs
            outputStream.writeShort((short)1);             // nOutputs
            outputStream.writeShort((short)modes.length);  // nModes
            outputStream.writeShort((short)modeNamesBytes);// nbytesNames
            outputStream.writeInt(0);                      // pad1
            outputStream.writeInt(0);                      // pad2

            outputStream.writeInt(CRTC_ID);
            outputStream.writeInt(OUTPUT_ID);

            for (int i = 0; i < modes.length; i++) {
                int w = modes[i][0], h = modes[i][1];
                outputStream.writeInt(modeId(i));          // id
                outputStream.writeShort((short)w);         // width
                outputStream.writeShort((short)h);         // height
                outputStream.writeInt(w * h * Math.max(1, currentRate)); // dotClock
                outputStream.writeShort((short)(w + 8));   // hSyncStart
                outputStream.writeShort((short)(w + 16));  // hSyncEnd
                outputStream.writeShort((short)(w + 24));  // hTotal
                outputStream.writeShort((short)0);         // hSkew
                outputStream.writeShort((short)(h + 2));   // vSyncStart
                outputStream.writeShort((short)(h + 4));   // vSyncEnd
                outputStream.writeShort((short)(h + 6));   // vTotal
                outputStream.writeShort((short)modeNames[i].length()); // nameLength
                outputStream.writeInt(0);                  // modeFlags
            }

            for (String name : modeNames) outputStream.writeString8(name);
        }
    }

    private void getOutputInfo(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(8);

        int nameLength = OUTPUT_NAME.length();
        int nameBytes = (nameLength + 3) & ~3;
        // 36-byte reply + crtc id + modes + (no clones) + name.
        int payload = 4 + modes.length * 4 + nameBytes;

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, payload, 0);
            outputStream.writeInt(configTimestamp);           // timestamp
            outputStream.writeInt(CRTC_ID);                   // crtc
            outputStream.writeInt(screenInfo.getWidthInMillimeters());  // mmWidth
            outputStream.writeInt(screenInfo.getHeightInMillimeters()); // mmHeight
            outputStream.writeByte((byte)CONNECTION_CONNECTED); // connection
            outputStream.writeByte((byte)0);                  // subpixelOrder
            outputStream.writeShort((short)1);                // nCrtcs
            outputStream.writeShort((short)modes.length);     // nModes
            outputStream.writeShort((short)0);                // nPreferred
            outputStream.writeShort((short)0);                // nClones
            outputStream.writeShort((short)nameLength);       // nameLength

            outputStream.writeInt(CRTC_ID);
            for (int i = 0; i < modes.length; i++) outputStream.writeInt(modeId(i));
            outputStream.writeString8(OUTPUT_NAME);
        }
    }

    private void listOutputProperties(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 0, 0);
            outputStream.writeShort((short)0);   // nAtoms
            outputStream.writeShort((short)0);   // pad1
            outputStream.writePad(20);
        }
    }

    private void getOutputProperty(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        // output, property, type, long_offset, long_length, delete, pending. No property is
        // ever advertised, so this is only reached for a typo: answer "does not exist".
        inputStream.skip(client.getRemainingRequestLength());

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 0, 0); // format 0, type None, 0 items
            outputStream.writeInt(0);                // propertyType
            outputStream.writeInt(0);                // bytesAfter
            outputStream.writeInt(0);                // nItems
            outputStream.writePad(12);
        }
    }

    private void getCrtcInfo(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(8);

        int mode = Math.max(0, Math.min(modes.length - 1, currentMode));
        int width = modes[mode][0], height = modes[mode][1];
        // 32-byte reply + one output + one possible output.
        int payload = 4 + 4;

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, payload, 0);
            outputStream.writeInt(configTimestamp);  // timestamp
            outputStream.writeShort((short)0);       // x
            outputStream.writeShort((short)0);       // y
            outputStream.writeShort((short)width);
            outputStream.writeShort((short)height);
            outputStream.writeInt(modeId(mode));     // mode
            outputStream.writeShort(RR_ROTATE_0);    // rotation
            outputStream.writeShort(RR_ROTATE_0);    // rotations
            outputStream.writeShort((short)1);       // nOutput
            outputStream.writeShort((short)1);       // nPossibleOutput

            outputStream.writeInt(OUTPUT_ID);
            outputStream.writeInt(OUTPUT_ID);
        }
    }

    private void setCrtcConfig(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.readInt();      // crtc
        inputStream.skip(8);        // timestamp, configTimestamp
        inputStream.skip(4);        // x, y
        int mode = inputStream.readInt();
        inputStream.readShort();    // rotation
        int remaining = client.getRemainingRequestLength();
        if (remaining > 0) inputStream.skip(remaining);

        int index = modeIndexOf(mode);
        if (index >= 0) {
            currentMode = index;
            configTimestamp = (int)(System.currentTimeMillis() / 1000) | 1;
        }

        try (XStreamLock lock = outputStream.lock()) {
            // Fixed 32-byte xRRSetCrtcConfigReply: status 0 = RRSetConfigSuccess.
            writeHeader(client, outputStream, 0, 0);
            outputStream.writeInt(configTimestamp); // newTimestamp
            outputStream.writePad(20);
        }
    }

    private void getCrtcGammaSize(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 0, 0);
            outputStream.writeShort((short)256);   // size
            outputStream.writeShort((short)0);     // pad1
            outputStream.writePad(20);
        }
    }

    private void getCrtcGamma(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 256 * 3 * 2, 0);
            outputStream.writeShort((short)256);   // size
            outputStream.writeShort((short)0);     // pad1
            outputStream.writePad(20);
            // Identity ramp: R[256], G[256], B[256] as CARD16.
            for (int channel = 0; channel < 3; channel++)
                for (int i = 0; i < 256; i++) outputStream.writeShort((short)(i * 257));
        }
    }

    private void setCrtcGamma(XClient client, XInputStream inputStream) throws IOException {
        inputStream.skip(client.getRemainingRequestLength());
    }

    private void getOutputPrimary(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);

        try (XStreamLock lock = outputStream.lock()) {
            writeHeader(client, outputStream, 0, 0);
            outputStream.writeInt(OUTPUT_ID);
            outputStream.writePad(20);
        }
    }

    private void setOutputPrimary(XClient client, XInputStream inputStream) throws IOException {
        inputStream.skip(8);
    }

    @Override
    public void handleRequest(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        switch (client.getRequestData()) {
            case ClientOpcodes.QUERY_VERSION:
                queryVersion(client, inputStream, outputStream);
                break;
            case ClientOpcodes.GET_SCREEN_INFO:
                getScreenInfo(client, inputStream, outputStream);
                break;
            case ClientOpcodes.SET_SCREEN_CONFIG:
                setScreenConfig(client, inputStream, outputStream);
                break;
            case ClientOpcodes.SELECT_INPUT:
                inputStream.skip(8);
                break;
            case ClientOpcodes.GET_SCREEN_SIZE_RANGE:
                getScreenSizeRange(client, inputStream, outputStream);
                break;
            case ClientOpcodes.SET_SCREEN_SIZE:
                setScreenSize(client, inputStream);
                break;
            case ClientOpcodes.GET_SCREEN_RESOURCES:
            case ClientOpcodes.GET_SCREEN_RESOURCES_CURRENT:
                getScreenResources(client, inputStream, outputStream);
                break;
            case ClientOpcodes.GET_OUTPUT_INFO:
                getOutputInfo(client, inputStream, outputStream);
                break;
            case ClientOpcodes.LIST_OUTPUT_PROPERTIES:
                listOutputProperties(client, inputStream, outputStream);
                break;
            case ClientOpcodes.GET_OUTPUT_PROPERTY:
                getOutputProperty(client, inputStream, outputStream);
                break;
            case ClientOpcodes.GET_CRTC_INFO:
                getCrtcInfo(client, inputStream, outputStream);
                break;
            case ClientOpcodes.SET_CRTC_CONFIG:
                setCrtcConfig(client, inputStream, outputStream);
                break;
            case ClientOpcodes.GET_CRTC_GAMMA_SIZE:
                getCrtcGammaSize(client, inputStream, outputStream);
                break;
            case ClientOpcodes.GET_CRTC_GAMMA:
                getCrtcGamma(client, inputStream, outputStream);
                break;
            case ClientOpcodes.SET_CRTC_GAMMA:
                setCrtcGamma(client, inputStream);
                break;
            case ClientOpcodes.SET_OUTPUT_PRIMARY:
                setOutputPrimary(client, inputStream);
                break;
            case ClientOpcodes.GET_OUTPUT_PRIMARY:
                getOutputPrimary(client, inputStream, outputStream);
                break;
            default:
                throw new BadImplementation();
        }
    }
}
