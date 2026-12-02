package com.shettydev.cardfolio.backup
import com.shettydev.cardfolio.closeAfter

import com.shettydev.cardfolio.AppScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.BufferedSource
import okio.Path
import okio.use

/** Document transfer never deletes or replaces a document other than the destination chosen by the user. */
internal object PortableArchiveTransfer {
    private const val MAX_ARCHIVE = 600L * 1024 * 1024 + 64L * 1024

    data class StagedImport(val file: Path, val preview: PortableRestorePrototype.Preview)
    data class Digest(val size: Long, val hash: List<Byte>)

    suspend fun stageImport(scope: AppScope, uri: String): StagedImport = withContext(Dispatchers.Default) {
        val file = stageCiphertext(scope, uri)
        try {
            openStaged(scope, file, null)
        } catch (failure: Throwable) {
            PortableFiles.delete(file)
            throw failure
        }
    }

    /** Copies the selected document into private cache without parsing it. */
    suspend fun stageCiphertext(scope: AppScope, uri: String): Path = withContext(Dispatchers.Default) {
        require(uri.isNotBlank()) { "Invalid document URI" }
        val file = PortableFiles.tempFile(scope.platform, "portable-import-", ".cardfolio")
        try {
            val input = requireNotNull(scope.platform.openInput(uri)) { "Cannot open backup" }
            input.closeAfter { source ->
                PortableFiles.sink(file).closeAfter { output ->
                    transfer(scope, source, output, MAX_ARCHIVE)
                    output.flush()
                    scope.platform.syncFile(file.toString())
                }
            }
            file
        } catch (failure: Throwable) {
            PortableFiles.delete(file)
            throw failure
        }
    }

    /** Encrypted archives are decrypted to a second private file owned by the caller. */
    suspend fun openStaged(scope: AppScope, file: Path, password: String?): StagedImport = withContext(Dispatchers.Default) {
        if (!PortableEncryption.isEncrypted(file)) {
            return@withContext StagedImport(file, PortableRestorePrototype.preview(scope, file))
        }
        val secret = password ?: throw PortableEncryption.PasswordRequiredException()
        val plain = PortableFiles.tempFile(scope.platform, "portable-plain-", ".cardfolio")
        try {
            PortableEncryption.decrypt(scope.platform, file, plain, secret)
            StagedImport(plain, PortableRestorePrototype.preview(scope, plain))
        } catch (failure: Throwable) {
            PortableFiles.delete(plain)
            throw failure
        }
    }

    /** Reads the destination back after closing it. An incomplete provider output fails without deleting it. */
    suspend fun publish(scope: AppScope, uri: String, archive: Path) = withContext(Dispatchers.Default) {
        require(uri.isNotBlank()) { "Invalid document URI" }
        requireNotNull(scope.platform.openInput(uri)) { "Cannot check destination" }.closeAfter { input ->
            require(input.exhausted()) { "Destination is not empty" }
        }
        val written = PortableFiles.source(archive).closeAfter { input ->
            requireNotNull(scope.platform.openOutput(uri)) { "Cannot open destination" }.closeAfter { output ->
                transfer(scope, input, output, MAX_ARCHIVE)
            }
        }
        val readBack = requireNotNull(scope.platform.openInput(uri)) { "Cannot verify destination" }.closeAfter { input ->
            transfer(scope, input, null, written.size)
        }
        check(written == readBack) { "Destination verification failed" }
    }

    internal suspend fun transfer(scope: AppScope, input: BufferedSource, output: BufferedSink?, limit: Long): Digest {
        val hash = scope.platform.newSha256()
        val buffer = ByteArray(32768)
        var size = 0L
        var emptyReads = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                check(++emptyReads <= 16) { "Document provider made no progress" }
                continue
            }
            emptyReads = 0
            size += count
            require(size <= limit) { "Backup is too large" }
            hash.update(buffer, 0, count)
            output?.write(buffer, 0, count)
        }
        return Digest(size, hash.digest().toList())
    }
}
