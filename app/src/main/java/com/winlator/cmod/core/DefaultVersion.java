package com.winlator.cmod.core;

public abstract class DefaultVersion {
    public static final String BOX64 = "0.4.3";
    // As in Bannerlator: new arm64ec containers default to FEXCore 2609-unix, the build whose
    // libarm64ecfex.so/libwow64fex.so companion lives in the shared
    // imagefs/usr/lib/wine/aarch64-unix slot. Bannerlator's bionic Proton layers (v14/v16) are
    // built for this pairing; a DLL-only FEX (2601/2605) leaves their x86_64 processes without
    // the unixlib ntdll asks for, which is the black desktop.
    public static final String WOWBOX64 = "0.3.7";
    public static final String FEXCORE = "2609-unix";
    public static final String WRAPPER = "System";
    public static final String WRAPPER_ADRENO = "turnip25.1.0";
    public static final String DXVK = "1.7.2";
    public static final String D8VK = "1.0";
    public static final String VKD3D = "None";
    public static final String GLADIO = "1.1";
}