package com.cardfolio.app

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList

/**
 * Instrumented UI tests still assert the original Simplified Chinese copy. Force the sandbox
 * application to Chinese so locale support does not make wording assertions depend on the
 * emulator's system language. Production preferences and data are untouched.
 */
internal object TestLocale {
    fun forceChinese(context: Context) {
        context.getSharedPreferences("language", Context.MODE_PRIVATE).edit()
            .putString("app_language", AppLanguage.SIMPLIFIED_CHINESE.storageValue)
            .commit()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)
                ?.applicationLocales = LocaleList.forLanguageTags("zh-CN")
        }
    }
}
