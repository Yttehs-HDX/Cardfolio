package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSBundle
import platform.UIKit.UIViewController
import platform.UIKit.translatesAutoresizingMaskIntoConstraints

/** Swift entry point retained by iosApp.swift. */
fun MainViewController(): UIViewController = IosMainViewController()

/** Retained iOS shell that supplies one ViewModelStore to the shared Compose app. */
internal class IosMainViewController : UIViewController(nibName = null, bundle = NSBundle.mainBundle), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    private val appScope by lazy(::createAppScope)
    private val composeController by lazy {
        ComposeUIViewController {
            CardfolioApp(appScope, viewModelStoreOwner = this@IosMainViewController)
        }
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        addChildViewController(composeController)
        view.addSubview(composeController.view)
        composeController.view.translatesAutoresizingMaskIntoConstraints = false
        view.topAnchor.constraintEqualToAnchor(composeController.view.topAnchor).active = true
        view.bottomAnchor.constraintEqualToAnchor(composeController.view.bottomAnchor).active = true
        view.leadingAnchor.constraintEqualToAnchor(composeController.view.leadingAnchor).active = true
        view.trailingAnchor.constraintEqualToAnchor(composeController.view.trailingAnchor).active = true
        composeController.didMoveToParentViewController(this)
    }
}
