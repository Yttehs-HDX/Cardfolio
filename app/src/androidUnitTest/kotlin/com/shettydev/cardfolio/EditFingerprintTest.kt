package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EditFingerprintTest {
    private val card = DisplayCard(WalletEntry("entry", "face", "a", "bc", ""), CardFace("face", "/image"))

    @Test fun framesTextFieldsAndTracksCardChanges() {
        assertEquals(editFingerprint(card), editFingerprint(card.copy(displayCurrency = "USD", supportedCurrencies = setOf("USD"), spendCurrencyAuto = false)))
        assertNotEquals(editFingerprint(card), editFingerprint(card.copy(entry = card.entry.copy(name = "ab", description = "c"))))
        assertNotEquals(editFingerprint(card), editFingerprint(card.copy(face = card.face.copy(zoom = 2f))))
        assertNotEquals(editFingerprint(card), editFingerprint(card.copy(face = card.face.copy(imagePath = "/other"))))
        val overlay = card.face.overlay
        listOf(
            card.face.copy(overlay = overlay.copy(showAccountName = false)),
            card.face.copy(overlay = overlay.copy(showAmount = false)),
            card.face.copy(overlay = overlay.copy(accountNameX = .5f)),
            card.face.copy(overlay = overlay.copy(accountNameY = .5f)),
            card.face.copy(overlay = overlay.copy(amountX = .5f)),
            card.face.copy(overlay = overlay.copy(amountY = .5f)),
        ).forEach { face ->
            assertNotEquals(editFingerprint(card), editFingerprint(card.copy(face = face)))
        }
    }

    @Test fun preservesExactUtf16CodeUnits() {
        val first = card.copy(entry = card.entry.copy(name = "\uD800"))
        val second = card.copy(entry = card.entry.copy(name = "\uD801"))
        assertNotEquals(editFingerprint(first), editFingerprint(second))
    }
}
