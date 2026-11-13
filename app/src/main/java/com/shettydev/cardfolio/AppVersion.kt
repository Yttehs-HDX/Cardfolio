package com.shettydev.cardfolio

import android.content.Context
import android.content.pm.ApplicationInfo

internal data class AppVersionInfo(
    val versionName: String,
    val debug: Boolean,
    val packageName: String,
)

internal fun appVersionInfo(context: Context): AppVersionInfo {
    val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    val debug = (packageInfo?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return AppVersionInfo(
        versionName = packageInfo?.versionName ?: context.getString(R.string.state_unknown),
        debug = debug,
        packageName = context.packageName,
    )
}

/** Version and build type in one line, shared by settings and the about screen. */
internal fun appVersionLabel(context: Context, info: AppVersionInfo = appVersionInfo(context)): String =
    context.getString(
        R.string.settings_version,
        info.versionName,
        context.getString(if (info.debug) R.string.settings_build_debug else R.string.settings_build_release),
    )
