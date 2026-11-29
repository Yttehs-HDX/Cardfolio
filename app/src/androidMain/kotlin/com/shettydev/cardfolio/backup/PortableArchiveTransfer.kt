package com.shettydev.cardfolio.backup

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** SAF transfer never deletes or replaces a document other than the destination chosen by the user. */
internal object PortableArchiveTransfer {
    // Allow the small authenticated-encryption header/tag on top of the plaintext container bound.
    private const val MAX_ARCHIVE = 600L * 1024 * 1024 + 64L * 1024
    internal data class StagedImport(val file: File, val preview: PortableRestorePrototype.Preview)
    internal data class Digest(val size: Long, val hash: List<Byte>)

    suspend fun stageImport(context: Context, uri: Uri): StagedImport = withContext(Dispatchers.IO) {
        val file = stageCiphertext(context, uri)
        try {
            openStaged(context, file, null)
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }

    /** Copies the selected document into private cache without parsing it. */
    suspend fun stageCiphertext(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { "Invalid document URI" }
        val file = File.createTempFile("portable-import-", ".cardfolio", context.cacheDir)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open backup" }.use { input ->
                FileOutputStream(file).use { output ->
                    transfer(input, output, MAX_ARCHIVE)
                    output.fd.sync()
                }
            }
            file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }

    /**
     * Parses a staged document. Encrypted archives are decrypted to a second private file; the
     * caller owns both files and must delete them. A missing password is reported before any
     * decryption is attempted.
     */
    suspend fun openStaged(context: Context, file: File, password: String?): StagedImport = withContext(Dispatchers.IO) {
        if (!PortableEncryption.isEncrypted(file)) {
            return@withContext StagedImport(file, PortableRestorePrototype.preview(context, file))
        }
        val secret = password ?: throw PortableEncryption.PasswordRequiredException()
        val plain = File.createTempFile("portable-plain-", ".cardfolio", context.cacheDir)
        try {
            PortableEncryption.decrypt(file, plain, secret)
            StagedImport(plain, PortableRestorePrototype.preview(context, plain))
        } catch (failure: Throwable) {
            plain.delete()
            throw failure
        }
    }

    /** Read the document back after closing it; an incomplete provider output is reported, never deleted. */
    suspend fun publish(context: Context, uri: Uri, archive: File) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { "Invalid document URI" }
        requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot check destination" }.use { input ->
            require(input.read() == -1) { "Destination is not empty" }
        }
        val written = archive.inputStream().use { input ->
            requireNotNull(context.contentResolver.openOutputStream(uri, "w")) { "Cannot open destination" }.use { output ->
                transfer(input, output, MAX_ARCHIVE)
            }
        }
        val readBack = requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot verify destination" }.use { input ->
            transfer(input, null, written.size)
        }
        check(written == readBack) { "Destination verification failed" }
    }

    internal suspend fun transfer(input: InputStream, output: OutputStream?, limit: Long): Digest {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32768)
        var size = 0L
        var emptyReads = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) { check(++emptyReads <= 16) { "Document provider made no progress" }; continue }
            emptyReads = 0
            size += count
            require(size <= limit) { "Backup is too large" }
            hash.update(buffer, 0, count)
            output?.write(buffer, 0, count)
        }
        return Digest(size, hash.digest().toList())
    }
}
