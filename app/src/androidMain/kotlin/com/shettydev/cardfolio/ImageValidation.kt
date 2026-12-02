package com.shettydev.cardfolio

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32

internal object AndroidImageValidation {
    fun validate(path: String): Boolean = runCatching<Boolean> {
        val file = File(path)
        validateEnvelope(file)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) validateWithImageDecoder(file) else validateWithBitmapFactory(file)
        true
    }.getOrDefault(false)

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun validateWithImageDecoder(file: File) {
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(width in 1..32768 && height in 1..32768)
            var sample = 1
            while ((width.toLong() / sample) * (height.toLong() / sample) > 2_000_000L) sample *= 2
            decoder.setTargetSampleSize(sample)
            decoder.setOnPartialImageListener { false }
        }
        decoded.recycle()
    }

    private fun validateWithBitmapFactory(file: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width in 1..32768 && height in 1..32768)
        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > 2_000_000L) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Incomplete image")
        decoded.recycle()
    }

    private fun validateEnvelope(file: File) {
        val header = ByteArray(12)
        DataInputStream(file.inputStream().buffered()).use { input ->
            val count = input.read(header)
            require(count >= 2)
            when {
                header[0] == 0x89.toByte() && header[1] == 0x50.toByte() -> validatePng(file)
                header[0] == 0xff.toByte() && header[1] == 0xd8.toByte() -> {
                    require(file.length() >= 4)
                    file.inputStream().use { input ->
                        input.skip(file.length() - 2)
                        require(input.read() == 0xff && input.read() == 0xd9)
                    }
                }
                count >= 12 && header.copyOfRange(0, 4).decodeToString() == "RIFF" &&
                    header.copyOfRange(8, 12).decodeToString() == "WEBP" -> {
                    val declared = (header[4].toLong() and 0xff) or ((header[5].toLong() and 0xff) shl 8) or
                        ((header[6].toLong() and 0xff) shl 16) or ((header[7].toLong() and 0xff) shl 24)
                    require(declared >= 4 && declared + 8 == file.length())
                }
                else -> throw IOException("Unsupported image envelope")
            }
        }
    }

    private fun validatePng(file: File) {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val signature = ByteArray(8)
            input.readFully(signature)
            require(signature.contentEquals(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)))
            var first = true
            var imageData = false
            val buffer = ByteArray(32768)
            while (true) {
                val length = input.readInt().toLong() and 0xffffffffL
                require(length <= file.length())
                val type = ByteArray(4)
                input.readFully(type)
                val name = String(type, StandardCharsets.US_ASCII)
                require(type.all { (it.toInt() and 255) in 65..90 || (it.toInt() and 255) in 97..122 })
                if (first) require(name == "IHDR" && length == 13L)
                first = false
                val crc = CRC32().apply { update(type) }
                var remaining = length
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (count < 0) throw IOException("Incomplete PNG chunk")
                    if (count == 0) continue
                    crc.update(buffer, 0, count)
                    remaining -= count
                }
                require((input.readInt().toLong() and 0xffffffffL) == crc.value)
                if (name == "IDAT") imageData = true
                if (name == "IEND") {
                    require(length == 0L && imageData && input.read() == -1)
                    return
                }
            }
        }
    }
}
