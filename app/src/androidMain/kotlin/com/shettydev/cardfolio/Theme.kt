package com.shettydev.cardfolio

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * Branded presets for Android 8–11, and for Android 12+ when dynamic color is off.
 * All presets share warm paper neutrals; only the accent roles change.
 */
private class Accents(
    val primary: Long,
    val onPrimary: Long,
    val primaryContainer: Long,
    val onPrimaryContainer: Long,
    val secondary: Long,
    val onSecondary: Long,
    val secondaryContainer: Long,
    val onSecondaryContainer: Long,
    val tertiary: Long,
    val onTertiary: Long,
    val tertiaryContainer: Long,
    val onTertiaryContainer: Long,
)

private val LightAccents = mapOf(
    ColorPreset.JADE to Accents(
        0xFF2E5C4D, 0xFFFFFFFF, 0xFFB1D8C7, 0xFF082019,
        0xFF6B5D3E, 0xFFFFFFFF, 0xFFF2E1BE, 0xFF241A00,
        0xFF7A3035, 0xFFFFFFFF, 0xFFFFDAD9, 0xFF3F0007,
    ),
    ColorPreset.INDIGO to Accents(
        0xFF334E8C, 0xFFFFFFFF, 0xFFD9E2FF, 0xFF001945,
        0xFF5B5D72, 0xFFFFFFFF, 0xFFE0E1F9, 0xFF181A2C,
        0xFF7A4E63, 0xFFFFFFFF, 0xFFFFD9E6, 0xFF2F1122,
    ),
    ColorPreset.PLUM to Accents(
        0xFF7A3E5A, 0xFFFFFFFF, 0xFFFFD8E7, 0xFF310A21,
        0xFF6F5A63, 0xFFFFFFFF, 0xFFF8DDE7, 0xFF28161E,
        0xFF7B5735, 0xFFFFFFFF, 0xFFF6DFC4, 0xFF2C1A03,
    ),
    ColorPreset.SLATE to Accents(
        0xFF3F5B66, 0xFFFFFFFF, 0xFFC7E7F4, 0xFF051F28,
        0xFF5A6367, 0xFFFFFFFF, 0xFFDEE4E7, 0xFF171D1F,
        0xFF6B5D3E, 0xFFFFFFFF, 0xFFF2E1BE, 0xFF241A00,
    ),
    ColorPreset.OCHRE to Accents(
        0xFF6D4E00, 0xFFFFFFFF, 0xFFFFE08A, 0xFF221B00,
        0xFF6B5D3E, 0xFFFFFFFF, 0xFFF2E1BE, 0xFF241A00,
        0xFF4F6352, 0xFFFFFFFF, 0xFFD1E8D6, 0xFF0C2015,
    ),
    ColorPreset.INK to Accents(
        0xFF3A4A4F, 0xFFFFFFFF, 0xFFD5E5EA, 0xFF0D1A1E,
        0xFF5D5F5F, 0xFFFFFFFF, 0xFFE2E2E2, 0xFF1A1C1C,
        0xFF6B5D3E, 0xFFFFFFFF, 0xFFF2E1BE, 0xFF241A00,
    ),
)

private val DarkAccents = mapOf(
    ColorPreset.JADE to Accents(
        0xFF95D4BA, 0xFF00382A, 0xFF124D3E, 0xFFB1D8C7,
        0xFFD9C39A, 0xFF3A2F12, 0xFF52462A, 0xFFF2E1BE,
        0xFFFFB3B2, 0xFF4C0A10, 0xFF6B2228, 0xFFFFDAD9,
    ),
    ColorPreset.INDIGO to Accents(
        0xFFB3C5FF, 0xFF002D6B, 0xFF1B4590, 0xFFD9E2FF,
        0xFFC4C5DD, 0xFF2D2F42, 0xFF444659, 0xFFE0E1F9,
        0xFFF0B7D0, 0xFF4A2537, 0xFF633B4E, 0xFFFFD9E6,
    ),
    ColorPreset.PLUM to Accents(
        0xFFF2B3D0, 0xFF4B1731, 0xFF642D47, 0xFFFFD8E7,
        0xFFDCC0CA, 0xFF3E2A33, 0xFF56404A, 0xFFF8DDE7,
        0xFFE8C08D, 0xFF422C0E, 0xFF5B4222, 0xFFF6DFC4,
    ),
    ColorPreset.SLATE to Accents(
        0xFFA7CDDA, 0xFF0B343F, 0xFF274B56, 0xFFC7E7F4,
        0xFFC2C8CB, 0xFF2C3234, 0xFF42484B, 0xFFDEE4E7,
        0xFFD9C39A, 0xFF3A2F12, 0xFF52462A, 0xFFF2E1BE,
    ),
    ColorPreset.OCHRE to Accents(
        0xFFE8C36A, 0xFF3A2F00, 0xFF554500, 0xFFFFE08A,
        0xFFD9C39A, 0xFF3A2F12, 0xFF52462A, 0xFFF2E1BE,
        0xFFB5CCB9, 0xFF203529, 0xFF364B3E, 0xFFD1E8D6,
    ),
    ColorPreset.INK to Accents(
        0xFFB9C8CD, 0xFF233337, 0xFF3A4A4F, 0xFFD5E5EA,
        0xFFC6C7C7, 0xFF2F3131, 0xFF454747, 0xFFE2E2E2,
        0xFFD9C39A, 0xFF3A2F12, 0xFF52462A, 0xFFF2E1BE,
    ),
)

internal fun colorPresetSwatch(preset: ColorPreset): Color = Color(LightAccents.getValue(preset).primary)

/** Metallic accent reserved for the two most premium tiers of a card network. */
internal val PremiumTierGold = Color(0xFFB8860B)

private fun lightScheme(accents: Accents, inversePrimary: Long): ColorScheme = lightColorScheme(
    primary = Color(accents.primary),
    onPrimary = Color(accents.onPrimary),
    primaryContainer = Color(accents.primaryContainer),
    onPrimaryContainer = Color(accents.onPrimaryContainer),
    secondary = Color(accents.secondary),
    onSecondary = Color(accents.onSecondary),
    secondaryContainer = Color(accents.secondaryContainer),
    onSecondaryContainer = Color(accents.onSecondaryContainer),
    tertiary = Color(accents.tertiary),
    onTertiary = Color(accents.onTertiary),
    tertiaryContainer = Color(accents.tertiaryContainer),
    onTertiaryContainer = Color(accents.onTertiaryContainer),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFCF8F1),
    onBackground = Color(0xFF1D1B16),
    surface = Color(0xFFFCF8F1),
    onSurface = Color(0xFF1D1B16),
    surfaceVariant = Color(0xFFE5E0D6),
    onSurfaceVariant = Color(0xFF4A463D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F3EB),
    surfaceContainer = Color(0xFFF1EDE4),
    surfaceContainerHigh = Color(0xFFEBE7DE),
    surfaceContainerHighest = Color(0xFFE5E1D8),
    surfaceDim = Color(0xFFDDD9D0),
    surfaceBright = Color(0xFFFCF8F1),
    outline = Color(0xFF78746A),
    outlineVariant = Color(0xFFC9C4B9),
    inverseSurface = Color(0xFF32302A),
    inverseOnSurface = Color(0xFFF4F0E8),
    inversePrimary = Color(inversePrimary),
    scrim = Color(0xFF000000),
)

private fun darkScheme(accents: Accents, inversePrimary: Long): ColorScheme = darkColorScheme(
    primary = Color(accents.primary),
    onPrimary = Color(accents.onPrimary),
    primaryContainer = Color(accents.primaryContainer),
    onPrimaryContainer = Color(accents.onPrimaryContainer),
    secondary = Color(accents.secondary),
    onSecondary = Color(accents.onSecondary),
    secondaryContainer = Color(accents.secondaryContainer),
    onSecondaryContainer = Color(accents.onSecondaryContainer),
    tertiary = Color(accents.tertiary),
    onTertiary = Color(accents.onTertiary),
    tertiaryContainer = Color(accents.tertiaryContainer),
    onTertiaryContainer = Color(accents.onTertiaryContainer),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF12110F),
    onBackground = Color(0xFFE6E2D8),
    surface = Color(0xFF12110F),
    onSurface = Color(0xFFE6E2D8),
    surfaceVariant = Color(0xFF4A463D),
    onSurfaceVariant = Color(0xFFCCC6B9),
    surfaceContainerLowest = Color(0xFF0D0C0A),
    surfaceContainerLow = Color(0xFF1A1815),
    surfaceContainer = Color(0xFF1E1C18),
    surfaceContainerHigh = Color(0xFF292621),
    surfaceContainerHighest = Color(0xFF34302A),
    surfaceDim = Color(0xFF12110F),
    surfaceBright = Color(0xFF38342E),
    outline = Color(0xFF958F83),
    outlineVariant = Color(0xFF4A463D),
    inverseSurface = Color(0xFFE6E2D8),
    inverseOnSurface = Color(0xFF302E28),
    inversePrimary = Color(inversePrimary),
    scrim = Color(0xFF000000),
)

private fun cardfolioColors(preset: ColorPreset, darkTheme: Boolean): ColorScheme =
    if (darkTheme) darkScheme(DarkAccents.getValue(preset), LightAccents.getValue(preset).primary)
    else lightScheme(LightAccents.getValue(preset), DarkAccents.getValue(preset).primary)

private val CardfolioTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium),
    )
}

private val CardfolioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CardfolioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    colorPreset: ColorPreset = ColorPreset.JADE,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        cardfolioColors(colorPreset, darkTheme)
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        val activity = LocalActivity.current
        SideEffect {
            val window = activity?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colors, typography = CardfolioTypography, shapes = CardfolioShapes, content = content)
}
