package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test fun storageValuesAreStable() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("system"))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromStorage("zh-CN"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromStorage("en"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("fr"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage(null))
    }

    @Test fun platformTagsMapToSupportedLanguages() {
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromTag("zh-TW"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
    }

    @Test fun languageAutonymsAreDeclared() {
        assertEquals(R.string.language_system, AppLanguage.SYSTEM.labelRes)
        assertEquals(R.string.language_chinese, AppLanguage.SIMPLIFIED_CHINESE.labelRes)
        assertEquals(R.string.language_english, AppLanguage.ENGLISH.labelRes)
    }
}
