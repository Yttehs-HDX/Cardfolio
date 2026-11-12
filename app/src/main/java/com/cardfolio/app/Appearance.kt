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

enum class ColorPreset(val storageValue: String, val label: String, val description: String) {
    JADE("jade", "青玉", "深绿、黄铜与酒红"),
    INDIGO("indigo", "靛蓝", "冷蓝与灰紫"),
    PLUM("plum", "梅红", "梅子与旧金"),
    SLATE("slate", "石板", "蓝灰与铜色"),
    OCHRE("ochre", "赭石", "土金与松绿"),
    INK("ink", "墨色", "黑灰与暖纸");

    companion object {
        fun fromStorage(value: String?): ColorPreset = entries.firstOrNull { it.storageValue == value } ?: JADE
    }
}

data class Appearance(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val colorPreset: ColorPreset = ColorPreset.JADE,
)

internal val THEME_MODE = stringPreferencesKey("theme_mode")
internal val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
internal val COLOR_PRESET = stringPreferencesKey("color_preset")

class AppearanceViewModel(app: Application) : AndroidViewModel(app) {
    private val store = AppStorage.settings(app)
    val state: StateFlow<Appearance> = store.data
        .map { preferences ->
            Appearance(
                mode = ThemeMode.fromStorage(preferences[THEME_MODE]),
                dynamicColor = preferences[DYNAMIC_COLOR] ?: true,
                colorPreset = ColorPreset.fromStorage(preferences[COLOR_PRESET]),
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Appearance())

    fun setMode(mode: ThemeMode) = update { it[THEME_MODE] = mode.storageValue }

    fun setDynamicColor(enabled: Boolean) = update { it[DYNAMIC_COLOR] = enabled }

    fun setColorPreset(preset: ColorPreset) = update {
        it[COLOR_PRESET] = preset.storageValue
        it[DYNAMIC_COLOR] = false
    }

    private fun update(block: (MutablePreferences) -> Unit) {
        viewModelScope.launch { DataSafetyCoordinator.locked { store.edit(block) } }
    }
}
