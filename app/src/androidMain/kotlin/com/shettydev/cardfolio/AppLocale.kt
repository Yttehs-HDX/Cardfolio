package com.shettydev.cardfolio

import android.annotation.SuppressLint
import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

internal object LanguagePreference {
    private const val FILE = "language"
    private const val KEY = "app_language"

    fun read(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)

    @SuppressLint("ApplySharedPref")
    fun write(context: Context, language: AppLanguage) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY, language.storageValue)
            .commit()
    }
}

/** Android per-app locale, including the Android 8–12 preference backport. */
actual object AppLocale {
    actual fun currentLocale(): String = currentLocale(requireApplication()).toLanguageTag()

    actual fun deviceLocale(): String = androidDeviceLocale().toLanguageTag()

    actual fun text(id: ResourceId, vararg args: Any): String = text(requireApplication(), id, *args)

    actual fun quantityText(id: ResourceId, quantity: Int, vararg args: Any): String =
        quantityText(requireApplication(), id, quantity, *args)

    fun current(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            val tag = locales?.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()
            return tag?.let(AppLanguage::fromTag) ?: AppLanguage.SYSTEM
        }
        return AppLanguage.fromStorage(LanguagePreference.read(context))
    }

    fun current(): AppLanguage = current(requireApplication())

    private val cache = mutableMapOf<String, Context>()

    fun currentLocale(context: Context): Locale = selectedLocale(context) ?: androidDeviceLocale()

    fun text(context: Context, id: Int, vararg args: Any): String = localized(context).getString(id, *args)

    fun quantityText(context: Context, id: Int, quantity: Int, vararg args: Any): String =
        localized(context).resources.getQuantityString(id, quantity, *args)

    fun resources(context: Context) = localized(context).resources

    fun wrap(base: Context): Context {
        val locale = selectedLocale(base)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Locale.setDefault(locale ?: androidDeviceLocale())
            return base
        }
        val resolved = locale ?: androidDeviceLocale()
        Locale.setDefault(resolved)
        val configuration = Configuration(base.resources.configuration).apply { setLocale(resolved) }
        return base.createConfigurationContext(configuration)
    }

    fun set(activity: android.app.Activity, language: AppLanguage) {
        LanguagePreference.write(activity, language)
        cache.clear()
        val locale = language.languageTag?.let(Locale::forLanguageTag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = activity.getSystemService(LocaleManager::class.java)
            val locales = LocaleList.forLanguageTags(locale?.toLanguageTag()).takeIf { locale != null } ?: LocaleList.getEmptyLocaleList()
            manager?.applicationLocales = locales
            Locale.setDefault(locale ?: androidDeviceLocale())
        } else {
            Locale.setDefault(locale ?: androidDeviceLocale())
            activity.recreate()
        }
    }

    private fun localized(context: Context): Context {
        val locale = selectedLocale(context) ?: androidDeviceLocale()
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
        return AppLanguage.fromStorage(LanguagePreference.read(context)).languageTag?.let(Locale::forLanguageTag)
    }

    private fun androidDeviceLocale(): Locale =
        android.content.res.Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
}

actual fun currentAppLanguage(): AppLanguage = AppLocale.current()

actual fun setAppLanguage(language: AppLanguage) {
    val activity = AppStorage.currentActivity
    if (activity != null) AppLocale.set(activity, language)
    else LanguagePreference.write(AppStorage.requireApplication(), language)
}

/** Application context wrapper for non-Compose code on Android 8–12. */
class CardfolioApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppStorage.initialize(this)
    }
}
