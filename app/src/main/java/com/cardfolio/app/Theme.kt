package com.cardfolio.app

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat

/**
 * Branded fallback for Android 8–11. Android 12+ keeps Material You dynamic color.
 * The palette follows the card-face colors used by the wallet: deep jade, aged brass,
 * oxblood, and a warm paper surface instead of the default purple.
 */
private val CardfolioLightColors = lightColorScheme(
    primary = Color(0xFF2E5C4D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB1D8C7),
    onPrimaryContainer = Color(0xFF082019),
    secondary = Color(0xFF6B5D3E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF2E1BE),
    onSecondaryContainer = Color(0xFF241A00),
    tertiary = Color(0xFF7A3035),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDAD9),
    onTertiaryContainer = Color(0xFF3F0007),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFCF8F2),
    onBackground = Color(0xFF1B1C19),
    surface = Color(0xFFFCF8F2),
    onSurface = Color(0xFF1B1C19),
    surfaceVariant = Color(0xFFDCE5DF),
    onSurfaceVariant = Color(0xFF404944),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2EA),
    surfaceContainer = Color(0xFFF0ECE4),
    surfaceContainerHigh = Color(0xFFEAE6DE),
    surfaceContainerHighest = Color(0xFFE4E0D8),
    surfaceDim = Color(0xFFDCD9D1),
    surfaceBright = Color(0xFFFCF8F2),
    outline = Color(0xFF707973),
    outlineVariant = Color(0xFFC0C9C2),
    inverseSurface = Color(0xFF30312D),
    inverseOnSurface = Color(0xFFF3F0E9),
    inversePrimary = Color(0xFF95D4BA),
    scrim = Color(0xFF000000),
)

private val CardfolioDarkColors = darkColorScheme(
    primary = Color(0xFF95D4BA),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF124D3E),
    onPrimaryContainer = Color(0xFFB1D8C7),
    secondary = Color(0xFFD9C39A),
    onSecondary = Color(0xFF3A2F12),
    secondaryContainer = Color(0xFF52462A),
    onSecondaryContainer = Color(0xFFF2E1BE),
    tertiary = Color(0xFFFFB3B2),
    onTertiary = Color(0xFF4C0A10),
    tertiaryContainer = Color(0xFF6B2228),
    onTertiaryContainer = Color(0xFFFFDAD9),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1512),
    onBackground = Color(0xFFE2E3DD),
    surface = Color(0xFF0F1512),
    onSurface = Color(0xFFE2E3DD),
    surfaceVariant = Color(0xFF404944),
    onSurfaceVariant = Color(0xFFC0C9C2),
    surfaceContainerLowest = Color(0xFF0A0F0C),
    surfaceContainerLow = Color(0xFF171D19),
    surfaceContainer = Color(0xFF1B211D),
    surfaceContainerHigh = Color(0xFF252B27),
    surfaceContainerHighest = Color(0xFF303632),
    surfaceDim = Color(0xFF0F1512),
    surfaceBright = Color(0xFF353B37),
    outline = Color(0xFF8A938D),
    outlineVariant = Color(0xFF404944),
    inverseSurface = Color(0xFFE2E3DD),
    inverseOnSurface = Color(0xFF2C312D),
    inversePrimary = Color(0xFF2E5C4D),
    scrim = Color(0xFF000000),
)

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
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> CardfolioDarkColors
        else -> CardfolioLightColors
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
