package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/** Swift entry point retained by iosApp.swift. */
fun MainViewController(): UIViewController {
    val owner = IosViewModelStoreOwner()
    val appScope = createAppScope()
    return ComposeUIViewController {
        DisposableEffect(owner) {
            onDispose {
                owner.viewModelStore.clear()
                appScope.close()
            }
        }
        CardfolioApp(appScope, viewModelStoreOwner = owner)
    }
}

// A Kotlin class cannot extend UIViewController and implement a Kotlin interface
// in the same declaration, so the store owner stays a plain Kotlin object.
private class IosViewModelStoreOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}
