package com.shettydev.cardfolio

import android.content.Context
import android.content.pm.ApplicationInfo


internal fun appVersionInfo(context: Context): AppVersionInfo {
    val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    val debug = (packageInfo?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return AppVersionInfo(
        versionName = packageInfo?.versionName ?: context.getString(CardfolioResources.string.state_unknown),

        debug = debug,
        packageName = context.packageName,
    )
}

/** Version and build type in one line, shared by settings and the about screen. */
internal fun appVersionLabel(context: Context, info: AppVersionInfo = appVersionInfo(context)): String =
    context.getString(
        CardfolioResources.string.settings_version,

        info.versionName,
        context.getString(if (info.debug) CardfolioResources.string.settings_build_debug else CardfolioResources.string.settings_build_release),
    )
