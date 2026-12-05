package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.darwin.*
import platform.darwin.NSObject
import platform.UIKit.*

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ObjCAction
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCurrencyCode
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSProcessInfo

import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleActionSheet
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIGestureRecognizerStateBegan
import platform.UIKit.UIGestureRecognizerStateCancelled
import platform.UIKit.UIGestureRecognizerStateChanged
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UIGestureRecognizerStateFailed
import platform.UIKit.UIImage
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerImageURL
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UILabel
import platform.UIKit.UINavigationController
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UIScreen
import platform.UIKit.UITabBarController
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.UIViewController
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.animateWithDuration

actual class SavedStateHandle actual constructor(initialState: Map<String, Any?>) {
    private val values = initialState.toMutableMap()

    @Suppress("UNCHECKED_CAST")
    actual operator fun <T> get(key: String): T? = values[key] as T?

    actual operator fun <T> set(key: String, value: T?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    @Suppress("UNCHECKED_CAST")
    actual fun <T> remove(key: String): T? = values.remove(key) as T?

    fun keys(): Set<String> = values.keys
}

@Composable
actual fun rememberPlatformSavedStateHandle(): SavedStateHandle = rememberSaveable(
    saver = mapSaver(
        save = { handle -> handle.keys().associateWith { handle.get<Any?>(it) } },
        restore = { SavedStateHandle(it) },
    ),
) { SavedStateHandle(emptyMap()) }

@Composable
actual fun rememberImagePicker(onPicked: (String?) -> Unit): ImagePicker {
    val latest by rememberUpdatedState(onPicked)
    val scope = rememberCoroutineScope()
    val picker = remember {
        UIImagePickerController().apply {
            sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary
            delegate = IosImagePickerDelegate { path -> scope.launch { latest(path) } }
        }
    }
    return remember(picker) {
        ImagePicker {
            NSOperationQueue.mainQueue.addOperationWithBlock {
                val controller = topViewController() ?: return@addOperationWithBlock
                picker.popoverPresentationController?.sourceView = controller.view
                picker.popoverPresentationController?.sourceRect = controller.view.bounds
                controller.presentViewController(picker, true, null)
            }
        }
    }
}

private class IosImagePickerDelegate(private val onPicked: (String?) -> Unit) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        val path = copyPickedImage(
            didFinishPickingMediaWithInfo[UIImagePickerControllerImageURL] as? NSURL,
            didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage,
        )
        picker.dismissViewControllerAnimated(true) { onPicked(path) }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true) { onPicked(null) }
    }
}

private fun copyPickedImage(url: NSURL?, image: UIImage?): String? = runCatching {
    val cache = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
    val directory = "$cache/picked-images"
    NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null)
    val png = url?.pathExtension.equals("png", ignoreCase = true)
    val target = "$directory/picked-${NSProcessInfo.processInfo.globallyUniqueString}.${if (png) "png" else "jpg"}"
    val data = url?.let { NSData.dataWithContentsOfURL(it) }
        ?: image?.let { UIImagePNGRepresentation(it) }
        ?: error("Cannot read selected image")
    if (data.writeToFile(target, true)) target else null
}.getOrNull()

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val latest by rememberUpdatedState(onBack)
    IosEdgeBackHandler(enabled, false, onStart = {}, onEnd = { _, accepted -> if (accepted) latest() })
}

@Composable
actual fun PlatformPredictiveBackHandler(enabled: Boolean, onBack: suspend (Flow<Float>) -> Unit) {
    val latest by rememberUpdatedState(onBack)
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    IosEdgeBackHandler(
        enabled,
        true,
        onStart = { channel -> job = scope.launch { latest(channel.receiveAsFlow()) } },
        onEnd = { channel, accepted ->
            if (accepted) channel?.close() else job?.cancel()
            channel?.close()
            job = null
        },
    )
}

@Composable
private fun IosEdgeBackHandler(
    enabled: Boolean,
    predictive: Boolean,
    onStart: (Channel<Float>) -> Unit,
    onEnd: (Channel<Float>?, Boolean) -> Unit,
) {
    val view = LocalUIViewController.current.view
    val rtl = UIApplication.sharedApplication.userInterfaceLayoutDirection == UIUserInterfaceLayoutDirection.UIUserInterfaceLayoutDirectionRightToLeft
    DisposableEffect(view, enabled, predictive, rtl) {
        if (!enabled) return@DisposableEffect onDispose { }
        val recognizer = IosEdgeBackRecognizer(rtl, predictive, onStart, onEnd).apply {
            cancelsTouchesInView = false
            delaysTouchesBegan = false
        }
        view.addGestureRecognizer(recognizer)
        onDispose { view.removeGestureRecognizer(recognizer) }
    }
}

private class IosEdgeBackRecognizer(
    private val rtl: Boolean,
    private val predictive: Boolean,
    private val onStart: (Channel<Float>) -> Unit,
    private val onEnd: (Channel<Float>?, Boolean) -> Unit,
) : UIPanGestureRecognizer(target = null, action = null), UIGestureRecognizerDelegateProtocol {
    private var channel: Channel<Float>? = null
    private var startX = 0.0
    private var progress = 0f
    private var active = false

    init {
        maximumNumberOfTouches = 1uL
        delegate = this
        addTarget(this, NSSelectorFromString("handlePan:"))
    }

    @ObjCAction
    fun handlePan(recognizer: UIPanGestureRecognizer) {
        val parent = recognizer.view ?: return
        val location = recognizer.locationInView(parent)
        when (recognizer.state) {
            UIGestureRecognizerStateBegan -> {
                startX = location.useContents { x }
                if ((!rtl && startX > 32.0) || (rtl && startX < parent.bounds.useContents { size.width } - 32.0)) {
                    active = false
                    return
                }
                active = true
                progress = 0f
                if (predictive) channel = Channel<Float>(Channel.CONFLATED).also { onStart(it) }
            }
            UIGestureRecognizerStateChanged -> {
                if (!active) return
                val distance = if (rtl) startX - location.useContents { x } else location.useContents { x } - startX
                progress = (distance / parent.bounds.useContents { size.width }).toFloat().coerceIn(0f, 1f)
                channel?.trySend(progress)
            }
            UIGestureRecognizerStateEnded -> {
                if (!active) return
                val velocity = recognizer.velocityInView(parent).useContents { x }
                val accepted = progress > 0.3f || (!rtl && velocity > 300.0) || (rtl && velocity < -300.0)
                channel?.trySend(progress)
                channel?.close()
                onEnd(channel, accepted)
                channel = null
                active = false
            }
            UIGestureRecognizerStateCancelled, UIGestureRecognizerStateFailed -> {
                channel?.close()
                onEnd(channel, false)
                channel = null
                active = false
            }
            else -> Unit
        }
    }

    override fun gestureRecognizerShouldBegin(gestureRecognizer: UIGestureRecognizer): Boolean {
        val parent = gestureRecognizer.view ?: return false
        val x = gestureRecognizer.locationInView(parent).useContents { x }
        return (!rtl && x <= 32.0) || (rtl && x >= parent.bounds.useContents { size.width } - 32.0)
    }
}

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null

@Composable
actual fun PlatformSystemBarAppearance(darkTheme: Boolean) {
    UIApplication.sharedApplication.setStatusBarStyle(
        if (darkTheme) UIStatusBarStyleLightContent else UIStatusBarStyleDarkContent,
        false,
    )
}

@Composable
actual fun PlatformSecureScreen(enabled: Boolean) {
    DisposableEffect(enabled) {
        Platform.setSecureScreen(enabled)
        onDispose { Platform.setSecureScreen(false) }
    }
}

@Composable
actual fun PlatformScreenshotProtection(enabled: Boolean) = PlatformSecureScreen(enabled)

@Composable
actual fun PlatformWheelRefreshRate(enabled: Boolean, hz: Int) = Unit

@Composable
actual fun platformBlurSupported(): Boolean = true

@Composable
actual fun platformMotionScale(): Float = if (UIAccessibilityIsReduceMotionEnabled()) 0f else 1f

actual fun showPlatformToast(message: String) {
    NSOperationQueue.mainQueue.addOperationWithBlock {
        val window = UIApplication.sharedApplication.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
            ?: return@addOperationWithBlock
        val label = UILabel(frame = window.bounds).apply {
            backgroundColor = UIColor.colorWithRed(0.12, 0.12, 0.12, 0.92)
            textColor = UIColor.whiteColor
            text = message
            font = UIFont.systemFontOfSize(14.0)
            textAlignment = NSTextAlignmentCenter
            numberOfLines = 0
            layer.cornerRadius = 12.0
            alpha = 0.0
            setUserInteractionEnabled(false)
        }
        val width = minOf(window.bounds.useContents { size.width } - 32.0, 420.0)
        val measured = label.sizeThatFits(CGSizeMake(width, window.bounds.useContents { size.height }))
        label.setFrame(CGRectMake(
            (window.bounds.useContents { size.width } - width) / 2.0,
            window.bounds.useContents { size.height } - measured.useContents { height } - 120.0,
            width,
            measured.useContents { height } + 24.0,
        ))
        window.addSubview(label)
        UIView.animateWithDuration(0.2) { label.alpha = 1.0 }
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 2_000_000_000L), dispatch_get_main_queue()) {
            UIView.animateWithDuration(0.2) {
                label.alpha = 0.0
                label.removeFromSuperview()
            }
        }
    }
}

actual fun currencyDisplayName(code: String, locale: String): String =
    NSLocale(localeIdentifier = locale).displayNameForKey(NSLocaleCurrencyCode, code) ?: code

actual fun resolveLocalTimestamp(value: String): kotlinx.datetime.Instant {
    val local = parseLocalDateTime(value)
    val zone = currentTimeZone()
    val instant = local.toInstant(zone)
    check(instant.toLocalDateTime(zone) == local) { InvalidLedgerTimeException() }
    return instant
}

actual suspend fun prewarmCardFaces(paths: Collection<String>) = FaceThumbnails.prewarm(Platform, paths)

internal actual fun chartCoordinate(value: com.ionspin.kotlin.bignum.decimal.BigDecimal): Float = value.floatValue()

private fun topViewController(): UIViewController? {
    val window = UIApplication.sharedApplication.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
    var current = window?.rootViewController
    while (current != null) {
        val presented = current.presentedViewController
        current = presented ?: (current as? UINavigationController)?.visibleViewController
            ?: (current as? UITabBarController)?.selectedViewController
            ?: return current
    }
    return null
}
