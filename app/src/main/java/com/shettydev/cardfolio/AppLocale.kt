package com.shettydev.cardfolio

import android.annotation.SuppressLint
import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import java.util.Locale

/**
 * App-language preference and the pre-Android-13 backport of per-app locales.
 *
 * Android 13+ uses the platform [LocaleManager] so the choice also appears in system app
 * settings. Android 8–12 wraps the base context with the preferred locale. Formatting follows the
 * active app locale via [Locale.setDefault], while canonical IDs, currency codes and protocol
 * values must keep using [Locale.ROOT].
 */
enum class AppLanguage(val storageValue: String, val languageTag: String?, @StringRes val labelRes: Int) {
    SYSTEM("system", null, R.string.language_system),
    ENGLISH_US("en-US", "en-US", R.string.language_english_us),
    ENGLISH_UK("en-GB", "en-GB", R.string.language_english_uk),
    ENGLISH_AUSTRALIA("en-AU", "en-AU", R.string.language_english_australia),
    CHINESE_CN("zh-CN", "zh-CN", R.string.language_chinese_cn),
    CHINESE_SG("zh-SG", "zh-SG", R.string.language_chinese_sg),
    TRADITIONAL_CHINESE_TAIWAN("zh-TW", "zh-TW", R.string.language_traditional_chinese_taiwan),
    TRADITIONAL_CHINESE_HONG_KONG("zh-HK", "zh-HK", R.string.language_traditional_chinese_hong_kong),
    JAPANESE("ja", "ja", R.string.language_japanese),
    KOREAN("ko", "ko", R.string.language_korean),
    SPANISH("es", "es", R.string.language_spanish),
    FRENCH("fr", "fr", R.string.language_french),
    GERMAN("de", "de", R.string.language_german);

    companion object {
        fun fromStorage(value: String?): AppLanguage =
            entries.firstOrNull { it.storageValue == value } ?: when (value) {
                // Preferences written before regional variants existed.
                "en" -> ENGLISH_US
                "zh-Hant" -> TRADITIONAL_CHINESE_TAIWAN
                else -> SYSTEM
            }

        fun fromTag(tag: String?): AppLanguage {
            if (tag.isNullOrBlank()) return SYSTEM
            val locale = Locale.forLanguageTag(tag)
            val country = locale.country.uppercase(Locale.ROOT)
            val traditional = locale.isTraditionalChinese()
            return when (locale.language.lowercase(Locale.ROOT)) {
                "en" -> when (country) {
                    "GB", "UK" -> ENGLISH_UK
                    "AU" -> ENGLISH_AUSTRALIA
                    else -> ENGLISH_US
                }
                "zh" -> when {
                    country == "HK" || country == "MO" -> TRADITIONAL_CHINESE_HONG_KONG
                    traditional -> TRADITIONAL_CHINESE_TAIWAN
                    country == "SG" -> CHINESE_SG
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

        /** A Chinese locale is traditional when it uses the Hant script or a TW/HK/MO region. */
        private fun Locale.isTraditionalChinese(): Boolean =
            script.equals("Hant", ignoreCase = true) ||
                country.uppercase(Locale.ROOT) in setOf("TW", "HK", "MO")

        /** Reads the platform per-app locale on Android 13+, the stored preference before that. */
        fun current(context: Context): AppLanguage {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
                val tag = locales?.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()
                if (tag != null) return fromTag(tag)
                // An empty platform list means "follow system". A stored non-system value can be
                // left over from an upgrade, so prefer the platform answer once it is available.
                return SYSTEM
            }
            return fromStorage(LanguagePreference.read(context))
        }
    }
}

internal object LanguagePreference {
    private const val FILE = "language"
    private const val KEY = "app_language"

    fun read(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)

    // Synchronous so the recreated activity and the next cold start observe the same choice.
    @SuppressLint("ApplySharedPref")
    fun write(context: Context, language: AppLanguage) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY, language.storageValue)
            .commit()
    }
}

internal object AppLocale {
    private val cache = mutableMapOf<String, Context>()

    /** The locale used by date, number and currency formatting for the current app language. */
    fun currentLocale(context: Context): Locale = selectedLocale(context) ?: deviceLocale()

    fun text(context: Context, id: Int, vararg args: Any): String =
        localized(context).getString(id, *args)

    fun quantityText(context: Context, id: Int, quantity: Int, vararg args: Any): String =
        localized(context).resources.getQuantityString(id, quantity, *args)

    fun resources(context: Context) = localized(context).resources

    /** Applies the per-app locale to a base context on Android 8–12. */
    fun wrap(base: Context): Context {
        val locale = selectedLocale(base)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The platform already applied the per-app locale to this context's resources.
            Locale.setDefault(locale ?: deviceLocale())
            return base
        }
        val resolved = locale ?: deviceLocale()
        Locale.setDefault(resolved)
        val configuration = Configuration(base.resources.configuration).apply { setLocale(resolved) }
        return base.createConfigurationContext(configuration)
    }

    /** Persists and applies [language] to the current activity. */
    fun set(activity: android.app.Activity, language: AppLanguage) {
        LanguagePreference.write(activity, language)
        cache.clear()
        val locale = language.languageTag?.let(Locale::forLanguageTag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = activity.getSystemService(LocaleManager::class.java)
            val locales = locale?.let { LocaleList.forLanguageTags(it.toLanguageTag()) } ?: LocaleList.getEmptyLocaleList()
            manager?.applicationLocales = locales
            Locale.setDefault(locale ?: deviceLocale())
        } else {
            Locale.setDefault(locale ?: deviceLocale())
            activity.recreate()
        }
    }

    private fun localized(context: Context): Context {
        val locale = selectedLocale(context) ?: deviceLocale()
        return cache.getOrPut(locale.toLanguageTag()) {
            val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
            context.createConfigurationContext(configuration)
        }
    }

    private fun selectedLocale(context: Context): Locale? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            return locales?.takeIf { !it.isEmpty }?.get(0)
        }
        return AppLanguage.fromStorage(LanguagePreference.read(context)).languageTag
            ?.let(Locale::forLanguageTag)
    }

    /** Device locale independent of the app-language override; used for business defaults. */
    fun deviceLocale(): Locale =
        android.content.res.Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
}

/** Application context wrapper for non-Compose code on Android 8–12. */
class CardfolioApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }
}
