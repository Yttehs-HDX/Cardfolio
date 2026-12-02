package com.shettydev.cardfolio

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/** Shared application entry point for Android and iOS. */
@Composable
fun CardfolioApp(
    appScope: AppScope,
    wheelFrameRateCap: Int = 90,
    viewModelStoreOwner: ViewModelStoreOwner? = null,
) {
    DisposableEffect(appScope) {
        onDispose { appScope.close() }
    }
    CompositionLocalProvider(
        LocalAppScope provides appScope,
        LocalWheelFrameRateCap provides wheelFrameRateCap,
    ) {
        if (viewModelStoreOwner == null) {
            CardfolioAppContent()
        } else {
            CompositionLocalProvider(LocalViewModelStoreOwner provides viewModelStoreOwner) {
                CardfolioAppContent()
            }
        }
    }
}

@Composable
private fun CardfolioAppContent() {
    val appearance = rememberCardfolioViewModel("appearance") { scope, _ -> AppearanceViewModel(scope) }
    val display by appearance.state.collectAsStateWithLifecycle()
    val dark = when (display.mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    CardfolioTheme(
        darkTheme = dark,
        dynamicColor = display.dynamicColor,
        colorPreset = display.colorPreset,
    ) {
        Surface(Modifier.fillMaxSize()) {
            val profiles = rememberCardfolioViewModel("profiles") { scope, _ -> ProfileController(scope) }
            CardfolioRoot(profiles)
        }
    }
}
