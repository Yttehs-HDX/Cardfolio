package com.shettydev.cardfolio

import platform.Foundation.CFBundleIdentifierKey
import platform.Foundation.CFBundleShortVersionStringKey
import platform.Foundation.NSBundle

internal fun appVersionInfo(): AppVersionInfo {
    val info = NSBundle.mainBundle.infoDictionary
    return AppVersionInfo(
        versionName = info?.get(CFBundleShortVersionStringKey) as? String ?: "Unknown",
        debug = kotlin.native.Platform.isDebugBinary,
        packageName = info?.get(CFBundleIdentifierKey) as? String ?: "com.shettydev.cardfolio",
    )
}
