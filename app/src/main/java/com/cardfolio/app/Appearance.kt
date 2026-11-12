package com.cardfolio.app

import android.app.Application
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Display preferences are device-local: they are not part of a portable backup. */
enum class ThemeMode(val storageValue: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromStorage(value: String?): ThemeMode = entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

data class Appearance(val mode: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)

internal val THEME_MODE = stringPreferencesKey("theme_mode")
internal val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")

class AppearanceViewModel(app: Application) : AndroidViewModel(app) {
    private val store = AppStorage.settings(app)
    val state: StateFlow<Appearance> = store.data
        .map { preferences -> Appearance(ThemeMode.fromStorage(preferences[THEME_MODE]), preferences[DYNAMIC_COLOR] ?: true) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Appearance())

    fun setMode(mode: ThemeMode) = update { it[THEME_MODE] = mode.storageValue }

    fun setDynamicColor(enabled: Boolean) = update { it[DYNAMIC_COLOR] = enabled }

    private fun update(block: (MutablePreferences) -> Unit) {
        viewModelScope.launch { DataSafetyCoordinator.locked { store.edit(block) } }
    }
}
