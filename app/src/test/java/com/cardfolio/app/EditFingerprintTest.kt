package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EditFingerprintTest {
    private val card = DisplayCard(WalletEntry("entry", "face", "a", "bc", ""), CardFace("face", "/image"))

    @Test fun framesTextFieldsAndTracksCardChanges() {
        assertEquals(editFingerprint(card), editFingerprint(card.copy(showBalance = true)))
        assertNotEquals(editFingerprint(card), editFingerprint(card.copy(entry = card.entry.copy(name = "ab", description = "c"))))
        assertNotEquals(editFingerprint(card), editFingerprint(card.copy(face = card.face.copy(zoom = 2f))))
        assertNotEquals(editFingerprint(card), editFingerprint(card.copy(face = card.face.copy(imagePath = "/other"))))
    }

    @Test fun preservesExactUtf16CodeUnits() {
        val first = card.copy(entry = card.entry.copy(name = "\uD800"))
        val second = card.copy(entry = card.entry.copy(name = "\uD801"))
        assertNotEquals(editFingerprint(first), editFingerprint(second))
    }
}
