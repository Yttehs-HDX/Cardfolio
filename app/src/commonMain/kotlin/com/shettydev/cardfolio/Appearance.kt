package com.shettydev.cardfolio

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** Display preferences are device-local: they are not part of a portable backup. */
enum class ThemeMode(val storageValue: String, val labelRes: ResourceId) {
    SYSTEM("system", CardfolioResources.string.theme_system),
    LIGHT("light", CardfolioResources.string.theme_light),
    DARK("dark", CardfolioResources.string.theme_dark);

    companion object {
        fun fromStorage(value: String?): ThemeMode = entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

enum class ColorPreset(
    val storageValue: String,
    val labelRes: ResourceId,
    val descriptionRes: ResourceId,
) {
    JADE("jade", CardfolioResources.string.color_preset_jade, CardfolioResources.string.color_preset_jade_description),
    INDIGO("indigo", CardfolioResources.string.color_preset_indigo, CardfolioResources.string.color_preset_indigo_description),
    PLUM("plum", CardfolioResources.string.color_preset_plum, CardfolioResources.string.color_preset_plum_description),
    SLATE("slate", CardfolioResources.string.color_preset_slate, CardfolioResources.string.color_preset_slate_description),
    OCHRE("ochre", CardfolioResources.string.color_preset_ochre, CardfolioResources.string.color_preset_ochre_description),
    INK("ink", CardfolioResources.string.color_preset_ink, CardfolioResources.string.color_preset_ink_description);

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

class AppearanceViewModel(appScope: AppScope) : ViewModel() {
    private val store = appScope.settings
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
