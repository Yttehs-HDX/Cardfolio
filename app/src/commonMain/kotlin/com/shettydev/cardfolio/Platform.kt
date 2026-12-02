package com.shettydev.cardfolio

import com.benasher44.uuid.uuid4
import com.shettydev.cardfolio.backup.PortableHash
import com.shettydev.cardfolio.backup.PortableImageDirectory
import okio.BufferedSink
import okio.BufferedSource
import okio.Closeable
import okio.FileSystem
import okio.Path.Companion.toPath

data class DecodedImage(val width: Int, val height: Int, val argb: IntArray)

data class AppVersionInfo(val versionName: String, val debug: Boolean, val packageName: String)

data class DecimalSymbols(val decimal: Char, val grouping: Char, val minus: Char)

interface PlatformServices : Closeable {
    val filesDir: String
    val cacheDir: String
    val version: AppVersionInfo
    val dynamicColorSupported: Boolean
    val reduceMotion: Boolean?
    val is24Hour: Boolean

    fun currentLocale(): String
    fun deviceLocale(): String
    fun timeZone(): String
    fun formatMoney(minorUnits: Long, currencyCode: String, scale: Int, locale: String, grouping: Boolean): String
    fun formatNumber(value: String, locale: String, minimumFractionDigits: Int, maximumFractionDigits: Int, grouping: Boolean): String
    fun decimalSymbols(locale: String): DecimalSymbols
    fun formatDate(epochMillis: Long, pattern: String, locale: String): String
    fun bestDatePattern(skeleton: String, locale: String): String
    fun currencyFractionDigits(code: String): Int?
    fun defaultCurrencyCode(): String
    fun decodeImage(path: String, maxSide: Int): DecodedImage?
    fun encodeImage(image: DecodedImage, path: String, quality: Int): Boolean
    fun renderAccountCard(name: String, width: Int, height: Int): DecodedImage?
    fun sha256(bytes: ByteArray): ByteArray
    fun openInput(uri: String): BufferedSource?
    fun newSha256(): PortableHash
    fun syncFile(path: String)
    fun syncDirectory(path: String)
    fun validateImage(path: String): Boolean
    fun openPinnedImageDirectory(uri: String): PortableImageDirectory?
    fun databasePath(name: String): String
    fun createDatabase(path: String): WalletDatabase
    fun openOutput(uri: String): BufferedSink?
    fun setSecureScreen(enabled: Boolean)
    fun shareFile(path: String, mimeType: String)
    override fun close() = Unit
    fun randomUuid(): String = uuid4().toString()
    fun canonicalPath(path: String): String? =
        runCatching { FileSystem.SYSTEM.canonicalize(path.toPath()).toString() }.getOrNull()
    fun atomicMove(source: String, destination: String) {
        FileSystem.SYSTEM.atomicMove(source.toPath(), destination.toPath())
    }
    fun deleteImageThumbnails(path: String) = FaceThumbnails.delete(this, path)
    fun formatDateTime(epochMillis: Long, pattern: String): String =
        formatDate(epochMillis, pattern, currentLocale())
}

expect object Platform : PlatformServices
