package com.shettydev.cardfolio.backup

import com.shettydev.cardfolio.Platform
import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.system.ErrnoException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinnedImageDirectoryTest {
    private fun directory(): File {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val root = File(context.cacheDir, "pinned-image-test-${UUID.randomUUID()}")
        check(root.mkdir())
        return File(root, "images").apply { check(mkdir()) }
    }

    private fun writeNew(file: File, text: String) {
        check(file.createNewFile())
        file.writeText(text)
    }

    @Test fun checkedDirectoryRemainsPinnedWhenItsPathIsReplaced() {
        val directory = directory()
        val original = File(directory, "face")
        writeNew(original, "original")
        requireNotNull(Platform.openPinnedImageDirectory(directory.absolutePath)).use { pinned ->
            val image = pinned.capture("face")
            assertTrue(directory.renameTo(File(directory.parentFile, "moved")))
            check(directory.mkdir())
            val replacement = File(directory, "face")
            writeNew(replacement, "replacement")
            assertFalse(pinned.containsParent(replacement.absolutePath))
            assertEquals("original", pinned.openSource(image).use { it.readUtf8() })
        }
    }

    @Test fun replacingAnImageOrUsingASymlinkIsRejected() {
        val directory = directory()
        val original = File(directory, "face")
        writeNew(original, "original")
        requireNotNull(Platform.openPinnedImageDirectory(directory.absolutePath)).use { pinned ->
            val image = pinned.capture("face")
            val other = File(directory, "other")
            writeNew(other, "replacement")
            assertTrue(original.renameTo(File(directory, "old")))
            assertTrue(other.renameTo(original))
            try { pinned.openSource(image).close(); fail("Replaced image accepted") } catch (_: IllegalArgumentException) { }
            val link = File(directory, "link")
            Os.symlink(original.absolutePath, link.absolutePath)
            try { pinned.capture("link"); fail("Symlink accepted") } catch (_: Exception) { }
            val pipe = File(directory, "pipe")
            Os.mkfifo(pipe.absolutePath, 384)
            try { pinned.capture("pipe"); fail("FIFO accepted") } catch (_: Exception) { }
            val linkTarget = File(directory, "hardlink-target")
            writeNew(linkTarget, "synthetic")
            val linked = try { Os.link(linkTarget.absolutePath, File(directory, "hardlink").absolutePath); true }
            catch (failure: ErrnoException) {
                if (failure.errno != OsConstants.EACCES && failure.errno != OsConstants.EPERM) throw failure
                false
            }
            if (linked) {
                try { pinned.capture("hardlink-target"); fail("Hard link accepted") } catch (_: IllegalArgumentException) { }
            }
            try { pinned.capture("../face"); fail("Traversal accepted") } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun mutationWhileStreamingIsRejected() {
        val directory = directory()
        val file = File(directory, "face")
        writeNew(file, "original")
        requireNotNull(Platform.openPinnedImageDirectory(directory.absolutePath)).use { pinned ->
            val image = pinned.capture("face")
            val stream = pinned.openSource(image)
            assertEquals("original", stream.readByteArray().decodeToString())
            file.writeText("modified")
            try { stream.close(); fail("Changed image accepted") } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun sameSizeMutationOfUnreadBytesIsRejected() {
        val directory = directory()
        val file = File(directory, "face")
        val mutationOffset = 32 * 1024
        writeNew(file, "original" + "x".repeat(mutationOffset))
        requireNotNull(Platform.openPinnedImageDirectory(directory.absolutePath)).use { pinned ->
            val image = pinned.capture("face")
            val stream = pinned.openSource(image)
            val prefix = ByteArray(4)
            assertEquals(4, stream.read(prefix))
            RandomAccessFile(file, "rw").use { it.seek(mutationOffset.toLong()); it.write("MUT!".toByteArray()) }
            val suffix = stream.readByteArray().decodeToString()
            assertTrue(suffix.contains("MUT!"))
            try { stream.close(); fail("Changed image accepted") } catch (_: IllegalArgumentException) { }
        }
    }
}
