package com.cardfolio.app

import android.os.Build
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

class ScopedRestoreTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        check(targetContext.packageName == "com.cardfolio.app.safetycheck" && Build.MODEL == "PJF110") {
            "Scoped restore tests require the designated test application and device"
        }
        check(arguments.getString("class") == "com.cardfolio.app.backup.PortableRestorePrototypeTest") {
            "Only the isolated restore prototype test is allowed"
        }
        super.onCreate(arguments)
    }
}
