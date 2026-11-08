package com.cardfolio.app

import com.cardfolio.app.finance.ProfileSource

/** Positions are fractions of the movable area: 0 = left/top, 1 = right/bottom. */
data class CardOverlaySettings(
    val showAccountName: Boolean = true,
    val showAmount: Boolean = true,
    val accountNameX: Float = 0f,
    val accountNameY: Float = 1f,
    val amountX: Float = 1f,
    val amountY: Float = 1f
) {
    fun isValid(): Boolean = listOf(accountNameX, accountNameY, amountX, amountY)
        .all { it.isFinite() && it in 0f..1f }
}

/** A blank [imagePath] means the card renders with the built-in preset face. */
data class CardFace(
    val id: String,
    val imagePath: String,
    val fit: String = "Crop",
    val ratio: Float = 1.586f,
    val corner: Int = 20,
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val overlay: CardOverlaySettings = CardOverlaySettings()
)
data class WalletEntry(val id: String, val faceId: String, val name: String, val description: String, val category: String)
data class Profile(val id: String, val name: String, val layout: String = "Stack", val sourceType: ProfileSource = ProfileSource.MANUAL)
data class DisplayCard(val entry: WalletEntry, val face: CardFace, val showBalance: Boolean = false, val displayCurrency: String? = null)
