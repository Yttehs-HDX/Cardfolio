package com.cardfolio.app

import android.os.Build
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

/** Restricts instrumentation to a separate application identity and designated test classes. */
class FreshRestoreTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        check(targetContext.packageName == "com.cardfolio.app.restorecheck" && Build.MODEL == "PJF110") {
            "Fresh restore tests require the designated isolated application and device"
        }
        check(arguments.getString("class") in setOf(
            "com.cardfolio.app.SandboxRestoreMigrationTest",
            "com.cardfolio.app.backup.PinnedRegularFileTest",
            "com.cardfolio.app.backup.SandboxInPlaceRecoveryTest"
        )) { "Only designated restore tests are allowed" }
        TestLocale.forceChinese(targetContext)
        super.onCreate(arguments)
    }
}
