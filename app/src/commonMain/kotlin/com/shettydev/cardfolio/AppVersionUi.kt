package com.shettydev.cardfolio

import androidx.compose.runtime.Composable

@Composable
fun appVersionLabel(info: AppVersionInfo = LocalAppScope.current.platform.version): String =
    stringResource(
        CardfolioResources.string.settings_version,
        info.versionName,
        stringResource(if (info.debug) CardfolioResources.string.settings_build_debug else CardfolioResources.string.settings_build_release),
    )
