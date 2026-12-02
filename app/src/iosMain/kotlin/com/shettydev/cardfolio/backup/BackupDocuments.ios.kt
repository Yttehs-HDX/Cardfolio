package com.shettydev.cardfolio.backup
import kotlinx.cinterop.*
import com.shettydev.cardfolio.closeAfter
import platform.Foundation.*
import platform.darwin.NSObject
import platform.UIKit.*

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.ObjCAction
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUserDomainMask
import okio.BufferedSink
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source
import okio.buffer
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.UIKit.UINavigationController
import platform.UIKit.UITabBarController
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController

@Composable
internal actual fun rememberBackupCreateDocument(onCreated: (String?) -> Unit): (String) -> Unit {
    val latest by rememberUpdatedState(onCreated)
    // The picker keeps a weak delegate; hold a strong reference for the duration of the export.
    val holder = remember { mutableStateOf<IosBackupDocumentDelegate?>(null) }
    return { name ->
        val temporary = NSTemporaryDirectory() + name
        // iOS only exports existing files, so publish an empty placeholder the user can overwrite.
        FileSystem.SYSTEM.sink(temporary.toPath()).close()
        val delegate = IosBackupDocumentDelegate(
            onPicked = { url -> url?.let(IosDocumentAccess::retain); latest(url?.path) },
            onCancel = { latest(null) },
        )
        holder.value = delegate
        val picker = UIDocumentPickerViewController(
            forExportingURLs = listOf(NSURL.fileURLWithPath(temporary)),
            asCopy = true,
        ).apply { this.delegate = delegate }
        NSOperationQueue.mainQueue.addOperationWithBlock {
            topViewController()?.presentViewController(picker, true, null)
        }
    }
}

@Composable
internal actual fun rememberBackupOpenDocument(onOpened: (String?) -> Unit): () -> Unit {
    val latest by rememberUpdatedState(onOpened)
    val delegate = remember {
        IosBackupDocumentDelegate(
            onPicked = { url -> latest(url?.let(::copyDocument)) },
            onCancel = { latest(null) },
        )
    }
    val picker = remember {
        UIDocumentPickerViewController(documentTypes = listOf("public.data"), inMode = UIDocumentPickerMode.UIDocumentPickerModeImport).apply {
            this.delegate = delegate
            allowsMultipleSelection = false
        }
    }
    return {
        NSOperationQueue.mainQueue.addOperationWithBlock {
            topViewController()?.presentViewController(picker, true, null)
        }
    }
}

private class IosBackupDocumentDelegate(
    private val onPicked: (NSURL?) -> Unit,
    private val onCancel: () -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(picker: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
        picker.dismissViewControllerAnimated(true) { onPicked(url) }
    }

    override fun documentPickerWasCancelled(picker: UIDocumentPickerViewController) {
        picker.dismissViewControllerAnimated(true) { onCancel() }
    }
}

private fun copyDocument(url: NSURL): String? = runCatching {
    val path = requireNotNull(url.path)
    val scoped = url.startAccessingSecurityScopedResource()
    try {
        val cache = NSFileManager.defaultManager.URLsForDirectory(NSCachesDirectory, NSUserDomainMask).first() as NSURL
        val target = requireNotNull(cache.URLByAppendingPathComponent("portable-import-${NSProcessInfo.processInfo.globallyUniqueString}.cardfolio"))
        val targetPath = requireNotNull(target.path)
        FileSystem.SYSTEM.source(path.toPath()).buffer().closeAfter { input ->
            FileSystem.SYSTEM.sink(targetPath.toPath()).buffer().closeAfter { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) output.write(buffer, 0, count)
                }
                output.flush()
            }
        }
        targetPath
    } finally {
        if (scoped) url.stopAccessingSecurityScopedResource()
    }
}.getOrNull()

/** Keeps export destinations available while common backup code writes and verifies them. */
internal object IosDocumentAccess {
    private val destinations = mutableMapOf<String, NSURL>()

    fun close() {
        destinations.values.forEach { it.stopAccessingSecurityScopedResource() }
        destinations.clear()
    }

    fun retain(url: NSURL) {
        val path = requireNotNull(url.path)
        destinations[path] = url
        url.startAccessingSecurityScopedResource()
    }

    fun source(path: String): okio.Source? {
        val url = destinations[path] ?: return null
        url.startAccessingSecurityScopedResource()
        val delegate = FileSystem.SYSTEM.source(path.toPath())
        return object : Source by delegate {
            override fun close() {
                try { delegate.close() } finally { url.stopAccessingSecurityScopedResource() }
            }
        }
    }

    fun sink(path: String): BufferedSink? {
        val url = destinations[path] ?: return null
        url.startAccessingSecurityScopedResource()
        val delegate = FileSystem.SYSTEM.sink(path.toPath())
        return object : Sink by delegate {
            override fun close() {
                try { delegate.close() } finally { url.stopAccessingSecurityScopedResource() }
            }
        }.buffer()
    }
}

private fun topViewController(): UIViewController? {
    val window = UIApplication.sharedApplication.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
    var current = window?.rootViewController
    while (current != null) {
        current = current.presentedViewController ?: (current as? UINavigationController)?.visibleViewController
            ?: (current as? UITabBarController)?.selectedViewController
            ?: return current
    }
    return null
}
