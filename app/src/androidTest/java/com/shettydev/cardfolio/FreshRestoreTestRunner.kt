package com.shettydev.cardfolio

import android.os.Build
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

/** Restricts instrumentation to a separate application identity and designated test classes. */
class FreshRestoreTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        check(targetContext.packageName == "com.shettydev.cardfolio.restorecheck" && Build.MODEL == "PJF110") {
            "Fresh restore tests require the designated isolated application and device"
        }
        check(arguments.getString("class") in setOf(
            "com.shettydev.cardfolio.SandboxRestoreMigrationTest",
            "com.shettydev.cardfolio.backup.PinnedRegularFileTest",
            "com.shettydev.cardfolio.backup.SandboxInPlaceRecoveryTest"
        )) { "Only designated restore tests are allowed" }
        TestLocale.forceChinese(targetContext)
        super.onCreate(arguments)
    }
}
