package com.winlator.cmod.core;

import com.winlator.cmod.container.Container;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Detects whether a wine/Proton layer can drive the embedded Wayland compositor (the per-container
 * "Display backend = Wayland" choice).
 *
 * <p>A layer is Wayland-capable only when the <em>whole</em> set is installed:
 * <ul>
 *   <li>{@code lib/wine/aarch64-unix/winewayland.so} — the Unix half that owns the
 *       {@code wl_display} connection (x86_64 layers: {@code x86_64-unix});</li>
 *   <li>{@code lib/wine/aarch64-windows/winewayland.drv} — the PE half win32u loads as the user
 *       driver. A layer that ships the .so but not the .drv looks Wayland-capable to a shallow
 *       check and then starts a session with <b>no user driver at all</b>: wine never creates a
 *       window, the compositor never sees a client, and the screen stays black with no error in
 *       any log (WINEDEBUG=-all hides the driver-load failure).</li>
 *   <li>{@code lib/libvulkan_freedreno_wayland.so} — the Wayland Turnip the layer bundles. Older
 *       builds that omit it wedge when the API switches.</li>
 * </ul>
 *
 * <p>Verdicts are cached per layer identifier; a missing dir or file counts as not capable.
 */
public final class WineWaylandSupport {
    private WineWaylandSupport() {}

    /** Shared help text: which layer provides Wayland and how to install it. */
    public static final String LAYER_HINT =
            "Wayland 需要带 winewayland 驱动的 Proton 11 层（winewayland.so + winewayland.drv + libvulkan_freedreno_wayland.so 三者齐全）";

    private static final Map<String, String> cache = new HashMap<>();

    /** Capability for the layer described by an already-resolved {@link WineInfo}. */
    public static boolean isWaylandCapable(WineInfo wineInfo) {
        return missingParts(wineInfo).isEmpty();
    }

    /** Drop every cached verdict — call after a layer is installed or removed. */
    public static void invalidate() {
        synchronized (cache) { cache.clear(); }
    }

    /** The container is set to Wayland AND its layer can actually drive it. */
    public static boolean runsOnWayland(Container container, WineInfo wineInfo) {
        if (container == null) return false;
        return Container.DISPLAY_BACKEND_WAYLAND.equalsIgnoreCase(container.getDisplayDriver())
                && isWaylandCapable(wineInfo);
    }

    /**
     * What this layer is missing, as short file names ("winewayland.drv"). Empty when the layer can
     * run the compositor. A list rather than a boolean on purpose: "no PE window driver" and "no
     * Wayland Turnip" need different fixes and used to look identical from the outside.
     */
    public static List<String> missingParts(WineInfo wineInfo) {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) {
            List<String> all = new ArrayList<>();
            all.add("winewayland.so");
            all.add("winewayland.drv");
            all.add("libvulkan_freedreno_wayland.so");
            return all;
        }
        String key = wineInfo.identifier();
        synchronized (cache) {
            String cached = cache.get(key);
            if (cached != null) return split(cached);
        }

        File root = new File(wineInfo.path);
        File winewaylandSo = firstExisting(root,
                "lib/wine/aarch64-unix/winewayland.so",
                "lib/wine/x86_64-unix/winewayland.so");
        // Proton ships its builtin PE drivers with a .so suffix (winewayland.drv.so): the file is
        // a PE image that the loader maps by hand, so both spellings have to count.
        File winewaylandDrv = firstExisting(root,
                "lib/wine/aarch64-windows/winewayland.drv",
                "lib/wine/x86_64-windows/winewayland.drv",
                "lib/wine/aarch64-windows/winewayland.drv.so",
                "lib/wine/x86_64-windows/winewayland.drv.so",
                "lib/wine/i386-windows/winewayland.drv");
        File waylandTurnip = new File(root, "lib/libvulkan_freedreno_wayland.so");

        List<String> missing = new ArrayList<>();
        if (winewaylandSo == null) missing.add("winewayland.so");
        if (winewaylandDrv == null) missing.add("winewayland.drv");
        if (!waylandTurnip.isFile()) missing.add("libvulkan_freedreno_wayland.so");

        synchronized (cache) { cache.put(key, join(missing)); }
        return missing;
    }

    /** Human-readable reason for a fallback toast, e.g. "当前层缺少 winewayland.drv". */
    public static String missingReason(WineInfo wineInfo) {
        List<String> missing = missingParts(wineInfo);
        if (missing.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < missing.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(missing.get(i));
        }
        return sb.toString();
    }

    /**
     * A note about the layer itself, for the case where the files are all there but the driver
     * still refuses to load. The arm64ec layers run their x86_64 guest under FEX, and win32u loads
     * the Wayland driver inside that translator - where it very often fails even though the files
     * are present. The x86_64 layers (box64) are the ones that carry a working Wayland driver.
     */
    public static String layerHint(WineInfo wineInfo) {
        if (wineInfo == null) return "";
        try {
            if (wineInfo.isArm64EC()) {
                return "当前是 arm64ec(FEX) 层，Wayland 驱动在 FEX 下经常无法加载；"
                        + "建议改用 x86_64 + box64 的层，或继续使用 X11。";
            }
        }
        catch (Throwable ignored) {}
        return "";
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String s : parts) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        return sb.toString();
    }

    private static List<String> split(String cached) {
        List<String> out = new ArrayList<>();
        if (cached.isEmpty()) return out;
        for (String s : cached.split("\n")) if (!s.isEmpty()) out.add(s);
        return out;
    }

    private static File firstExisting(File root, String... relatives) {
        for (String rel : relatives) {
            File f = new File(root, rel);
            if (f.isFile()) return f;
        }
        return null;
    }
}
