package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.shettydev.cardfolio.backup.IosPinnedImageDirectory
import com.shettydev.cardfolio.backup.IosDocumentAccess
import com.shettydev.cardfolio.backup.PortableCrypto
import com.shettydev.cardfolio.backup.PortableHash
import com.shettydev.cardfolio.backup.PortableImageDirectory

import platform.Foundation.NSFileHandle

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import okio.FileSystem
import okio.BufferedSink
import okio.BufferedSource
import okio.Path.Companion.toPath
import okio.buffer
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDecimalNumber
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.darwin.NSObjectProtocol

import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSTimeZone
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UINavigationController
import platform.UIKit.UIScreen
import platform.UIKit.UIScreenCapturedDidChangeNotification
import platform.UIKit.UITabBarController
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.UIViewController

import platform.posix.O_CLOEXEC
import platform.posix.O_DIRECTORY
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.fsync
import platform.posix.open

actual object Platform : PlatformServices {
    override val filesDir: String get() = IosAppStorage.filesDir
    override val cacheDir: String get() = IosAppStorage.cacheDir
    override val version: AppVersionInfo get() = appVersionInfo()
    override val dynamicColorSupported: Boolean get() = false
    override val reduceMotion: Boolean? get() = UIAccessibilityIsReduceMotionEnabled()
    override val is24Hour: Boolean
        get() = !(NSDateFormatter.dateFormatFromTemplate("j", 0u, NSLocale(localeIdentifier = currentLocale())) ?: "").contains('a', ignoreCase = true)

    override fun currentLocale(): String = AppLocale.currentLocale()
    override fun deviceLocale(): String = AppLocale.deviceLocale()
    override fun timeZone(): String = NSTimeZone.localTimeZone.name

    override fun formatMoney(
        minorUnits: Long,
        currencyCode: String,
        scale: Int,
        locale: String,
        grouping: Boolean,
    ): String = numberFormatter(locale, NSNumberFormatterCurrencyStyle, grouping).apply {
        this.currencyCode = currencyCode
        minimumFractionDigits = scale.toULong()
        maximumFractionDigits = scale.toULong()
    }.stringFromNumber(
        NSDecimalNumber(string = scaledDecimal(minorUnits, scale)),
    ) ?: ""

    override fun formatNumber(
        value: String,
        locale: String,
        minimumFractionDigits: Int,
        maximumFractionDigits: Int,
        grouping: Boolean,
    ): String = numberFormatter(locale, NSNumberFormatterDecimalStyle, grouping).apply {
        this.minimumFractionDigits = minimumFractionDigits.toULong()
        this.maximumFractionDigits = maximumFractionDigits.toULong()
    }.stringFromNumber(NSDecimalNumber(string = value)) ?: ""


    override fun decimalSymbols(locale: String): DecimalSymbols =
        numberFormatter(locale, NSNumberFormatterDecimalStyle, true).let {
            DecimalSymbols(
                requireNotNull(it.decimalSeparator).single(),
                requireNotNull(it.groupingSeparator).single(),
                requireNotNull(it.minusSign).single(),
            )
        }

    override fun formatDate(epochMillis: Long, pattern: String, locale: String): String =
        NSDateFormatter().apply {
            this.locale = NSLocale(localeIdentifier = locale)
            dateFormat = pattern
            timeZone = NSTimeZone.localTimeZone
        }.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0))

    override fun bestDatePattern(skeleton: String, locale: String): String =
        requireNotNull(NSDateFormatter.dateFormatFromTemplate(skeleton, 0u, NSLocale(localeIdentifier = locale)))

    override fun currencyFractionDigits(code: String): Int? = runCatching {
        NSNumberFormatter().apply {
            numberStyle = NSNumberFormatterCurrencyStyle
            currencyCode = code
        }.maximumFractionDigits.toInt().takeIf { it >= 0 }
    }.getOrNull()

    override fun defaultCurrencyCode(): String = NSLocale.currentLocale.currencyCode ?: "USD"

    override fun decodeImage(path: String, maxSide: Int): DecodedImage? = IosImageCodec.decode(path, maxSide)

    override fun encodeImage(image: DecodedImage, path: String, quality: Int): Boolean =
        IosImageCodec.encode(image, path, quality)

    override fun renderAccountCard(name: String, width: Int, height: Int): DecodedImage? =
        IosImageCodec.renderAccountCard(name, width, height)

    override fun sha256(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) return PortableCrypto.newSha256().digest()
        val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
        bytes.usePinned { input ->
            digest.usePinned { output ->
                check(CC_SHA256(input.addressOf(0).reinterpret<UByteVar>(), bytes.size.toUInt(), output.addressOf(0).reinterpret<UByteVar>()) != null)
            }
        }
        return digest
    }

    override fun newSha256(): PortableHash = PortableCrypto.newSha256()

    override fun syncFile(path: String) {
        val handle = requireNotNull(NSFileHandle.fileHandleForUpdatingAtPath(path)) { "Cannot open $path" }
        try {
            handle.synchronizeFile()
        } finally {
            handle.closeFile()
        }
    }

    override fun syncDirectory(path: String) {
        val fd = open(path, O_RDONLY or O_DIRECTORY or O_CLOEXEC, 0)
        check(fd >= 0) { "Cannot open directory $path" }
        try {
            check(fsync(fd) == 0) { "Cannot sync directory $path" }
        } finally {
            close(fd)
        }
    }

    override fun validateImage(path: String): Boolean = IosImageCodec.decode(path, 4096) != null

    override fun openPinnedImageDirectory(uri: String): PortableImageDirectory? = runCatching {
        IosPinnedImageDirectory.open(requireNotNull(fileUrl(uri).path))
    }.getOrNull()

    override fun databasePath(name: String): String = "$filesDir/$name".also { path ->
        val parent = path.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) if (!FileSystem.SYSTEM.exists(parent.toPath())) FileSystem.SYSTEM.createDirectories(parent.toPath())

    }

    override fun createDatabase(path: String): WalletDatabase {
        val resolved = if (path.startsWith('/')) path else databasePath(path)
        return Room.databaseBuilder<WalletDatabase>(name = resolved)
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()
    }

    override fun openInput(uri: String): BufferedSource? = runCatching {
        val path = requireNotNull(fileUrl(uri).path)
        (IosDocumentAccess.source(path) ?: FileSystem.SYSTEM.source(path.toPath())).buffer()
    }.getOrNull()

    override fun openOutput(uri: String): BufferedSink? = runCatching {
        val path = requireNotNull(fileUrl(uri).path)
        IosDocumentAccess.sink(path) ?: run {
            val parent = path.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) if (!FileSystem.SYSTEM.exists(parent.toPath())) FileSystem.SYSTEM.createDirectories(parent.toPath())
            FileSystem.SYSTEM.sink(path.toPath()).buffer()
        }
    }.getOrNull()

    override fun setSecureScreen(enabled: Boolean) = IosScreenPrivacy.setEnabled(enabled)

    override fun shareFile(path: String, mimeType: String) {
        NSOperationQueue.mainQueue.addOperationWithBlock {
            val controller = topViewController() ?: return@addOperationWithBlock
            val sheet = UIActivityViewController(
                activityItems = listOf(NSURL.fileURLWithPath(path)),
                applicationActivities = null,
            )
            if (sheet.popoverPresentationController != null) {
                sheet.popoverPresentationController?.sourceView = controller.view
                sheet.popoverPresentationController?.sourceRect = controller.view.bounds
            }
            controller.presentViewController(sheet, true, null)
        }
    }

    override fun close() {
        IosScreenPrivacy.close()
        IosDocumentAccess.close()
    }

    private fun numberFormatter(
        locale: String,
        style: platform.Foundation.NSNumberFormatterStyle,
        grouping: Boolean,
    ) = NSNumberFormatter().apply {
        this.locale = NSLocale(localeIdentifier = locale)
        numberStyle = style
        usesGroupingSeparator = grouping
    }

    private fun fileUrl(value: String): NSURL =
        if (value.contains("://")) NSURL(string = value) else NSURL.fileURLWithPath(value)

    private fun topViewController(): UIViewController? {
        val window = UIApplication.sharedApplication.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
        var current = window?.rootViewController
        while (current != null) {
            current = when (val presented = current.presentedViewController) {
                null -> (current as? UINavigationController)?.visibleViewController
                    ?: (current as? UITabBarController)?.selectedViewController
                    ?: return current
                else -> presented
            }
        }
        return null
    }
}

private object IosScreenPrivacy {
    private var enabled = false
    private var overlay: UIView? = null
    private var observer: NSObjectProtocol? = null

    fun setEnabled(value: Boolean) {
        enabled = value
        if (observer == null) {
            observer = NSNotificationCenter.defaultCenter.addObserverForName(
                UIScreenCapturedDidChangeNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { update() }
        }
        update()
    }

    fun close() {
        enabled = false
        observer?.let(NSNotificationCenter.defaultCenter::removeObserver)
        observer = null
        overlay?.removeFromSuperview()
        overlay = null
    }

    private fun update() {
        NSOperationQueue.mainQueue.addOperationWithBlock {
            val window = UIApplication.sharedApplication.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
            val visible = enabled && UIScreen.mainScreen.isCaptured() && window != null
            if (!visible) {
                overlay?.removeFromSuperview()
                overlay = null
                return@addOperationWithBlock
            }
            if (overlay?.superview !== window) {
                overlay?.removeFromSuperview()
                val cover = UIView(frame = requireNotNull(window).bounds).apply {
                    backgroundColor = UIColor.colorWithRed(0.988, 0.973, 0.945, 1.0)
                    setUserInteractionEnabled(false)
                    autoresizingMask = platform.UIKit.UIViewAutoresizingFlexibleWidth or platform.UIKit.UIViewAutoresizingFlexibleHeight
                }
                requireNotNull(window).addSubview(cover)
                overlay = cover
            }
        }
    }
}

private fun scaledDecimal(minorUnits: Long, scale: Int): String {
    require(scale in 0..18)
    if (scale == 0) return minorUnits.toString()
    val negative = minorUnits < 0
    val magnitude = if (minorUnits == Long.MIN_VALUE) {
        "9223372036854775808"
    } else {
        (if (negative) -minorUnits else minorUnits).toString()
    }
    val digits = magnitude.padStart(scale + 1, '0')
    val integer = digits.dropLast(scale)
    val fraction = digits.takeLast(scale)
    return (if (negative) "-" else "") + integer + "." + fraction
}
