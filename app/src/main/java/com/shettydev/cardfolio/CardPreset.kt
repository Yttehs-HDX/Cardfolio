package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class PresetFaceColors(
    val container: Color,
    val onContainer: Color,
    /** Strong accent from the same tonal family, used for charts, selection and emphasis. */
    val accent: Color,
    val onAccent: Color,
)

/** Stable tonal role for a card name, following the active (dynamic) color scheme. */
@Composable
internal fun presetFaceColors(seed: String): PresetFaceColors {
    val scheme = MaterialTheme.colorScheme
    return when ((seed.hashCode() and Int.MAX_VALUE) % 4) {
        0 -> PresetFaceColors(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.primary, scheme.onPrimary)
        1 -> PresetFaceColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondary, scheme.onSecondary)
        2 -> PresetFaceColors(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.tertiary, scheme.onTertiary)
        else -> PresetFaceColors(scheme.surfaceContainerHighest, scheme.onSurface, scheme.primary, scheme.onPrimary)
    }
}

/**
 * Material 3 tonal card face used when a card has no image.
 *
 * The face is a soft gradient with a chip, a small category label, the card name and a
 * low-contrast monogram in the free lower-right area. It reads as a card rather than a
 * flat placeholder and still works for long names and narrow thumbnails.
 */
@Composable
internal fun PresetCardFace(name: String, category: String, modifier: Modifier = Modifier, description: String? = null) {
    val colors = presetFaceColors(name)
    val container = colors.container
    val onContainer = colors.onContainer
    val monogram = name.trim().firstOrNull()?.let { it.uppercaseChar().toString() }.orEmpty()
    BoxWithConstraints(
        modifier
            .background(Brush.linearGradient(listOf(container, lerp(container, onContainer, 0.10f))))
            .clearAndSetSemantics {
                if (description != null) contentDescription = description
            }
    ) {
        val compact = maxWidth < 280.dp || maxHeight < 180.dp
        val glyphSize = (maxWidth.value * 0.30f).coerceIn(18f, 110f).sp
        Box(Modifier.fillMaxSize().padding(if (compact) 14.dp else 20.dp)) {
            Box(
                Modifier
                    .size(width = if (compact) 28.dp else 38.dp, height = if (compact) 20.dp else 28.dp)
                    .clip(RoundedCornerShape(if (compact) 4.dp else 6.dp))
                    .background(onContainer.copy(alpha = 0.20f))
            ) {
                Column(
                    Modifier.fillMaxSize().padding(
                        horizontal = if (compact) 4.dp else 6.dp,
                        vertical = if (compact) 6.dp else 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(onContainer.copy(alpha = 0.35f)))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(onContainer.copy(alpha = 0.35f)))
                }
            }
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(if (compact) 24.dp else 42.dp))
                Text(
                    category.ifBlank { stringResource(R.string.card_preset_label) }.uppercase(),
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    letterSpacing = if (compact) 1.sp else 1.5.sp,
                    color = onContainer.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    name.ifBlank { stringResource(R.string.state_unnamed_card) },
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = onContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (monogram.isNotEmpty()) {
            Text(
                monogram,
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 12.dp).alpha(0.11f),
                style = MaterialTheme.typography.displayLarge.copy(fontSize = glyphSize, fontWeight = FontWeight.Bold),
                color = onContainer,
            )
        }
    }
}
