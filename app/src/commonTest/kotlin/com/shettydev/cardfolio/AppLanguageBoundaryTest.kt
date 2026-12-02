package com.shettydev.cardfolio

import kotlin.test.Test
import kotlin.test.assertEquals

class AppLanguageBoundaryTest {
    @Test
    fun regionalEnglishTagsKeepTheirVariant() {
        assertEquals(AppLanguage.ENGLISH_US, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.ENGLISH_UK, AppLanguage.fromTag("en-GB"))
        assertEquals(AppLanguage.ENGLISH_AUSTRALIA, AppLanguage.fromTag("en-AU"))
    }

    @Test
    fun chineseScriptsAndRegionsKeepTheirVariant() {
        assertEquals(AppLanguage.CHINESE_CN, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.CHINESE_SG, AppLanguage.fromTag("zh-SG"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_TAIWAN, AppLanguage.fromTag("zh-Hant"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_HONG_KONG, AppLanguage.fromTag("zh-HK"))
    }

    @Test
    fun legacyStorageValuesRemainReadable() {
        assertEquals(AppLanguage.ENGLISH_US, AppLanguage.fromStorage("en"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE_TAIWAN, AppLanguage.fromStorage("zh-Hant"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage(null))
    }
}
