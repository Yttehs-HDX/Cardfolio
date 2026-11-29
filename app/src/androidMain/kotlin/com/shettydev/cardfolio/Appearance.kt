package com.shettydev.cardfolio

import android.app.Application
import androidx.annotation.StringRes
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
enum class ThemeMode(val storageValue: String, @StringRes val labelRes: Int) {
    SYSTEM("system", R.string.theme_system),
    LIGHT("light", R.string.theme_light),
    DARK("dark", R.string.theme_dark);

    companion object {
        fun fromStorage(value: String?): ThemeMode = entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

enum class ColorPreset(
    val storageValue: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int,
) {
    JADE("jade", R.string.color_preset_jade, R.string.color_preset_jade_description),
    INDIGO("indigo", R.string.color_preset_indigo, R.string.color_preset_indigo_description),
    PLUM("plum", R.string.color_preset_plum, R.string.color_preset_plum_description),
    SLATE("slate", R.string.color_preset_slate, R.string.color_preset_slate_description),
    OCHRE("ochre", R.string.color_preset_ochre, R.string.color_preset_ochre_description),
    INK("ink", R.string.color_preset_ink, R.string.color_preset_ink_description);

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
