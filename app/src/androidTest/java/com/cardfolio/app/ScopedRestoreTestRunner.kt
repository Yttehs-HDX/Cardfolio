package com.cardfolio.app

import android.os.Build
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

class ScopedRestoreTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        check(targetContext.packageName == "com.cardfolio.app.safetycheck" && Build.MODEL == "PJF110") {
            "Scoped restore tests require the designated test application and device"
        }
        check(arguments.getString("class") in setOf(
            "com.cardfolio.app.backup.PortableRestorePrototypeTest",
            "com.cardfolio.app.backup.PortableSnapshotExporterTest",
            "com.cardfolio.app.backup.BackupScreenUiTest",
            "com.cardfolio.app.backup.BackupPickerDeviceTest",
            "com.cardfolio.app.backup.PinnedImageDirectoryTest",
            "com.cardfolio.app.backup.BackupTransferDeviceTest",
            "com.cardfolio.app.wealthfolio.RemoteCredentialCancellationTest",
            "com.cardfolio.app.wealthfolio.RemoteCredentialDeletionTest",
            "com.cardfolio.app.ImageSafetyTest",
            "com.cardfolio.app.AppStorageTest",
            "com.cardfolio.app.ImageEditorConcurrencyTest",
            "com.cardfolio.app.WalletTouchRefinementTest",
            "com.cardfolio.app.WalletGestureTest",
            "com.cardfolio.app.WalletTopBarTest",
            "com.cardfolio.app.CardEditorBackTest",
            "com.cardfolio.app.CardAccessibilityTest",
            "com.cardfolio.app.WalletCarouselInteractionTest",
            "com.cardfolio.app.ReducedMotionInteractionTest",
            "com.cardfolio.app.WalletPendingReorderTest",
            "com.cardfolio.app.CardDetailNavigationTest",
            "com.cardfolio.app.CardDetailNoMotionTest",
            "com.cardfolio.app.WalletSettingsNavigationTest",
            "com.cardfolio.app.WalletLayoutSwitcherTest"
        )) {
            "Only the designated isolated test classes are allowed"
        }
        TestLocale.forceChinese(targetContext)
        super.onCreate(arguments)
    }
}
