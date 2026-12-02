package com.shettydev.cardfolio

import android.net.Uri
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.text.format.DateFormat
import com.shettydev.cardfolio.backup.PinnedImageDirectory
import com.shettydev.cardfolio.backup.PortableCrypto
import com.shettydev.cardfolio.backup.PortableHash
import com.shettydev.cardfolio.backup.PortableImageDirectory
import java.io.File
import java.io.RandomAccessFile
import java.math.BigDecimal
import java.security.MessageDigest
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Locale
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source

/** Android process services. [AppStorage] owns the application context lifetime. */
actual object Platform : PlatformServices {
    override val filesDir: String get() = requireApplication().filesDir.absolutePath
    override val cacheDir: String get() = requireApplication().cacheDir.absolutePath
    override val version: AppVersionInfo get() = appVersionInfo(requireApplication())
    override val dynamicColorSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    override val reduceMotion: Boolean? get() = null
    override val is24Hour: Boolean get() = DateFormat.is24HourFormat(requireApplication())

    // These must work before CardfolioApplication.onCreate(): unit tests and early formatting
    // call them without an Application, so fall back to the process default locale.
    override fun currentLocale(): String = runCatching { AppLocale.currentLocale() }
        .getOrElse { java.util.Locale.getDefault().toLanguageTag() }

    override fun deviceLocale(): String = runCatching { AppLocale.deviceLocale() }
        .getOrElse { java.util.Locale.getDefault().toLanguageTag() }
    override fun timeZone(): String = java.util.TimeZone.getDefault().id

    override fun formatMoney(
        minorUnits: Long,
        currencyCode: String,
        scale: Int,
        locale: String,
        grouping: Boolean,
    ): String {
        val formatter = NumberFormat.getCurrencyInstance(Locale.forLanguageTag(locale)).apply {
            currency = Currency.getInstance(currencyCode)
            minimumFractionDigits = scale
            maximumFractionDigits = scale
            isGroupingUsed = grouping
        }
        // Some CLDR data puts a no-break space before the currency symbol. Normalizing it keeps
        // the amount byte-identical across JDK, ICU and platform versions.
        return formatter.format(BigDecimal.valueOf(minorUnits, scale)).replace('\u00a0', ' ')
    }

    override fun formatNumber(
        value: String,
        locale: String,
        minimumFractionDigits: Int,
        maximumFractionDigits: Int,
        grouping: Boolean,
    ): String = NumberFormat.getNumberInstance(Locale.forLanguageTag(locale)).apply {
        this.minimumFractionDigits = minimumFractionDigits
        this.maximumFractionDigits = maximumFractionDigits
        isGroupingUsed = grouping
    }.format(BigDecimal(value))

    override fun decimalSymbols(locale: String): DecimalSymbols =
        DecimalFormatSymbols.getInstance(Locale.forLanguageTag(locale)).let {
            DecimalSymbols(it.decimalSeparator, it.groupingSeparator, it.minusSign)
        }

    override fun formatDate(epochMillis: Long, pattern: String, locale: String): String =
        SimpleDateFormat(pattern, Locale.forLanguageTag(locale)).apply {
            timeZone = java.util.TimeZone.getDefault()
        }.format(java.util.Date(epochMillis))

    override fun bestDatePattern(skeleton: String, locale: String): String =
        DateFormat.getBestDateTimePattern(Locale.forLanguageTag(locale), skeleton)

    override fun currencyFractionDigits(code: String): Int? =
        runCatching { Currency.getInstance(code).defaultFractionDigits.takeIf { it >= 0 } }.getOrNull()

    override fun defaultCurrencyCode(): String =
        runCatching { Currency.getInstance(Locale.forLanguageTag(deviceLocale())).currencyCode }.getOrElse { "USD" }

    override fun decodeImage(path: String, maxSide: Int): DecodedImage? = AndroidImageCodec.decode(path, maxSide)

    override fun encodeImage(image: DecodedImage, path: String, quality: Int): Boolean =
        AndroidImageCodec.encode(image, path, quality)

    override fun renderAccountCard(name: String, width: Int, height: Int): DecodedImage? =
        AndroidImageCodec.renderAccountCard(name, width, height)

    override fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    override fun newSha256(): PortableHash = PortableCrypto.newSha256()

    override fun syncFile(path: String) {
        RandomAccessFile(path, "rw").use { it.fd.sync() }
    }

    override fun syncDirectory(path: String) {
        val fd = Os.open(path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(fd)
        } finally {
            Os.close(fd)
        }
    }

    override fun validateImage(path: String): Boolean = AndroidImageValidation.validate(path)

    override fun openPinnedImageDirectory(uri: String): PortableImageDirectory? = runCatching {
        val parsed = Uri.parse(uri)
        val path = if (parsed.scheme == "file") requireNotNull(parsed.path) else uri
        PinnedImageDirectory.open(File(path))
    }.getOrNull()

    override fun databasePath(name: String): String =
        requireApplication().getDatabasePath(name).apply { parentFile?.mkdirs() }.absolutePath

    override fun createDatabase(path: String): WalletDatabase =
        AppStorage.createDatabase(if (File(path).isAbsolute) path else databasePath(path))

    override fun openInput(uri: String): BufferedSource? = runCatching {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == null || parsed.scheme == "file") {
            File(parsed.path ?: uri).inputStream().source().buffer()
        } else {
            requireApplication().contentResolver.openInputStream(parsed)?.source()?.buffer()
        }
    }.getOrNull()

    override fun openOutput(uri: String): BufferedSink? = runCatching {
        requireApplication().contentResolver.openOutputStream(Uri.parse(uri), "w")?.sink()?.buffer()
    }.getOrNull()

    override fun setSecureScreen(enabled: Boolean) {
        val activity = AppStorage.currentActivity ?: return
        activity.runOnUiThread {
            if (enabled) activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun shareFile(path: String, mimeType: String) {
        val activity = AppStorage.currentActivity ?: return
        activity.runOnUiThread {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                File(path),
            )
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(android.content.Intent.createChooser(intent, null))
        }
    }
}
