package com.shettydev.cardfolio

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow

/** App-wide construction owner available to every common composable. */
val LocalAppScope = androidx.compose.runtime.compositionLocalOf<AppScope> {
    error("LocalAppScope must be provided by CardfolioApp")
}

val LocalWheelFrameRateCap = androidx.compose.runtime.compositionLocalOf { 90 }

// iOS scroll views extend under the home indicator. Keep their last item reachable.
internal val LocalHomeIndicatorInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

class ImagePicker internal constructor(private val launchPicker: () -> Unit) {
    fun launch() = launchPicker()
}

@Composable
expect fun rememberImagePicker(onPicked: (String?) -> Unit): ImagePicker

@Composable
expect fun rememberPlatformSavedStateHandle(): SavedStateHandle

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Magnitude is completion (0..1). Negative progress starts at the layout's trailing edge. */
@Composable
expect fun PlatformPredictiveBackHandler(enabled: Boolean, onBack: suspend (Flow<Float>) -> Unit)

@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

@Composable
expect fun PlatformSystemBarAppearance(darkTheme: Boolean)

@Composable
expect fun PlatformSecureScreen(enabled: Boolean)

@Composable
expect fun PlatformScreenshotProtection(enabled: Boolean)

@Composable
expect fun PlatformWheelRefreshRate(enabled: Boolean, hz: Int)

@Composable
expect fun platformBlurSupported(): Boolean

@Composable
expect fun platformMotionScale(): Float

expect fun showPlatformToast(message: String)

expect fun currencyDisplayName(code: String, locale: String): String

/** Resolves canonical local time and throws InvalidLedgerTimeException for a gap or overlap. */
expect fun resolveLocalTimestamp(value: String): kotlinx.datetime.Instant

expect suspend fun prewarmCardFaces(paths: Collection<String>)

internal expect fun chartCoordinate(value: com.ionspin.kotlin.bignum.decimal.BigDecimal): Float

