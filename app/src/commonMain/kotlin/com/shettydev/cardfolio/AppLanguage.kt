package com.shettydev.cardfolio

enum class AppLanguage(val storageValue: String, val languageTag: String?, val labelRes: ResourceId) {
    SYSTEM("system", null, CardfolioResources.string.language_system),
    ENGLISH_US("en-US", "en-US", CardfolioResources.string.language_english_us),
    ENGLISH_UK("en-GB", "en-GB", CardfolioResources.string.language_english_uk),
    ENGLISH_AUSTRALIA("en-AU", "en-AU", CardfolioResources.string.language_english_australia),
    CHINESE_CN("zh-CN", "zh-CN", CardfolioResources.string.language_chinese_cn),
    CHINESE_SG("zh-SG", "zh-SG", CardfolioResources.string.language_chinese_sg),
    TRADITIONAL_CHINESE_TAIWAN("zh-TW", "zh-TW", CardfolioResources.string.language_traditional_chinese_taiwan),
    TRADITIONAL_CHINESE_HONG_KONG("zh-HK", "zh-HK", CardfolioResources.string.language_traditional_chinese_hong_kong),
    JAPANESE("ja", "ja", CardfolioResources.string.language_japanese),
    KOREAN("ko", "ko", CardfolioResources.string.language_korean),
    SPANISH("es", "es", CardfolioResources.string.language_spanish),
    FRENCH("fr", "fr", CardfolioResources.string.language_french),
    GERMAN("de", "de", CardfolioResources.string.language_german);

    companion object {
        fun fromStorage(value: String?): AppLanguage =
            entries.firstOrNull { it.storageValue == value } ?: when (value) {
                "en" -> ENGLISH_US
                "zh-Hant" -> TRADITIONAL_CHINESE_TAIWAN
                else -> SYSTEM
            }

        fun fromTag(tag: String?): AppLanguage {
            if (tag.isNullOrBlank()) return SYSTEM
            val parts = tag.replace('_', '-').split('-')
            val language = parts.first().lowercase()
            // A BCP 47 tag is language[-script][-region]: the script subtag is four letters, so
            // the region is the first two-letter subtag after it and never the script itself.
            val region = parts.drop(1).firstOrNull { it.length == 2 && it.all(Char::isLetter) }?.uppercase()
            val script = parts.drop(1).firstOrNull { it.length == 4 && it.all(Char::isLetter) }
            val traditional = script.equals("Hant", ignoreCase = true) || region in setOf("TW", "HK", "MO")
            return when (language) {
                "en" -> when (region) {
                    "GB", "UK" -> ENGLISH_UK
                    "AU" -> ENGLISH_AUSTRALIA
                    else -> ENGLISH_US
                }
                "zh" -> when {
                    region == "HK" || region == "MO" -> TRADITIONAL_CHINESE_HONG_KONG
                    traditional -> TRADITIONAL_CHINESE_TAIWAN
                    region == "SG" -> CHINESE_SG
                    else -> CHINESE_CN
                }
                "ja" -> JAPANESE
                "ko" -> KOREAN
                "es" -> SPANISH
                "fr" -> FRENCH
                "de" -> GERMAN
                else -> SYSTEM
            }
        }
    }
}


expect fun currentAppLanguage(): AppLanguage

expect fun setAppLanguage(language: AppLanguage)