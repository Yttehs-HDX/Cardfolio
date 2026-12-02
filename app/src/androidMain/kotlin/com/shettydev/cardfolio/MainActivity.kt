package com.shettydev.cardfolio

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val current = currentAppLanguage()
            if (LanguagePreference.read(this) != current.storageValue) LanguagePreference.write(this, current)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appScope = createAppScope()
        setContent {
            val scope = remember { appScope }
            CardfolioApp(scope, wheelFrameRateCap = BuildConfig.WHEEL_FRAME_RATE_CAP)
        }
    }
}
