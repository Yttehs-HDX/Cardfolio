package com.cardfolio.app

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

class SandboxTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        check(targetContext.packageName == "com.cardfolio.app.sandbox") {
            "Instrumented tests require the sandbox application"
        }
        super.onCreate(arguments)
    }
}
