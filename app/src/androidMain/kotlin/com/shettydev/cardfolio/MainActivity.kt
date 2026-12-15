package com.shettydev.cardfolio

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

internal class AppScopeViewModel : ViewModel() {
    val scope = createAppScope()

    override fun onCleared() = scope.close()
}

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
        val scope = ViewModelProvider(this)[AppScopeViewModel::class.java].scope
        setContent {
            CardfolioApp(scope, wheelFrameRateCap = BuildConfig.WHEEL_FRAME_RATE_CAP)
        }
    }
}
