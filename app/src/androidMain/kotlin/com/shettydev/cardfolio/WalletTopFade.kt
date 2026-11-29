package com.shettydev.cardfolio

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/** Height of the top shadow band; lists reserve the same amount as top space. */
val WalletTopFadeHeight = 8.dp

/**
 * Fades the top edge of a scrolling surface into the page background so cards
 * do not end at a hard clip. While [blurEnabled], a blurred copy of the band is
 * laid over the sharp content, producing a frosted edge as cards slide out.
 */
@Composable
fun Modifier.walletTopFade(
    blurEnabled: Boolean,
    fadeHeight: Dp = WalletTopFadeHeight
): Modifier {
    val density = LocalDensity.current
    val fadeHeightPx = with(density) { fadeHeight.toPx() }
    val blurRadiusPx = with(density) { 4.dp.toPx() }
    val background = MaterialTheme.colorScheme.background
    val fadeLayer = rememberGraphicsLayer()
    return drawWithContent {
        drawContent()
        if (blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            fadeLayer.record { this@drawWithContent.drawContent() }
            drawWalletTopFade(fadeLayer, background, fadeHeightPx, blurRadiusPx)
        } else {
            drawWalletTopFade(null, background, fadeHeightPx, blurRadiusPx)
        }
    }
}

private fun ContentDrawScope.drawWalletTopFade(
    blurLayer: GraphicsLayer?,
    background: Color,
    fadeHeight: Float,
    blurRadius: Float
) {
    val height = min(fadeHeight, size.height)
    if (height <= 0f) return
    val bounds = Rect(0f, 0f, size.width, height)
    if (blurLayer != null) {
        blurLayer.renderEffect = BlurEffect(blurRadius, blurRadius, TileMode.Clamp)
        drawContext.canvas.saveLayer(bounds, Paint())
        clipRect(0f, 0f, size.width, height) { drawLayer(blurLayer) }
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White,
                1f to Color.Transparent,
                startY = 0f,
                endY = height
            ),
            topLeft = Offset.Zero,
            size = Size(size.width, height),
            blendMode = BlendMode.DstIn
        )
        drawContext.canvas.restore()
    }
    drawRect(
        brush = Brush.verticalGradient(
            0f to background,
            0.3f to background.copy(alpha = 0.6f),
            1f to Color.Transparent,
            startY = 0f,
            endY = height
        ),
        topLeft = Offset.Zero,
        size = Size(size.width, height)
    )
}
