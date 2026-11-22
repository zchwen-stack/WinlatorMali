package com.winlator.cmod.xserver;

import android.util.SparseArray;

import com.winlator.cmod.core.CursorLocker;
import com.winlator.cmod.widget.WinlatorHUD;
import com.winlator.cmod.widget.XServerView;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xserver.extensions.BigReqExtension;
import com.winlator.cmod.xserver.extensions.DRI3Extension;
import com.winlator.cmod.xserver.extensions.Extension;
import com.winlator.cmod.xserver.extensions.GLXExtension;
import com.winlator.cmod.xserver.extensions.MITSHMExtension;
import com.winlator.cmod.xserver.extensions.PresentExtension;
import com.winlator.cmod.xserver.extensions.RandrExtension;
import com.winlator.cmod.xserver.extensions.SyncExtension;

import java.nio.charset.Charset;
import java.util.EnumMap;
import java.util.concurrent.locks.ReentrantLock;

public class XServer {
    public enum Lockable {WINDOW_MANAGER, PIXMAP_MANAGER, DRAWABLE_MANAGER, GRAPHIC_CONTEXT_MANAGER, INPUT_DEVICE, CURSOR_MANAGER, SHMSEGMENT_MANAGER}
    public static final short VERSION = 11;
    public static final String VENDOR_NAME = "Elbrus Technologies, LLC";
    public static final Charset LATIN1_CHARSET = Charset.forName("latin1");
    public final SparseArray<Extension> extensions = new SparseArray<>();
    public final ScreenInfo screenInfo;
    public final PixmapManager pixmapManager;
    public final ResourceIDs resourceIDs = new ResourceIDs(128);
    public final GraphicsContextManager graphicsContextManager = new GraphicsContextManager();
    public final SelectionManager selectionManager;
    public final DrawableManager drawableManager;
    public final WindowManager windowManager;
    public final CursorManager cursorManager;
    public final Keyboard keyboard = Keyboard.createKeyboard(this);
    public final Pointer pointer = new Pointer(this);
    public final InputDeviceManager inputDeviceManager;
    public final GrabManager grabManager;
    public final CursorLocker cursorLocker;
    private String displayDriver = "opengl";
    private int surfaceFormat = 5; // HAL_PIXEL_FORMAT_BGRA_8888
    private com.winlator.cmod.widget.DisplayXView displayXView;
    private SHMSegmentManager shmSegmentManager;
    private XServerView renderer;
    private volatile WinlatorHUD winlatorHUD;
    private volatile int fpsLimit = 0;
    private WinHandler winHandler;
    private final EnumMap<Lockable, ReentrantLock> locks = new EnumMap<>(Lockable.class);
    private boolean relativeMouseMovement = false;
    private boolean simulateTouchScreen = false;
    private volatile boolean renderingEnabled = true;
    private boolean isGrabbed = false;
    private XClient grabbingClient = null;

    public XServer(ScreenInfo screenInfo) {
        this(screenInfo, "opengl", null);
    }

    public XServer(ScreenInfo screenInfo, String displayDriver, com.winlator.cmod.core.KeyValueSet displayxConfig) {
        this.screenInfo = screenInfo;
        this.displayDriver = displayDriver != null ? displayDriver : "opengl";
        if (isDisplayX() && displayxConfig != null) {
            String sf = displayxConfig.get("surfaceFormat");
            if ("bgra8".equalsIgnoreCase(sf)) {
                this.surfaceFormat = 5; // HAL_PIXEL_FORMAT_BGRA_8888
            } else {
                this.surfaceFormat = 1; // HardwareBuffer.RGBA_8888
            }
        }
        cursorLocker = new CursorLocker(this);
        for (Lockable lockable : Lockable.values()) locks.put(lockable, new ReentrantLock());

        pixmapManager = new PixmapManager();
        drawableManager = new DrawableManager(this);
        cursorManager = new CursorManager(drawableManager);
        windowManager = new WindowManager(screenInfo, drawableManager);
        selectionManager = new SelectionManager(windowManager);
        inputDeviceManager = new InputDeviceManager(this);
        grabManager = new GrabManager(this);

        DesktopHelper.attachTo(this);
        setupExtensions();
    }

    public String getDisplayDriver() {
        return this.displayDriver;
    }

    public void setDisplayDriver(String displayDriver) {
        this.displayDriver = displayDriver;
    }

    public boolean isDisplayX() {
        return this.displayDriver != null && this.displayDriver.equalsIgnoreCase("displayx");
    }

    /** Rendering switch used by the Vulkan host renderer while a scanout frame is in flight. */
    public void setRenderingEnabled(boolean enabled) {
        renderingEnabled = enabled;
    }

    public boolean isRenderingEnabled() {
        return renderingEnabled;
    }

    public boolean isVulkanCompositor() {
        return this.displayDriver != null && this.displayDriver.equalsIgnoreCase("vulkan");
    }

    public int getSurfaceFormat() {
        return this.surfaceFormat;
    }

    public com.winlator.cmod.widget.DisplayXView getDisplayXView() {
        return displayXView;
    }

    public void setDisplayXView(com.winlator.cmod.widget.DisplayXView displayXView) {
        this.displayXView = displayXView;
    }

    public boolean isRelativeMouseMovement() {
        return relativeMouseMovement;
    }

    public void setRelativeMouseMovement(boolean relativeMouseMovement) {
        cursorLocker.setEnabled(!relativeMouseMovement);
        this.relativeMouseMovement = relativeMouseMovement;
    }

    public boolean isSimulateTouchScreen() { return simulateTouchScreen; }

    public void setSimulateTouchScreen(boolean simulateTouchScreen) {
        this.simulateTouchScreen = simulateTouchScreen;
    }

    public XServerView getRenderer() {
        return renderer;
    }

    public void setRenderer(XServerView renderer) {
        this.renderer = renderer;
    }

    /** X++ surface. The native display server owns composition, so there is no XServerView. */
    private android.view.SurfaceView xServerView;

    public android.view.SurfaceView getXServerView() {
        return xServerView;
    }

    public void setXServerView(android.view.SurfaceView view) {
        this.xServerView = view;
    }

    public WinlatorHUD getWinlatorHUD() {
        return winlatorHUD;
    }

    public void setWinlatorHUD(WinlatorHUD winlatorHUD) {
        this.winlatorHUD = winlatorHUD;
    }

    public int getFpsLimit() {
        return fpsLimit;
    }

    public void setFpsLimit(int fpsLimit) {
        this.fpsLimit = fpsLimit;
        com.winlator.cmod.xserver.extensions.PresentExtension presentExt = getExtension(com.winlator.cmod.xserver.extensions.PresentExtension.MAJOR_OPCODE);
        if (presentExt != null) {
            presentExt.onFpsLimitChanged(fpsLimit);
        }
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public void setWinHandler(WinHandler winHandler) {
        this.winHandler = winHandler;
    }

    public SHMSegmentManager getSHMSegmentManager() {
        return shmSegmentManager;
    }

    public void setSHMSegmentManager(SHMSegmentManager shmSegmentManager) {
        this.shmSegmentManager = shmSegmentManager;
    }

    private class SingleXLock implements XLock {
        private final ReentrantLock lock;

        private SingleXLock(Lockable lockable) {
            this.lock = locks.get(lockable);
            lock.lock();
        }

        @Override
        public void close() {
            lock.unlock();
        }
    }

    private class MultiXLock implements XLock {
        private final Lockable[] lockables;

        private MultiXLock(Lockable[] lockables) {
            this.lockables = lockables;
            for (Lockable lockable : lockables) locks.get(lockable).lock();
        }

        @Override
        public void close() {
            for (int i = lockables.length - 1; i >= 0; i--) {
                locks.get(lockables[i]).unlock();
            }
        }
    }

    public XLock lock(Lockable lockable) {
        return new SingleXLock(lockable);
    }

    public XLock lock(Lockable... lockables) {
        return new MultiXLock(lockables);
    }

    public XLock lockAll() {
        return new MultiXLock(Lockable.values());
    }

    public Extension getExtensionByName(String name) {
        for (int i = 0; i < extensions.size(); i++) {
            Extension extension = extensions.valueAt(i);
            if (extension.getName().equals(name)) return extension;
        }
        return null;
    }

    public void injectPointerMove(int x, int y) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            pointer.setPosition(x, y);
        }
    }

    public void injectPointerMoveDelta(int dx, int dy) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            pointer.setPosition(pointer.getX() + dx, pointer.getY() + dy);
        }
    }

    public void injectPointerWarp(int x, int y) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            pointer.setPosition(x, y);
        }
    }

    private boolean mouseDisabled = false;

    public boolean isMouseDisabled() {
        return mouseDisabled;
    }

    public void setMouseDisabled(boolean disabled) {
        mouseDisabled = disabled;
    }

    public void injectPointerButtonPress(Pointer.Button buttonCode) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            pointer.setButton(buttonCode, true);
        }
    }

    public void injectPointerButtonRelease(Pointer.Button buttonCode) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            pointer.setButton(buttonCode, false);
        }
    }

    public void injectKeyPress(XKeycode xKeycode) {
        injectKeyPress(xKeycode, 0);
    }

    public void injectKeyPress(XKeycode xKeycode, int keysym) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            keyboard.setKeyPress(xKeycode.id, keysym);
        }
    }

    public void injectKeyRelease(XKeycode xKeycode) {
        try (XLock lock = lock(Lockable.WINDOW_MANAGER, Lockable.INPUT_DEVICE)) {
            keyboard.setKeyRelease(xKeycode.id);
        }
    }

    private void setupExtensions() {
        extensions.put(BigReqExtension.MAJOR_OPCODE, new BigReqExtension());
        extensions.put(MITSHMExtension.MAJOR_OPCODE, new MITSHMExtension());
        extensions.put(DRI3Extension.MAJOR_OPCODE, new DRI3Extension());
        extensions.put(PresentExtension.MAJOR_OPCODE, new PresentExtension());
        extensions.put(SyncExtension.MAJOR_OPCODE, new SyncExtension());
        extensions.put(GLXExtension.MAJOR_OPCODE, new GLXExtension(this));
        extensions.put(RandrExtension.MAJOR_OPCODE, new RandrExtension(screenInfo));
    }

    public <T extends Extension> T getExtension(int opcode) {
        return (T)extensions.get(opcode);
    }

    /**
     * Advertisement of the GLX extension. The app's GLX is the Gladio custom protocol:
     * Gladio's libGL speaks it, Mesa's libGL does not. In Zink mode Wine's X11 driver
     * still attaches a Mesa GLX context to the desktop window, the two protocols then
     * fail (BadWindow, window destroyed) and the session stays black. Hiding GLX in
     * Zink mode makes winex11 use its XRender path instead; DXVK/VKD3D games never
     * touch GLX. Enable it only when the Gladio GL stack is deployed.
     */
    public void setGlxExtensionEnabled(boolean enabled) {
        if (enabled) {
            if (extensions.get(GLXExtension.MAJOR_OPCODE) == null)
                extensions.put(GLXExtension.MAJOR_OPCODE, new GLXExtension(this));
        } else {
            extensions.remove(GLXExtension.MAJOR_OPCODE);
        }
    }

    public synchronized void setGrabbed(boolean grabbed, XClient client) {
        this.isGrabbed = grabbed;
        this.grabbingClient = client;
    }

    public synchronized boolean isGrabbedBy(XClient client) {
        return isGrabbed && grabbingClient == client;
    }
}
