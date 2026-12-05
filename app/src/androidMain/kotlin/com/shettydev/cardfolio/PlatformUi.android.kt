package com.shettydev.cardfolio

import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.SavedStateHandle
import java.io.File
import java.util.Currency
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

actual typealias SavedStateHandle = androidx.lifecycle.SavedStateHandle

@Composable
actual fun rememberImagePicker(onPicked: (String?) -> Unit): ImagePicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) {
            onPicked(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val path = withContext(Dispatchers.IO) { copyPickedImage(context, uri) }
            onPicked(path)
        }
    }
    return remember(launcher) {
        ImagePicker { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
}

private fun copyPickedImage(context: android.content.Context, uri: Uri): String? = runCatching {
    val mime = context.contentResolver.getType(uri)
    val suffix = when (mime) {
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        else -> ".jpg"
    }
    val directory = File(context.cacheDir, "picked-images").apply { mkdirs() }
    val target = File.createTempFile("picked-", suffix, directory)
    try {
        requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open selected image" }.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        target.absolutePath
    } catch (failure: Throwable) {
        target.delete()
        throw failure
    }
}.getOrNull()

@Composable
actual fun rememberPlatformSavedStateHandle(): SavedStateHandle = rememberSaveable(
    saver = mapSaver(
        save = { handle -> handle.keys().associateWith { handle.get<Any?>(it) } },
        restore = { SavedStateHandle(it) },
    ),
) { SavedStateHandle() }

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

@Composable
actual fun PlatformPredictiveBackHandler(enabled: Boolean, onBack: suspend (kotlinx.coroutines.flow.Flow<Float>) -> Unit) {
    PredictiveBackHandler(enabled) { events -> onBack(events.map { it.progress }) }
}

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? {
    val context = LocalContext.current
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
}

@Composable
actual fun PlatformSystemBarAppearance(darkTheme: Boolean) {
    val view = LocalView.current
    val activity = LocalActivity.current
    if (activity != null && !activity.isDestroyed) {
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }
}

@Composable
actual fun PlatformSecureScreen(enabled: Boolean) {
    DisposableEffect(enabled) {
        Platform.setSecureScreen(enabled)
        onDispose { Platform.setSecureScreen(false) }
    }
}

@Composable
actual fun PlatformScreenshotProtection(enabled: Boolean) {
    val activity = LocalActivity.current
    DisposableEffect(activity, enabled) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity?.setRecentsScreenshotEnabled(!enabled)
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity?.setRecentsScreenshotEnabled(true)
        }
    }
}

@Composable
actual fun PlatformWheelRefreshRate(enabled: Boolean, hz: Int) {
    val activity = LocalActivity.current
    DisposableEffect(activity, enabled, hz) {
        val window = activity?.window
        val previous = window?.attributes?.preferredRefreshRate ?: 0f
        if (window != null && enabled && hz > 0) window.attributes = window.attributes.apply { preferredRefreshRate = hz.toFloat() }
        onDispose {
            if (window != null && enabled && hz > 0) window.attributes = window.attributes.apply { preferredRefreshRate = previous }
        }
    }
}

@Composable
actual fun platformBlurSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
actual fun platformMotionScale(): Float {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f).coerceIn(0f, 1f)
        }.getOrDefault(1f)
    }
}

actual fun showPlatformToast(message: String) {
    val activity = AppStorage.currentActivity ?: return
    activity.runOnUiThread { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show() }
}

actual fun currencyDisplayName(code: String, locale: String): String =
    Currency.getInstance(code).getDisplayName(Locale.forLanguageTag(locale))

actual fun resolveLocalTimestamp(value: String): kotlinx.datetime.Instant {
    val local = parseLocalDateTime(value)
    val zone = currentTimeZone()
    val instant = local.toInstant(zone)
    if (instant.toLocalDateTime(zone) != local) throw InvalidLedgerTimeException()
    return instant
}

actual suspend fun prewarmCardFaces(paths: Collection<String>) = FaceThumbnails.prewarm(Platform, paths)

internal actual fun chartCoordinate(value: com.ionspin.kotlin.bignum.decimal.BigDecimal): Float =
    value.floatValue(exactRequired = false)
