package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlin.math.max
import kotlin.math.roundToInt
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextClearRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.*
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIRectFill

internal object IosImageCodec {
    fun decode(path: String, maxSide: Int): DecodedImage? {
        if (maxSide <= 0) return null
        val url = fileUrl(path)
        val data = NSData.dataWithContentsOfURL(url) ?: return null
        val image = UIImage(data) ?: return null
        val sourceWidth = (image.size.useContents { width } * image.scale).roundToInt()
        val sourceHeight = (image.size.useContents { height } * image.scale).roundToInt()
        if (sourceWidth <= 0 || sourceHeight <= 0) return null
        val longest = max(sourceWidth, sourceHeight)
        val scale = minOf(1f, maxSide.toFloat() / longest)
        val width = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (sourceHeight * scale).roundToInt().coerceAtLeast(1)
        return pixels(width, height) { context ->
            UIGraphicsPushContext(context)
            try {
                image.drawInRect(CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
            } finally {
                UIGraphicsPopContext()
            }
        }
    }

    fun encode(image: DecodedImage, path: String, quality: Int): Boolean {
        if (image.width <= 0 || image.height <= 0 || image.argb.size != image.width * image.height) return false
        return try {
            val parent = (NSURL.fileURLWithPath(path).URLByDeletingLastPathComponent?.path)
            if (parent != null) {
                check(NSFileManager.defaultManager.createDirectoryAtPath(parent, true, null, null))
            }
            val rendered = image.argb.usePinned { pinned ->
                val colorSpace = requireNotNull(CGColorSpaceCreateDeviceRGB())
                try {
                    val context = requireNotNull(
                        CGBitmapContextCreate(
                            pinned.addressOf(0),
                            image.width.toULong(),
                            image.height.toULong(),
                            8u,
                            (image.width * 4).toULong(),
                            colorSpace,
                            kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value,
                        ),
                    )
                    try {
                        val cgImage = requireNotNull(CGBitmapContextCreateImage(context))
                        try {
                            UIImage.imageWithCGImage(cgImage)
                        } finally {
                            CGImageRelease(cgImage)
                        }
                    } finally {
                        CGContextRelease(context)
                    }
                } finally {
                    CGColorSpaceRelease(colorSpace)
                }
            }
            val png = path.substringAfterLast('.', "").equals("png", ignoreCase = true)
            val data = if (png) {
                UIImagePNGRepresentation(rendered)
            } else {
                UIImageJPEGRepresentation(rendered, quality.coerceIn(0, 100) / 100.0)
            }
            requireNotNull(data) { "UIImage encoding failed" }
            check(data.writeToFile(path, true)) { "Cannot write encoded image" }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun renderAccountCard(name: String, width: Int, height: Int): DecodedImage? {
        if (width <= 0 || height <= 0) return null
        return pixels(width, height) { context ->
            UIGraphicsPushContext(context)
            try {
                UIColor.colorWithRed(36.0 / 255.0, 48.0 / 255.0, 83.0 / 255.0, 1.0).setFill()
                UIRectFill(CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
                val attributes = mapOf<Any?, Any?>(
                    NSFontAttributeName to UIFont.systemFontOfSize((width * 52f / 960f).toDouble()),
                    NSForegroundColorAttributeName to UIColor.whiteColor,

                )
                NSString.create(string = name.take(24)).drawAtPoint(

                    CGPointMake((width * 56f / 960f).toDouble(), (height * 115f / 605f).toDouble()),
                    attributes,
                )
                val accountAttributes = mapOf<Any?, Any?>(
                    NSFontAttributeName to UIFont.systemFontOfSize((width * 25f / 960f).toDouble()),
                    NSForegroundColorAttributeName to UIColor.whiteColor,

                )
                NSString.create(string = "ACCOUNT").drawAtPoint(
                    CGPointMake((width * 56f / 960f).toDouble(), (height * 530f / 605f).toDouble()),
                    accountAttributes,
                )
            } finally {
                UIGraphicsPopContext()
            }
        }
    }

    private fun pixels(width: Int, height: Int, draw: (platform.CoreGraphics.CGContextRef?) -> Unit): DecodedImage? {
        val argb = IntArray(width * height)
        return try {
            argb.usePinned { pinned ->
                val colorSpace = requireNotNull(CGColorSpaceCreateDeviceRGB())
                try {
                    val context = requireNotNull(
                        CGBitmapContextCreate(
                            pinned.addressOf(0),
                            width.toULong(),
                            height.toULong(),
                            8u,
                            (width * 4).toULong(),
                            colorSpace,
                            kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value,
                        ),
                    )
                    try {
                        CGContextClearRect(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
                        draw(context)
                    } finally {
                        CGContextRelease(context)
                    }
                } finally {
                    CGColorSpaceRelease(colorSpace)
                }
            }
            DecodedImage(width, height, argb)
        } catch (_: Exception) {
            null
        }
    }

    private fun fileUrl(path: String): NSURL =
        if (path.startsWith("file://") || path.contains("://")) NSURL(string = path) else NSURL.fileURLWithPath(path)
}
