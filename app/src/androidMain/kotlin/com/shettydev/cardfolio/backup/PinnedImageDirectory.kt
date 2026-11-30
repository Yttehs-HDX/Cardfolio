package com.shettydev.cardfolio.backup

import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.system.ErrnoException
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest
import okio.BufferedSource
import okio.buffer
import okio.source

/** Pins the checked directory and each opened image while the archive reads it. */
internal class PinnedImageDirectory private constructor(private val directory: ParcelFileDescriptor) : PortableImageDirectory {
    data class Image(val name: String, val stat: StructStat, val sha256: ByteArray)

    private val anchoredPath get() = "/proc/self/fd/${directory.fd}"
    private val stats = mutableMapOf<PortableImageDirectory.Image, StructStat>()

    companion object {
        private val OPEN_FLAGS = OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or OsConstants.O_NOFOLLOW or
            if (Build.VERSION.SDK_INT >= 27) OsConstants.O_CLOEXEC else 0

        fun open(path: File): PinnedImageDirectory {
            val checked = Os.lstat(path.absolutePath)
            require(OsConstants.S_ISDIR(checked.st_mode)) { "Invalid image directory" }
            val raw = Os.open(path.absolutePath, OPEN_FLAGS, 0)
            try {
                val opened = Os.fstat(raw)
                require(opened.st_dev == checked.st_dev && opened.st_ino == checked.st_ino) { "Image directory changed" }
                return PinnedImageDirectory(ParcelFileDescriptor.dup(raw))
            } finally {
                Os.close(raw)
            }
        }
    }

    override fun containsParent(path: String): Boolean {
        val parent = File(path).parentFile ?: return false
        val actual = Os.stat(parent.absolutePath)
        val expected = Os.fstat(directory.fileDescriptor)
        return actual.st_dev == expected.st_dev && actual.st_ino == expected.st_ino
    }

    fun containsParent(path: File): Boolean = containsParent(path.absolutePath)

    fun snapshot(name: String): Image {
        val fd = openRegular(name)
        FileInputStream(fd).use { input ->
            val before = Os.fstat(fd)
            require(before.st_size in 1..PortableContainer.MAX_IMAGE_BYTES) { "Card image size is invalid" }
            val hash = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32768)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) {
                    total += count
                    require(total <= before.st_size && total <= PortableContainer.MAX_IMAGE_BYTES) { "Card image size changed" }
                    hash.update(buffer, 0, count)
                }
            }
            require(total == before.st_size && sameFile(before, Os.fstat(fd))) { "Card image changed during snapshot" }
            return Image(name, before, hash.digest())
        }
    }

    fun open(image: Image): InputStream {
        val fd = openRegular(image.name)
        try {
            require(sameFile(image.stat, Os.fstat(fd))) { "Card image changed before export" }
            val stream = FileInputStream(fd)
            return object : FilterInputStream(stream) {
                private val hash = MessageDigest.getInstance("SHA-256")
                private var closed = false
                override fun read(): Int = stream.read().also { if (it >= 0) hash.update(it.toByte()) }
                override fun read(bytes: ByteArray, offset: Int, length: Int): Int = stream.read(bytes, offset, length).also {
                    if (it > 0) hash.update(bytes, offset, it)
                }
                override fun close() {
                    if (closed) return
                    closed = true
                    try {
                        require(sameFile(image.stat, Os.fstat(fd)) && hash.digest().contentEquals(image.sha256)) { "Card image changed during export" }
                        Os.lseek(fd, 0, OsConstants.SEEK_SET)
                        val current = MessageDigest.getInstance("SHA-256")
                        val buffer = ByteArray(32768)
                        var total = 0L
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            if (count > 0) {
                                total += count
                                require(total <= image.stat.st_size) { "Card image size changed" }
                                current.update(buffer, 0, count)
                            }
                        }
                        require(total == image.stat.st_size && sameFile(image.stat, Os.fstat(fd)) && current.digest().contentEquals(image.sha256)) { "Card image changed during export" }
                    } finally {
                        super.close()
                    }
                }
            }
        } catch (failure: Throwable) {
            Os.close(fd)
            throw failure
        }
    }

    override fun capture(name: String): PortableImageDirectory.Image {
        val image = snapshot(name)
        return PortableImageDirectory.Image(name, image.stat.st_size, image.sha256).also { stats[it] = image.stat }
    }

    override fun openSource(image: PortableImageDirectory.Image): BufferedSource {
        val stat = requireNotNull(stats[image]) { "Unknown image snapshot" }
        return open(Image(image.name, stat, image.sha256)).source().buffer()
    }

    private fun openRegular(name: String): FileDescriptor {
        require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name)
        val fd = try {
            Os.open("$anchoredPath/$name", OPEN_FLAGS, 0)
        } catch (failure: ErrnoException) {
            throw IllegalArgumentException("Cannot open card image", failure)
        }
        try {
            val stat = Os.fstat(fd)
            require(OsConstants.S_ISREG(stat.st_mode) && stat.st_nlink == 1L) { "Invalid card image" }
            return fd
        } catch (failure: Throwable) {
            Os.close(fd)
            throw failure
        }
    }

    private fun sameFile(first: StructStat, second: StructStat): Boolean {
        if (first.st_dev != second.st_dev || first.st_ino != second.st_ino ||
            first.st_size != second.st_size || first.st_nlink != second.st_nlink
        ) return false
        return if (Build.VERSION.SDK_INT >= 27) {
            first.st_mtim.tv_sec == second.st_mtim.tv_sec && first.st_mtim.tv_nsec == second.st_mtim.tv_nsec &&
                first.st_ctim.tv_sec == second.st_ctim.tv_sec && first.st_ctim.tv_nsec == second.st_ctim.tv_nsec
        } else {
            first.st_mtime == second.st_mtime && first.st_ctime == second.st_ctime
        }
    }

    override fun close() = directory.close()
}
