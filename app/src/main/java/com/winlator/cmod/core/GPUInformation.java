package com.winlator.cmod.core;

import android.content.Context;

public abstract class GPUInformation {

    public static boolean isAdrenoGPU(Context context) {
        return getRenderer(null, context).toLowerCase().contains("adreno");
    }

    public static boolean isDriverSupported(String driverName, Context context) {
        // PanVK Kbase is a bundled Mesa driver for Mali GPUs - offered regardless of
        // the Adreno check and without a live renderer probe (the bionic library is
        // not directly loadable inside the host app process on older Androids).
        // The list entries are display labels ("PanVK_G57"), so compare the parsed
        // identifier instead of the raw label: an exact lowercase match silently
        // dropped every entry that had capitals in its name.
        String driverId = driverName != null
                ? com.winlator.cmod.core.StringUtils.parseIdentifier(driverName) : "";
        if (driverId.equals("panvk") || driverId.equals("panvk+wrapper")
                || driverId.equals("panvk-26.3.1") || driverId.equals("panvk26.3.1")
                || driverId.equals("panvk-jimvulkan") || driverId.equals("panvk27")
                || driverId.equals("panvk_g57") || driverId.equals("panvkg57"))
            return true;
        if (driverName == null) return false;
        if (!isAdrenoGPU(context) && !driverName.equals("System"))
            return false;

        String renderer = getRenderer(driverName, context);

        return !renderer.toLowerCase().contains("unknown");
    }
    public native static String getVulkanVersion(String driverName, Context context);
    public native static int getVendorID(String driverName, Context context);
    public native static String getRenderer(String driverName, Context context);
    public native static String[] enumerateExtensions(String driverName, Context context);
    public native static void setGlobalEGLContext();

    static {
        System.loadLibrary("winlator");
    }
}
