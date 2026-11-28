package com.winlator.cmod.core;

import android.content.Context;

/**
 * Log capture was removed from this build (REMAKE-RC9): the container never writes
 * {@code panvk_container.log}, the guest's stderr is not piped and Box64/Wine debug logs are not
 * enabled for capture. The class stays as a no-op so the launch path keeps its shape and the
 * user's own WINEDEBUG channels are passed through untouched.
 */
public final class ContainerLogger {
    public static final String PREF_ENABLED = "panvk_container_log";
    public static final String PREF_FULL_WINE_DEBUG = "full_wine_debug";
    public static final String LOG_FILE_NAME = "panvk_container.log";

    private ContainerLogger() {}

    public static void setForceEnabled(boolean enabled) {}

    public static boolean isEnabled(Context context) {
        return false;
    }

    public static void startSession(Context context, String containerName, String graphicsDriver,
                                    String dxwrapper, String wineDebug) {}

    public static void attach() {}

    public static void detach() {}

    public static void endSession(String reason) {}

    public static void onGuestLine(String line) {}

    public static void note(String message) {}

    /** The user's channels exactly as configured; nothing is added for a log that no longer exists. */
    public static String wineDebugChannelsForLog(String userChannels) {
        return userChannels;
    }

    /** True for the PanVK (and PanVK+wrapper) drivers. */
    public static boolean isPanVKDriver(String graphicsDriver) {
        return com.winlator.cmod.container.Container.isPanVK(graphicsDriver);
    }
}
