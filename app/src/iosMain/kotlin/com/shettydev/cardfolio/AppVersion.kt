package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import platform.Foundation.NSBundle

internal fun appVersionInfo(): AppVersionInfo {
    val info = NSBundle.mainBundle.infoDictionary
    return AppVersionInfo(
        versionName = info?.get("CFBundleShortVersionString") as? String ?: "Unknown",
        debug = kotlin.native.Platform.isDebugBinary,
        packageName = info?.get("CFBundleIdentifier") as? String ?: "com.shettydev.cardfolio",
    )
}
