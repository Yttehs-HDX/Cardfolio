package com.shettydev.cardfolio

import android.os.Build
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

class ScopedRestoreTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        check(targetContext.packageName == "com.shettydev.cardfolio.safetycheck" && Build.MODEL == "PJF110") {
            "Scoped restore tests require the designated test application and device"
        }
        check(arguments.getString("class") in setOf(
            "com.shettydev.cardfolio.backup.PortableRestorePrototypeTest",
            "com.shettydev.cardfolio.backup.PortableSnapshotExporterTest",
            "com.shettydev.cardfolio.backup.BackupScreenUiTest",
            "com.shettydev.cardfolio.backup.BackupPickerDeviceTest",
            "com.shettydev.cardfolio.backup.PinnedImageDirectoryTest",
            "com.shettydev.cardfolio.backup.BackupTransferDeviceTest",
            "com.shettydev.cardfolio.wealthfolio.RemoteCredentialCancellationTest",
            "com.shettydev.cardfolio.wealthfolio.RemoteCredentialDeletionTest",
            "com.shettydev.cardfolio.ImageSafetyTest",
            "com.shettydev.cardfolio.AppStorageTest",
            "com.shettydev.cardfolio.ImageEditorConcurrencyTest",
            "com.shettydev.cardfolio.WalletTouchRefinementTest",
            "com.shettydev.cardfolio.WalletGestureTest",
            "com.shettydev.cardfolio.WalletTopBarTest",
            "com.shettydev.cardfolio.CardEditorBackTest",
            "com.shettydev.cardfolio.CardAccessibilityTest",
            "com.shettydev.cardfolio.WalletCarouselInteractionTest",
            "com.shettydev.cardfolio.ReducedMotionInteractionTest",
            "com.shettydev.cardfolio.WalletPendingReorderTest",
            "com.shettydev.cardfolio.CardDetailNavigationTest",
            "com.shettydev.cardfolio.CardDetailNoMotionTest",
            "com.shettydev.cardfolio.WalletSettingsNavigationTest",
            "com.shettydev.cardfolio.WalletLayoutSwitcherTest"
        )) {
            "Only the designated isolated test classes are allowed"
        }
        TestLocale.forceChinese(targetContext)
        super.onCreate(arguments)
    }
}
