package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults

/** iOS language selection and locale-aware resource access. */
private const val LANGUAGE_KEY = "cardfolio_app_language"

actual object AppLocale {

    actual fun currentLocale(): String = currentAppLanguage().languageTag ?: deviceLocale()

    actual fun deviceLocale(): String = NSLocale.currentLocale.localeIdentifier ?: "en"

    actual fun text(id: ResourceId, vararg args: Any): String {
        val resource = (id as IosResourceId).string ?: error("Expected a string resource")
        return runBlocking { getString(resource, *args) }
    }

    actual fun quantityText(id: ResourceId, quantity: Int, vararg args: Any): String {
        val resource = (id as IosResourceId).plural ?: error("Expected a plural resource")
        return runBlocking { getPluralString(resource, quantity, *args) }
    }
}

actual fun currentAppLanguage(): AppLanguage {
    val defaults = NSUserDefaults.standardUserDefaults
    defaults.stringForKey(LANGUAGE_KEY)?.let { return AppLanguage.fromStorage(it) }
    return AppLanguage.fromTag(NSLocale.preferredLanguages.firstOrNull() as? String)
}

actual fun setAppLanguage(language: AppLanguage) {
    val defaults = NSUserDefaults.standardUserDefaults
    defaults.setObject(language.storageValue, forKey = LANGUAGE_KEY)
    val tags = language.languageTag?.let(::listOf) ?: NSLocale.preferredLanguages.mapNotNull { it as? String }
    defaults.setObject(tags, forKey = "AppleLanguages")
}
