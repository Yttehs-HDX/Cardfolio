package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test fun storageValuesAreStable() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("system"))
        assertEquals(AppLanguage.ENGLISH_US, AppLanguage.fromStorage("en-US"))
        assertEquals(AppLanguage.ENGLISH_UK, AppLanguage.fromStorage("en-GB"))
        assertEquals(AppLanguage.ENGLISH_AUSTRALIA, AppLanguage.fromStorage("en-AU"))
        assertEquals(AppLanguage.CHINESE_CN, AppLanguage.fromStorage("zh-CN"))
        assertEquals(AppLanguage.CHINESE_SG, AppLanguage.fromStorage("zh-SG"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_TAIWAN, AppLanguage.fromStorage("zh-TW"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_HONG_KONG, AppLanguage.fromStorage("zh-HK"))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromStorage("ja"))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromStorage("ko"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromStorage("es"))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromStorage("fr"))
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromStorage("de"))
        // Preferences written before regional variants existed.
        assertEquals(AppLanguage.ENGLISH_US, AppLanguage.fromStorage("en"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_TAIWAN, AppLanguage.fromStorage("zh-Hant"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("it"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage(null))
    }

    @Test fun platformTagsMapToSupportedLanguages() {
        assertEquals(AppLanguage.ENGLISH_US, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.ENGLISH_US, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.ENGLISH_UK, AppLanguage.fromTag("en-GB"))
        assertEquals(AppLanguage.ENGLISH_UK, AppLanguage.fromTag("en-UK"))
        assertEquals(AppLanguage.ENGLISH_AUSTRALIA, AppLanguage.fromTag("en-AU"))
        assertEquals(AppLanguage.CHINESE_CN, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.CHINESE_CN, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.CHINESE_SG, AppLanguage.fromTag("zh-SG"))
        assertEquals(AppLanguage.CHINESE_SG, AppLanguage.fromTag("zh-Hans-SG"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_TAIWAN, AppLanguage.fromTag("zh-TW"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_TAIWAN, AppLanguage.fromTag("zh-Hant"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_HONG_KONG, AppLanguage.fromTag("zh-HK"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_HONG_KONG, AppLanguage.fromTag("zh-MO"))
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
        assertEquals(CardfolioResources.string.language_system, AppLanguage.SYSTEM.labelRes)
        assertEquals(CardfolioResources.string.language_english_us, AppLanguage.ENGLISH_US.labelRes)
        assertEquals(CardfolioResources.string.language_english_uk, AppLanguage.ENGLISH_UK.labelRes)
        assertEquals(CardfolioResources.string.language_english_australia, AppLanguage.ENGLISH_AUSTRALIA.labelRes)
        assertEquals(CardfolioResources.string.language_chinese_cn, AppLanguage.CHINESE_CN.labelRes)
        assertEquals(CardfolioResources.string.language_chinese_sg, AppLanguage.CHINESE_SG.labelRes)
        assertEquals(CardfolioResources.string.language_traditional_chinese_taiwan, AppLanguage.TRADITIONAL_CHINESE_TAIWAN.labelRes)
        assertEquals(CardfolioResources.string.language_traditional_chinese_hong_kong, AppLanguage.TRADITIONAL_CHINESE_HONG_KONG.labelRes)
        assertEquals(CardfolioResources.string.language_japanese, AppLanguage.JAPANESE.labelRes)
        assertEquals(CardfolioResources.string.language_korean, AppLanguage.KOREAN.labelRes)
        assertEquals(CardfolioResources.string.language_spanish, AppLanguage.SPANISH.labelRes)
        assertEquals(CardfolioResources.string.language_french, AppLanguage.FRENCH.labelRes)
        assertEquals(CardfolioResources.string.language_german, AppLanguage.GERMAN.labelRes)
    }
}
