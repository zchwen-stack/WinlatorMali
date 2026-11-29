package com.winlator.cmod.widget;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.widget.FrameLayout;
import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Keyboard;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.XServer;
import java.io.File;
import androidx.preference.PreferenceManager;

/** Android surface and input adapter. X11 clients, resources, DRI3 and Present live in C++. */
public final class NativeX11View extends XServerRendererView implements SurfaceHolder.Callback,
        Pointer.OnPointerMotionListener, Keyboard.OnKeyboardListener, VulkanRendererControls {
    private long handle;
    private final int backend;
    private boolean fullscreen, cursorVisible, destroyed;
    private int fpsLimit;
    private volatile float zoom = 1f;
    private int filterMode, postFXMode, stretchMode;
    private float sharpness = .5f;
    private boolean frameGenRequested, frameGenEnabled, paused;
    private String frameGenCache;
    private String frameGenEngine = "lsfg";
    private int frameGenMultiplier = 2, frameGenTargetRate = -1, frameGenFlowScale = 70;
    private float frameGenRefresh = 60f;
    // Upper bound for the frame-generation refresh vote (0 = none): set when the game cannot
    // hold refresh/multiplier at the highest mode, so the output fills a lower mode evenly.
    private float frameGenRefreshCap = 0f;
    private int frameGenLowRatePolls = 0;
    public synchronized void setFrameGenRefreshCap(float hz) {
        float next = hz > 1f ? hz : 0f;
        if (next == frameGenRefreshCap) return;
        frameGenRefreshCap = next;
        votedSurface = null; votedRate = 0f;
        updateOptions();
    }
    // The rate the display actually runs this window at (not the panel's highest mode): frame
    // generation is paced to it, so a 120 Hz panel granting 60 Hz must not be targeted as 120.
    private volatile float displayRefresh = 60f;
    private long visualRevision, generatedFrames;
    private long frameGenRequestTime;
    private long statSampleNs, statSourceBase, statGeneratedBase;
    private float statRealFps, statShownFps;
    private Runnable frameGenListener;
    private final Runnable frameGenCheck = new Runnable() {
        @Override public void run() {
            synchronized (NativeX11View.this) {
                if (destroyed || paused || handle == 0) return;
                long[] state = nativeVisualState(handle);
                boolean pending = state == null || state[0] < visualRevision || (state[1] & 1) == 0;
                if (!pending) {
                    boolean enabled = (state[1] & 4) != 0;
                    // While the engine warms up (swapchain rebuild, first frames) it still holds
                    // the request but does not report enabled yet. Clearing the request on that
                    // transient used to turn frame generation off by itself - the repeated
                    // on/off is the flicker. Only a request the engine itself dropped counts.
                    boolean nativeRequest = (state[1] & 8) != 0;
                    generatedFrames = state[2];
                    boolean rejected = frameGenRequested && !enabled && !nativeRequest
                            && android.os.SystemClock.elapsedRealtime() - frameGenRequestTime > 2000L;
                    if (rejected) {
                        frameGenRequested = false;
                        applyVisualOptions();
                        pending = true;
                    }
                    if (frameGenEnabled != enabled || rejected) {
                        frameGenEnabled = enabled;
                        notifyFrameGenerationStateChanged();
                    }
                }
                // No status timer when FG is off. Enabled sessions also detect
                // an engine fallback without a Java callback on every frame.
                if (pending || frameGenRequested || frameGenEnabled) postDelayed(this, 100L);
            }
        }
    };
    private Runnable readyCallback;
    private boolean ready;
    private boolean started;
    private final boolean highRefreshRate;
    private final DisplayManager displayManager;
    private boolean displayListenerRegistered, diagnosticsEnabled;
    private Surface votedSurface;
    private float votedRate, reportedRefresh = -1f, reportedRequest = -1f;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            synchronized (NativeX11View.this) {
                Display display = getDisplay();
                if (destroyed || display == null || display.getDisplayId() != id) return;
                // Display change events also fire for brightness/HDR/cutout churn that changes
                // nothing for us. Each re-application marks the native screen dirty and can vote
                // the refresh rate again - one of the sources of the occasional flash. Only
                // re-apply when the mode itself changed.
                Display.Mode mode = display.getMode();
                String signature = mode.getModeId() + ":" + display.getRefreshRate() + ":"
                        + mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight() + ":" + highRefreshRate + ":" + frameGenRequested;
                if (signature.equals(displaySignature)) return;
                displaySignature = signature;
                updateOptions();
            }
        }
    };
    private String displaySignature;
    private FrameRating classicHud;
    private WinlatorHUD modernHud;
    private int hudMode;
    private long hudWindow, hudFrames, hudTime;
    private String hudRenderer = "", hudGpu = "";
    private final Runnable hudCheck = new Runnable() {
        @Override public void run() {
            synchronized (NativeX11View.this) {
                if (destroyed || handle == 0 || hudMode == 0) return;
                String[] sample = nativeHudSnapshot(handle);
                if (sample != null && sample.length == 4) {
                    long window = Long.parseLong(sample[0]);
                    long frames = Long.parseLong(sample[1]);
                    long now = android.os.SystemClock.elapsedRealtime();
                    boolean changed = window != hudWindow;
                    if (window != 0) {
                        if (changed || !hudRenderer.equals(sample[2]) || !hudGpu.equals(sample[3])) {
                            if (hudMode == 2 && modernHud != null) {
                                modernHud.onRendererDetected(sample[2].isEmpty() ? ((com.winlator.cmod.XServerDisplayActivity)getContext()).getHudGraphicsFallback() : sample[2]);
                                if (!sample[3].isEmpty()) modernHud.setGpuName(sample[3]);
                            }
                            if (hudMode == 1 && classicHud != null) {
                                classicHud.setVisibility(VISIBLE);
                                classicHud.setRenderer(sample[2].isEmpty() ? ((com.winlator.cmod.XServerDisplayActivity)getContext()).getHudGraphicsFallback() : sample[2]);
                                if (!sample[3].isEmpty()) classicHud.setGpuName(sample[3]);
                            }
                        }
                        if (!changed && hudTime != 0 && frames >= hudFrames) {
                            long delta = frames - hudFrames;
                            if (hudMode == 2 && modernHud != null) modernHud.onNativeFrames(delta);
                            if (hudMode == 1 && classicHud != null) classicHud.updateNativeFrames(delta, now - hudTime);
                        }
                    } else if (hudWindow != 0) {
                        if (modernHud != null) modernHud.onRendererGone();
                        if (classicHud != null) { classicHud.setVisibility(GONE); classicHud.reset(); }
                    }
                    hudWindow = window; hudFrames = frames; hudTime = now;
                    hudRenderer = sample[2]; hudGpu = sample[3];
                }
            }
            postDelayed(this, 100L);
        }
    };
    private final Runnable startupCheck = new Runnable() {
        @Override public void run() {
            synchronized (NativeX11View.this) {
                if (destroyed || handle == 0 || ready) return;
                String error = nativeError(handle);
                if (!error.isEmpty()) {
                    android.util.Log.e("LudashiX11", error);
                    android.widget.Toast.makeText(getContext(), "Native X11: " + error,
                            android.widget.Toast.LENGTH_LONG).show();
                    ready = true;
                    if (readyCallback != null) readyCallback.run();
                    return;
                }
                if (started && nativeStartupContent(handle)) {
                    ready = true;
                    if (readyCallback != null) readyCallback.run();
                    return;
                }
            }
            postDelayed(this, 100L);
        }
    };
    static { System.loadLibrary("ludashix11"); }
    public NativeX11View(Context context, XServer inputProxy) {
        this(context, inputProxy, false);
    }
    public NativeX11View(Context context, XServer inputProxy, boolean validationEnabled) {
        this(context, inputProxy, validationEnabled, "", "", "", 2, false, 0, 6);
    }
    public NativeX11View(Context context, XServer inputProxy, boolean validationEnabled,
                         String driverPath, String libraryName, String nativeLibDir, int presentMode, boolean swapRB, int backend, int displayXFlags) {
        super(context, inputProxy);
        this.backend = backend == 1 || backend == 2 ? backend : 0;
        highRefreshRate = PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("high_refresh_rate_mode", false);
        displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        handle = nativeCreate(inputProxy.screenInfo.width, inputProxy.screenInfo.height, validationEnabled,
                driverPath, libraryName, nativeLibDir, presentMode, swapRB, this.backend, displayXFlags);
        setRawInputEnabled(!inputProxy.isRelativeMouseMovement());
        nativeWindowListener(handle, this);
        inputProxy.setXServerView(this);
        inputProxy.cursorLocker.setEnabled(false);
        inputProxy.pointer.addOnPointerMotionListener(this);
        inputProxy.keyboard.addOnKeyboardListener(this);
        setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        getHolder().addCallback(this);
        updateOptions();
    }
    private Object displayTimeline;
    @androidx.annotation.Keep
    private void onNativeWindowMapped(int pid, String className, boolean wow64) {
        post(() -> {
            if (!destroyed && getContext() instanceof com.winlator.cmod.XServerDisplayActivity)
                ((com.winlator.cmod.XServerDisplayActivity)getContext()).assignNativeTaskAffinity(pid, className, wow64);
        });
    }
    private static native void nativeWindowListener(long handle, NativeX11View view);
    private void startDisplayTimeline() {
        if (backend == 2 && !paused && !destroyed && displayTimeline == null && Build.VERSION.SDK_INT >= 33)
            displayTimeline = new DisplayTimeline33(this);
    }
    private void stopDisplayTimeline() {
        if (displayTimeline != null && Build.VERSION.SDK_INT >= 33) {
            ((DisplayTimeline33) displayTimeline).stop();
            displayTimeline = null;
        }
        if (handle != 0) nativeFrameTimeline(handle, -1);
    }
    @androidx.annotation.RequiresApi(33)
    private static final class DisplayTimeline33 implements android.view.Choreographer.VsyncCallback {
        final NativeX11View view;
        final android.view.Choreographer choreographer = android.view.Choreographer.getInstance();
        boolean running = true;
        DisplayTimeline33(NativeX11View view) { this.view = view; choreographer.postVsyncCallback(this); }
        public void onVsync(android.view.Choreographer.FrameData frame) {
            synchronized (view) {
                if (!running || view.destroyed || view.paused || view.handle == 0) return;
                nativeFrameTimeline(view.handle, frame.getPreferredFrameTimeline().getVsyncId());
                choreographer.postVsyncCallback(this);
            }
        }
        void stop() { running = false; choreographer.removeVsyncCallback(this); }
    }

    public boolean isVulkanBackend() { return backend == 0; }
    public boolean isEGLBackend() { return backend == 1; }
    public String getBackendName() { return backend == 2 ? "DisplayX" : backend == 1 ? "EGL" : "Vulkan"; }
    public synchronized void setReadyCallback(Runnable callback) { readyCallback = callback; if (ready) callback.run(); }
    /** Re-applies display options: used after arming frame generation so the refresh-rate vote follows. */
    public synchronized void refreshDisplayOptions() { updateOptions(); }
    public synchronized void setDiagnosticsEnabled(boolean enabled) {
        setDiagnosticsEnabled(enabled, true);
    }
    public synchronized void setDiagnosticsEnabled(boolean enabled, boolean commandCacheEnabled) {
        diagnosticsEnabled = enabled;
        if (enabled) reportedRefresh = reportedRequest = -1f;
        if (handle != 0) nativeDiagnostics(handle, enabled, commandCacheEnabled);
    }
    private synchronized void startDisplayListener() {
        if (!destroyed && !displayListenerRegistered && displayManager != null && isAttachedToWindow()) {
            displayManager.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
            displayListenerRegistered = true;
        }
    }
    private synchronized void stopDisplayListener() {
        if (displayListenerRegistered && displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
            displayListenerRegistered = false;
        }
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startDisplayListener();
        updateOptions();
    }
    @Override protected void onDetachedFromWindow() {
        stopDisplayListener();
        super.onDetachedFromWindow();
    }
    public synchronized void start(String socket, String shm) {
        if (handle == 0 || destroyed) throw new IllegalStateException("Native X11 session was closed");
        File parent = new File(socket).getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs())
            throw new IllegalStateException("Cannot create native X11 socket directory");
        nativeStart(handle, socket, shm);
        started = true;
        post(startupCheck);
    }
    private synchronized void updateOptions() {
        if (handle == 0) return;
        Display display = getDisplay();
        float refresh = display != null ? display.getRefreshRate() : 60f;
        if (refresh > 1f) displayRefresh = refresh;
        float requested = 0f;
        java.util.TreeSet<Integer> rates = new java.util.TreeSet<>(java.util.Collections.reverseOrder());
        if (display != null) {
            Display.Mode current = display.getMode();
            for (Display.Mode mode : display.getSupportedModes()) {
                rates.add(Math.round(mode.getRefreshRate()));
                // Frame generation needs refresh headroom: a 2x chain on a 60 Hz surface cannot
                // show anything extra. Vote the highest mode for the current resolution when WFG
                // is armed, even if the user did not enable the global high-refresh option.
                if ((highRefreshRate || frameGenRequested) &&
                        mode.getPhysicalWidth() == current.getPhysicalWidth() &&
                        mode.getPhysicalHeight() == current.getPhysicalHeight()) {
                    // With a cap, take the highest mode that fits it (output rate = game rate x
                    // multiplier fits that mode evenly instead of leaving vblanks empty).
                    if (frameGenRequested && frameGenRefreshCap > 1f && mode.getRefreshRate() > frameGenRefreshCap + 1f)
                        continue;
                    requested = Math.max(requested, mode.getRefreshRate());
                }
            }
        }
        // Honor the existing High refresh rate mode setting. With it disabled,
        // leave the Surface vote to Android; virtual RandR rates stay independent.
        Surface surface = getHolder().getSurface();
        if (requested > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                surface != null && surface.isValid() && (surface != votedSurface || requested != votedRate)) {
            try {
                surface.setFrameRate(requested, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
                votedSurface = surface; votedRate = requested;
            } catch (IllegalArgumentException | IllegalStateException error) {
                android.util.Log.w("LudashiX11", "Surface refresh-rate vote failed", error);
            }
        }
        if (diagnosticsEnabled && (refresh != reportedRefresh || requested != reportedRequest)) {
            android.util.Log.i("LudashiX11", "X11Refresh active=" + refresh + " requested=" + requested
                    + " high_refresh=" + highRefreshRate);
            reportedRefresh = refresh; reportedRequest = requested;
        }
        if (rates.isEmpty()) rates.add(Math.round(refresh));
        int[] supported = new int[rates.size()];
        int index = 0;
        for (int hz : rates) supported[index++] = hz;
        nativeRefreshRates(handle, supported);
        nativeOptions(handle, fullscreen, cursorVisible, fpsLimit, refresh);
        if (frameGenRefresh != refresh) {
            frameGenRefresh = refresh;
            if (frameGenRequested) applyVisualOptions();
        }
    }
    @Override public synchronized void surfaceCreated(SurfaceHolder holder) { updateOptions(); startDisplayTimeline(); }
    @Override public synchronized void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        viewTransformation.update(w, h, xServer.screenInfo.width, xServer.screenInfo.height);
        if (handle != 0) nativeSurface(handle, holder.getSurface());
        updateOptions();
    }
    @Override public synchronized void surfaceDestroyed(SurfaceHolder holder) {
        stopDisplayTimeline();
        votedSurface = null; votedRate = 0f;
        if (handle != 0) nativeSurface(handle, null);
    }
    @Override public synchronized void onPause() {
        paused = true;
        stopDisplayTimeline();
        stopDisplayListener();
        removeCallbacks(hudCheck);
        removeCallbacks(frameGenCheck);
        if (handle != 0) nativeHudEnabled(handle, false);
    }
    @Override public synchronized void onResume() {
        paused = false;
        startDisplayTimeline();
        startDisplayListener(); updateOptions(); setHudMode(hudMode);
        if (frameGenRequested || frameGenEnabled) { removeCallbacks(frameGenCheck); post(frameGenCheck); }
    }
    @Override public void onDestroy() { close(); }
    public synchronized void close() {
        if (destroyed) return;
        destroyed = true;
        stopDisplayTimeline();
        stopDisplayListener();
        removeCallbacks(startupCheck);
        removeCallbacks(hudCheck);
        removeCallbacks(frameGenCheck);
        frameGenListener = null;
        frameGenEnabled = false;
        xServer.pointer.removeOnPointerMotionListener(this);
        xServer.keyboard.removeOnKeyboardListener(this);
        long old = handle; handle = 0;
        if (old != 0) nativeDestroy(old);
    }
    @Override public void forceCleanup() { close(); }
    @Override public synchronized void onPointerMove(short x, short y) {
        if (handle != 0) nativeInput(handle, 0, x, y);
    }
    public synchronized void moveRelative(int dx, int dy) {
        if (handle != 0) nativeInput(handle, 3, dx, dy);
    }
    public synchronized void warpPointer(int x, int y) {
        if (handle != 0) nativeInput(handle, 4, x, y);
    }
    public synchronized void setRawInputEnabled(boolean enabled) {
        if (handle != 0) nativeInput(handle, 5, enabled ? 1 : 0, 0);
    }
    public synchronized long getFocusedWindowHandle() { return handle != 0 ? nativeFocusHandle(handle) : 0; }
    public synchronized boolean hasWindowHandle(long hwnd) { return handle != 0 && nativeHasWindow(handle, hwnd); }
    @Override public synchronized void onPointerButtonPress(Pointer.Button button) { if (handle != 0) nativeInput(handle, 1, button.code(), 1); }
    @Override public synchronized void onPointerButtonRelease(Pointer.Button button) { if (handle != 0) nativeInput(handle, 1, button.code(), 0); }
    @Override public synchronized void onKeyPress(byte code, int keysym) { if (handle != 0) nativeInput(handle, 2, code & 255, 1); }
    @Override public synchronized void onKeyRelease(byte code) { if (handle != 0) nativeInput(handle, 2, code & 255, 0); }
    @Override public void toggleFullscreen() { fullscreen = !fullscreen; updateOptions(); }
    @Override public boolean isFullscreen() { return fullscreen; }
    @Override public void setCursorVisible(boolean value) { cursorVisible = value; updateOptions(); }

    // ---- Animated (GIF) cursor bridge -------------------------------------------------
    /** Replaces the composited cursor with one GIF frame (ARGB, native cursor size). */
    public void setGifCursorFrame(int[] argb, int width, int height) {
        if (handle != 0) nativeSetCursorFrame(handle, argb, width, height);
    }

    /** Returns to the real X cursor (session end). */
    public void clearGifCursorFrame() {
        if (handle != 0) nativeClearCursorFrame(handle);
    }

    /** Current native cursor as [width, height, hotX, hotY, pixels...], or null. */
    public int[] getCursorSnapshot() {
        return handle != 0 ? nativeGetCursorSnapshot(handle) : null;
    }

    private static native void nativeSetCursorFrame(long handle, int[] pixels, int width, int height);
    private static native void nativeClearCursorFrame(long handle);
    private static native int[] nativeGetCursorSnapshot(long handle);
    @Override public void setFpsLimit(int value) { fpsLimit = Math.max(0, value); updateOptions(); }
    @Override public int getFpsLimit() { return fpsLimit; }
    @Override public synchronized void setMagnifierZoom(float value) {
        zoom = Float.isFinite(value) ? Math.max(1f, Math.min(3f, value)) : 1f;
        if (handle != 0) nativeMagnifierZoom(handle, zoom);
    }
    @Override public float getMagnifierZoom() { return zoom; }
    @Override public void setScreenOffsetYRelativeToCursor(boolean value) {}
    @Override public synchronized void setUnviewableWMClasses(String... values) {
        if (handle != 0) nativeUnviewableWMClasses(handle, values);
    }
    @Override public void addDirectContent(int w, Drawable d, GPUImage i) {}
    @Override public void nativeRemoveDirectContent(int w, int p) {}
    @Override public void nativeSetCompositeRedirected(int w, boolean r) {}
    @Override public void nativeCompositeRedirect(int s, int d, short x, short y) {}
    @Override public void onUpdateWindowContentDirect(Window w, Drawable d) {}
    @Override public void onUpdateWindowContentDirect(Window w, Drawable d, short x, short y) {}
    @Override public void requestRender() {}
    @Override public void queueEvent(Runnable action) { post(action); }
    @Override public void onSurfaceChanged(int w, int h) { viewTransformation.update(w, h, xServer.screenInfo.width, xServer.screenInfo.height); }
    @Override public void setFpsWindowId(int id) {}
    @Override public void setPipMode(boolean pip) {}
    @Override public void setFrameRating(Object rating) {
        if (rating instanceof FrameRating) {
            classicHud = (FrameRating) rating;
            classicHud.setFrameGenerationSource(this);
            classicHud.enableByUser();
            setHudMode(1);
        } else if (rating instanceof WinlatorHUD) {
            modernHud = (WinlatorHUD) rating;
            modernHud.setFrameGenerationSource(this);
            setHudMode(2);
        }
    }
    public synchronized void setHudMode(int mode) {
        removeCallbacks(hudCheck);
        hudMode = mode; hudWindow = 0; hudFrames = 0; hudTime = 0;
        hudRenderer = ""; hudGpu = "";
        if (classicHud != null) classicHud.reset();
        if (handle == 0 || destroyed) return;
        nativeHudEnabled(handle, mode != 0);
        if (mode != 0) post(hudCheck);
    }
    private void applyVisualOptions() {
        if (handle == 0 || destroyed) return;
        visualRevision = nativeVisualOptions(handle, filterMode, postFXMode, stretchMode, sharpness,
                frameGenRequested, frameGenCache, frameGenMultiplier, frameGenTargetRate,
                frameGenFlowScale, frameGenRefresh, "wfg".equals(frameGenEngine) ? 1 : 0);
        if (frameGenRequested || frameGenEnabled) {
            removeCallbacks(frameGenCheck);
            post(frameGenCheck);
        }
    }
    @Override public synchronized void setFilterMode(int mode) {
        filterMode = backend == 2 ? 0 : backend == 1 ? (mode == 1 ? 1 : 0) : Math.max(0, Math.min(5, mode)); applyVisualOptions();
    }
    @Override public synchronized void setPostFXMode(int mode) {
        postFXMode = isVulkanBackend() ? Math.max(0, Math.min(20, mode)) : 0; applyVisualOptions();
    }
    @Override public synchronized void setStretchMode(int mode) {
        stretchMode = mode == 1 ? 1 : 0; applyVisualOptions();
    }
    @Override public synchronized void setSharpness(float value) {
        sharpness = Float.isNaN(value) ? .5f : Math.max(0f, Math.min(1f, value)); applyVisualOptions();
    }
    @Override public synchronized void setFrameGenerationEngine(String engine) {
        if (!frameGenRequested && !frameGenEnabled)
            frameGenEngine = "wfg".equals(engine) ? "wfg" : "lsfg";
    }
    @Override public synchronized String getFrameGenerationEngine() { return frameGenEngine; }
    @Override public synchronized void setFrameGenerationConfig(boolean enabled, String cachePath,
            int multiplier, int targetRate, int flowScalePercent, float refreshRate) {
        frameGenCache = cachePath;
        // WFG is the Ludashi engine shared by every X++ renderer choice; LSFG still needs the
        // Vulkan backend and its imported Lossless.cpp cache.
        frameGenRequested = enabled && ("wfg".equals(frameGenEngine) ||
            (isVulkanBackend() && cachePath != null && !cachePath.isEmpty()));
        statSampleNs = 0;   // rates restart from the next sample
        if (frameGenRequested) frameGenRequestTime = android.os.SystemClock.elapsedRealtime();
        frameGenRefresh = refreshRate >= 1f ? refreshRate : 60f;
        setFrameGenerationSettings(multiplier, targetRate, flowScalePercent);
    }
    private File resolveFrameGenCache() {
        File dir = new File(getContext().getFilesDir(), "lsfg");
        File fp16 = new File(dir, "shaders-fp16.cache");
        if (fp16.isFile()) return fp16;
        File fp32 = new File(dir, "shaders-fp32.cache");
        return fp32.isFile() ? fp32 : null;
    }
    @Override public synchronized boolean setFrameGenerationEnabled(boolean enabled) {
        if (destroyed || handle == 0) return false;
        if (enabled && !"wfg".equals(frameGenEngine) && (frameGenCache == null || !new File(frameGenCache).isFile())) {
            File cache = resolveFrameGenCache();
            if (cache == null) return false;
            frameGenCache = cache.getAbsolutePath();
        }
        frameGenRequested = enabled;
        statSampleNs = 0;   // rates restart from the next sample
        if (enabled) frameGenRequestTime = android.os.SystemClock.elapsedRealtime();
        applyVisualOptions();
        return true;
    }
    @Override public synchronized void setFrameGenerationSettings(int multiplier, int targetRate, int flowScalePercent) {
        frameGenMultiplier = Math.max(2, Math.min(4, multiplier));
        frameGenTargetRate = Math.max(-1, Math.min(1000, targetRate));
        frameGenFlowScale = Math.max(25, Math.min(100, flowScalePercent));
        applyVisualOptions();
    }
    @Override public synchronized int getFrameGenerationMultiplier() { return frameGenMultiplier; }
    public synchronized float getDisplayRefreshRate() { return displayRefresh > 1f ? displayRefresh : 60f; }
    @Override public synchronized int getFrameGenerationTargetRate() { return frameGenTargetRate; }
    @Override public synchronized int getFrameGenerationFlowScale() { return frameGenFlowScale; }
    @Override public synchronized boolean isFrameGenerationEnabled() { return frameGenEnabled; }
    @Override public synchronized boolean isFrameGenerationRequested() { return frameGenRequested; }
    @Override public synchronized long getGeneratedFrameCount() { return generatedFrames; }

    /**
     * Frame-generation telemetry for the HUD: {actual multiplier, game fps, shown fps, ms per
     * generated frame, ms from the game's frame to its generated in-between on screen}. Rates
     * come from the native display server's own counters, so they stay real even though the Java
     * X server is not presenting. Returns null while frame generation is off or not producing.
     */
    public synchronized float[] getFrameGenStats() {
        if (handle == 0 || destroyed) return null;
        if (!frameGenRequested && !frameGenEnabled) return null;
        long[] state = nativeVisualState(handle);
        if (state == null || state.length < 5) return null;
        if ((state[1] & 4) == 0) return null;   // enabled but not producing frames yet
        long now = android.os.SystemClock.elapsedRealtimeNanos();
        long source = state[3], generated = state[2];
        if (statSampleNs == 0 || source < statSourceBase || generated < statGeneratedBase) {
            statSampleNs = now; statSourceBase = source; statGeneratedBase = generated;
            return null;
        }
        float seconds = (now - statSampleNs) / 1_000_000_000f;
        if (seconds < 0.2f) return null;
        statRealFps = (source - statSourceBase) / seconds;
        // Every generated in-between is an extra present: shown = game frames + generated ones.
        statShownFps = statRealFps + (generated - statGeneratedBase) / seconds;
        statSampleNs = now; statSourceBase = source; statGeneratedBase = generated;
        float multiplier = statRealFps > 1f
                ? Math.max(1f, Math.min(4f, statShownFps / statRealFps))
                : frameGenMultiplier;
        // Native reports the latency in microseconds; 0 means not measured yet and stays hidden.
        float latencyMs = state.length >= 6 ? state[5] / 1000f : 0f;
        // Generation cost is not exposed by the Ludashi engine: 0 renders as "—", not a fake 0.0.
        return new float[]{multiplier, statRealFps, statShownFps, 0f, latencyMs};
    }
    @Override public synchronized void setOnFrameGenerationStateChangedListener(Runnable listener) {
        frameGenListener = listener;
        notifyFrameGenerationStateChanged();
    }
    private void notifyFrameGenerationStateChanged() {
        if (frameGenListener != null) post(frameGenListener);
    }
    private static native long nativeVisualOptions(long handle, int filter, int postFX, int stretch,
            float sharpness, boolean frameGen, String cachePath, int multiplier, int targetRate,
            int flowScale, float refreshRate, int engine);
    private static native long[] nativeVisualState(long handle);
    private static native boolean nativeStartupContent(long handle);
    private static native void nativeHudEnabled(long handle, boolean enabled);
    private static native String[] nativeHudSnapshot(long handle);
    private static native long nativeCreate(int width, int height, boolean validationEnabled,
            String driverPath, String libraryName, String nativeLibDir, int presentMode, boolean swapRB, int backend, int displayXFlags);
    private static native void nativeStart(long handle, String socket, String shm);
    private static native void nativeDestroy(long handle);
    private static native void nativeSurface(long handle, Surface surface);
    private static native void nativeInput(long handle, int kind, int a, int b);
    private static native void nativeFrameTimeline(long handle, long id);
    private static native void nativeOptions(long handle, boolean fullscreen, boolean cursor, int fps, float refresh);
    private static native void nativeMagnifierZoom(long handle, float zoom);
    private static native void nativeRefreshRates(long handle, int[] rates);
    private static native void nativeDiagnostics(long handle, boolean enabled, boolean commandCacheEnabled);
    private static native void nativeUnviewableWMClasses(long handle, String[] values);
    private static native String nativeError(long handle);
    private static native boolean nativeHasContent(long handle);
    private static native long nativeFocusHandle(long handle);
    private static native boolean nativeHasWindow(long handle, long hwnd);
}
