package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.ProfileSource
import java.util.Locale

/** ISO/IEC 7810 ID-1 ratio (85.60 × 53.98 mm); cards always render at this shape. */
const val BankCardAspectRatio = 1.586f

/** Positions are fractions of the movable area: 0 = left/top, 1 = right/bottom. */
data class CardOverlaySettings(
    val showAccountName: Boolean = true,
    val showAmount: Boolean = true,
    val accountNameX: Float = 0f,
    val accountNameY: Float = 0f,
    val amountX: Float = 0f,
    val amountY: Float = 1f,
    val textScale: Float = 1f,
    val textColor: Long? = null,
    val accountNameScale: Float = 1f,
) {
    fun isValid(): Boolean = listOf(accountNameX, accountNameY, amountX, amountY)
        .all { it.isFinite() && it in 0f..1f } &&
        textScale.isFinite() && textScale in 0.7f..1.5f &&
        accountNameScale.isFinite() && accountNameScale in 0.7f..1.5f &&
        (textColor == null || textColor in 0..0xFFFFFFFFL)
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
data class WalletEntry(
    val id: String,
    val faceId: String,
    val name: String,
    val description: String,
    val category: String,
    val cardKind: CardKind = CardKind.PAYMENT,
    val network: String? = null,
    val networkTiers: Map<String, String> = emptyMap(),
    val provider: String = "",
)
data class Profile(val id: String, val name: String, val layout: String = "Stack", val sourceType: ProfileSource = ProfileSource.MANUAL)
data class DisplayCard(
    val entry: WalletEntry,
    val face: CardFace,
    val showBalance: Boolean = false,
    val includeInTotal: Boolean = true,
    val displayCurrency: String? = null,
    val supportedCurrencies: Set<String> = emptySet(),
    /** Spend currencies follow [displayCurrency] unless the user picked an explicit list. */
    val spendCurrencyAuto: Boolean = true,
)

/** Decorative spend currencies, stored as a sorted comma-separated list; blank means unset. */
internal fun decodeCurrencyCodes(raw: String?): Set<String> =
    raw.orEmpty().split(',').map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()

internal fun encodeCurrencyCodes(codes: Set<String>): String? =
    codes.map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().sorted()
        .takeIf { it.isNotEmpty() }?.joinToString(",")
