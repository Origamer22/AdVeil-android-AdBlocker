package com.adveil.app.data

object AppConstants {
    const val ADVEIL_PACKAGE = "com.adveil.app"
    const val SIMULATED_AD_HOST_CLASS = "com.adveil.app.ui.SimulatedAdActivity"
    const val SIMULATED_AD_PLAYER_CLASS = "com.adveil.app.ui.SimulatedAdPlayerActivity"

    val LAUNCHER_PACKAGES: Set<String> = setOf(
        // AOSP Launchers
        "com.android.launcher",
        "com.android.launcher2",
        "com.android.launcher3",
        // Google Nexus / Pixel Launcher
        "com.google.android.apps.nexuslauncher",
        "com.google.android.launcher",
        // Samsung One UI Home
        "com.sec.android.app.launcher",
        // Xiaomi MIUI / HyperOS & POCO Launcher
        "com.miui.home",
        "com.mi.android.globallauncher",
        // Huawei & Honor
        "com.huawei.android.launcher",
        "com.hihonor.android.launcher",
        // Oppo / ColorOS
        "com.oppo.launcher",
        "com.coloros.launcher",
        // OnePlus
        "net.oneplus.launcher",
        "com.oneplus.launcher",
        // Other common OEM launchers
        "com.bbk.launcher2",
        "com.motorola.launcher3",
        "com.sonyericsson.home",
        "com.nothing.launcher",
        // Popular 3rd-party launchers
        "com.teslacoilsw.launcher",
        "com.microsoft.launcher"
    )

    val PROTECTED_SYSTEM_PACKAGES: Set<String> = LAUNCHER_PACKAGES + setOf(
        // Core Android framework, SystemUI, Settings
        "android",
        "com.android.systemui",
        "com.android.settings",
        // Telecom & Phone / Dialer / In-Call UI
        "com.android.server.telecom",
        "com.android.phone",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.incallui",
        "com.samsung.android.incallui",
        // Permission Controller (AOSP + Google)
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        // Package Installer (AOSP + Google + Samsung)
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        // Common Input Method Editors (IMEs / Keyboards)
        "com.google.android.inputmethod.latin",
        "com.android.inputmethod.latin",
        "com.touchtype.swiftkey",
        "com.samsung.android.honeyboard",
        "com.sec.android.inputmethod",
        "com.baidu.input",
        "com.sohu.inputmethod.sogou",
        "com.iflytek.inputmethod",
        "com.menny.android.anysoftkeyboard",
        "dev.patrickgold.florisboard"
    )
}
