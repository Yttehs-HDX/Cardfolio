package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import okio.Path.Companion.toPath

/** Compact card face preview shared by the library and the ordering screen. */
@Composable
internal fun CardFaceThumbnail(card: DisplayCard, modifier: Modifier = Modifier) {
    Box(modifier.width(64.dp).aspectRatio(BankCardAspectRatio).clip(RoundedCornerShape(8.dp))) {
        if (card.face.imagePath.isBlank()) {
            Box(Modifier.fillMaxSize().background(presetFaceColors(card.entry.name).container))
        } else {
            FaceImage(
                card.face.imagePath.toPath(),
                null,
                card.face.fit,
                CropTransform(card.face.zoom, card.face.offsetX, card.face.offsetY),
            )
        }
    }
}
