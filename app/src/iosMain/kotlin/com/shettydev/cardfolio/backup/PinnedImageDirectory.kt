package com.shettydev.cardfolio.backup
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import com.shettydev.cardfolio.backup.PortableContainer.MAX_IMAGE_BYTES
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import platform.posix.O_CLOEXEC
import platform.posix.O_DIRECTORY
import platform.posix.O_NOFOLLOW
import platform.posix.O_RDONLY
import platform.posix.SEEK_SET
import platform.posix.stat
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.S_IFDIR
import platform.posix.close
import platform.posix.fstat
import platform.posix.lseek
import platform.posix.open
import platform.posix.openat
import platform.posix.read
import platform.Foundation.NSURL


private data class FileIdentity(
    val device: Int,
    val inode: ULong,
    val size: Long,
    val links: Int,
    val isRegular: Boolean,
    val isDirectory: Boolean,
    val modifiedSeconds: Long,
    val modifiedNanos: Long,
    val changedSeconds: Long,
    val changedNanos: Long,
)

/** Pins an iOS directory descriptor and verifies image identity and bytes through close. */
internal class IosPinnedImageDirectory private constructor(private var directoryFd: Int) : PortableImageDirectory {
    private val snapshots = mutableMapOf<PortableImageDirectory.Image, FileIdentity>()
    private var scopedUrl: NSURL? = null

    override fun containsParent(path: String): Boolean {
        val parent = path.substringBeforeLast('/', "")
        if (parent.isEmpty()) return false
        val actual = runCatching { identity(parent) }.getOrNull() ?: return false
        val expected = runCatching { identityFd(directoryFd) }.getOrNull() ?: return false
        return actual.device == expected.device && actual.inode == expected.inode
    }

    override fun capture(name: String): PortableImageDirectory.Image {
        val fd = openRegular(name)
        val before = identityFd(fd)
        val hash = PortableCrypto.newSha256()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        try {
            check(before.size in 1..MAX_IMAGE_BYTES) { "Card image size is invalid" }
            while (true) {
                val count = buffer.usePinned { read(fd, it.addressOf(0), buffer.size.toULong()) }
                check(count >= 0) { "Cannot read card image" }
                if (count == 0L) break
                total += count
                check(total <= before.size && total <= MAX_IMAGE_BYTES) { "Card image changed during snapshot" }
                hash.update(buffer, 0, count.toInt())
            }
            check(total == before.size && identityFd(fd) == before) { "Card image changed during snapshot" }
            return PortableImageDirectory.Image(name, total, hash.digest()).also { snapshots[it] = before }
        } finally {
            close(fd)
        }
    }

    override fun openSource(image: PortableImageDirectory.Image): BufferedSource {
        val expected = requireNotNull(snapshots[image]) { "Unknown image snapshot" }
        val fd = openRegular(image.name)
        try {
            check(identityFd(fd) == expected) { "Card image changed before export" }
            return FdSource(fd, expected, image.sha256).buffer()
        } catch (failure: Throwable) {
            close(fd)
            throw failure
        }
    }

    override fun close() {
        val fd = directoryFd
        directoryFd = -1
        if (fd >= 0) close(fd)
        scopedUrl?.stopAccessingSecurityScopedResource()
        scopedUrl = null
    }

    private fun openRegular(name: String): Int {
        validateName(name)
        val fd = openat(directoryFd, name, O_RDONLY or O_NOFOLLOW or O_CLOEXEC, 0)
        check(fd >= 0) { "Cannot open card image" }
        try {
            val identity = identityFd(fd)
            check(identity.isRegular && identity.links == 1) { "Invalid card image" }

            return fd
        } catch (failure: Throwable) {
            close(fd)
            throw failure
        }
    }

    private fun identityFd(fd: Int): FileIdentity = memScoped {
        val value = alloc<platform.posix.stat>()
        check(fstat(fd, value.ptr) == 0)
        value.toIdentity()
    }

    private fun identity(path: String): FileIdentity = memScoped {
        val value = alloc<platform.posix.stat>()
        check(stat(path, value.ptr) == 0)
        value.toIdentity()
    }

    private fun validateName(name: String) {
        require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name)
    }

    companion object {
        fun open(path: String): IosPinnedImageDirectory {
            val url = NSURL.fileURLWithPath(path)
            val scoped = url.startAccessingSecurityScopedResource()
            try {
                val fd = open(path, O_RDONLY or O_DIRECTORY or O_NOFOLLOW or O_CLOEXEC, 0)
                check(fd >= 0) { "Cannot open image directory" }
                try {
                    val identity = memScoped {
                        val value = alloc<platform.posix.stat>()
                        check(fstat(fd, value.ptr) == 0)
                        value.toIdentity()
                    }
                    check(identity.isDirectory)
                    return IosPinnedImageDirectory(fd).also { if (scoped) it.scopedUrl = url }
                } catch (failure: Throwable) {
                    close(fd)
                    throw failure
                }
            } catch (failure: Throwable) {
                if (scoped) url.stopAccessingSecurityScopedResource()
                throw failure
            }
        }
    }
}

private fun platform.posix.stat.toIdentity(): FileIdentity = FileIdentity(
    device = st_dev.toInt(),

    inode = st_ino,
    size = st_size,
    links = st_nlink.toInt(),
    isRegular = (st_mode.toInt() and S_IFMT) == S_IFREG,
    isDirectory = (st_mode.toInt() and S_IFMT) == S_IFDIR,
    modifiedSeconds = st_mtimespec.tv_sec,
    modifiedNanos = st_mtimespec.tv_nsec,
    changedSeconds = st_ctimespec.tv_sec,
    changedNanos = st_ctimespec.tv_nsec,
)

private class FdSource(
    private val fd: Int,
    private val expected: FileIdentity,
    private val expectedHash: ByteArray,
) : Source {
    private val input = ByteArray(32 * 1024)
    private val hash = PortableCrypto.newSha256()
    private var closed = false

    override fun read(sink: Buffer, byteCount: Long): Long {
        check(!closed)
        require(byteCount > 0)
        val count = input.usePinned { read(fd, it.addressOf(0), minOf(byteCount, input.size.toLong()).toULong()) }
        check(count >= 0) { "Cannot read card image" }
        if (count == 0L) return -1
        hash.update(input, 0, count.toInt())
        sink.write(input, 0, count.toInt())
        return count
    }

    override fun timeout(): Timeout = Timeout.NONE

    override fun close() {
        if (closed) return
        closed = true
        try {
            check(hash.digest().contentEquals(expectedHash)) { "Card image changed during export" }
            lseek(fd, 0, SEEK_SET)
            val current = PortableCrypto.newSha256()
            var total = 0L
            while (true) {
                val count = input.usePinned { read(fd, it.addressOf(0), input.size.toULong()) }
                check(count >= 0) { "Cannot verify card image" }
                if (count == 0L) break
                total += count
                check(total <= expected.size) { "Card image size changed" }
                current.update(input, 0, count.toInt())
            }
            val actual = memScoped {
                val value = alloc<platform.posix.stat>()
                check(fstat(fd, value.ptr) == 0)
                value.toIdentity()
            }
            check(actual == expected) { "Card image changed during export" }

            check(total == expected.size && current.digest().contentEquals(expectedHash)) { "Card image changed during export" }
        } finally {
            close(fd)
        }
    }
}
