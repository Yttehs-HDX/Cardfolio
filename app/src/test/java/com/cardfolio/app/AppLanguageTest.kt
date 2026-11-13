package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test fun storageValuesAreStable() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("system"))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromStorage("zh-CN"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromStorage("zh-Hant"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromStorage("en"))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromStorage("ja"))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromStorage("ko"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromStorage("es"))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromStorage("fr"))
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromStorage("de"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("it"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage(null))
    }

    @Test fun platformTagsMapToSupportedLanguages() {
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromTag("zh-TW"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromTag("zh-HK"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromTag("zh-Hant"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromTag("ja-JP"))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromTag("ko-KR"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromTag("es-419"))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromTag("fr-CA"))
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromTag("de-AT"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("it-IT"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
    }

    @Test fun languageAutonymsAreDeclared() {
        assertEquals(R.string.language_system, AppLanguage.SYSTEM.labelRes)
        assertEquals(R.string.language_english, AppLanguage.ENGLISH.labelRes)
        assertEquals(R.string.language_chinese, AppLanguage.SIMPLIFIED_CHINESE.labelRes)
        assertEquals(R.string.language_traditional_chinese, AppLanguage.TRADITIONAL_CHINESE.labelRes)
        assertEquals(R.string.language_japanese, AppLanguage.JAPANESE.labelRes)
        assertEquals(R.string.language_korean, AppLanguage.KOREAN.labelRes)
        assertEquals(R.string.language_spanish, AppLanguage.SPANISH.labelRes)
        assertEquals(R.string.language_french, AppLanguage.FRENCH.labelRes)
        assertEquals(R.string.language_german, AppLanguage.GERMAN.labelRes)
    }
}
