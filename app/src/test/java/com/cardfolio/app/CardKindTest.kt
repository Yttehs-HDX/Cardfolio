package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardKindTest {
    @Test fun everyRoleCombinationRoundTripsThroughStorage() {
        listOf(
            setOf(CardRole.PAYMENT),
            setOf(CardRole.ACCOUNT),
            setOf(CardRole.TRANSIT),
            setOf(CardRole.PAYMENT, CardRole.ACCOUNT),
            setOf(CardRole.PAYMENT, CardRole.TRANSIT),
            setOf(CardRole.ACCOUNT, CardRole.TRANSIT),
            CardRole.entries.toSet(),
        ).forEach { roles ->
            val kind = checkNotNull(CardKind.of(roles))
            assertEquals(kind, CardKind.fromStorage(kind.name))
        }
    }

    @Test fun legacyBothValueKeepsWorking() {
        assertEquals(CardKind.BOTH, CardKind.fromStorage("BOTH"))
        assertEquals("消费卡 · 账户卡", CardKind.fromStorage("BOTH").label)
        assertEquals(CardKind.PAYMENT, CardKind.fromStorage("UNKNOWN"))
    }

    @Test fun transitCardIsLabelledAndKeepsItsNetwork() {
        assertEquals("交通卡", CardKind.TRANSIT.label)
        assertEquals("消费卡 · 账户卡 · 交通卡", CardKind.ALL.label)
        assertTrue(CardKind.TRANSIT.acceptsNetwork)
        assertTrue(CardKind.ACCOUNT_TRANSIT.acceptsNetwork)
        assertFalse(CardKind.ACCOUNT.acceptsNetwork)
    }

    @Test fun toggleCannotRemoveTheLastRole() {
        assertEquals(CardKind.TRANSIT, CardKind.TRANSIT.toggle(CardRole.TRANSIT))
        assertEquals(CardKind.PAYMENT_TRANSIT, CardKind.TRANSIT.toggle(CardRole.PAYMENT))
        assertEquals(CardKind.PAYMENT, CardKind.BOTH.toggle(CardRole.ACCOUNT))
    }

    @Test fun onlyTheTopTwoPublishedTiersArePremium() {
        assertTrue(isPremiumCardTier("World Elite", listOf("Mastercard")))
        assertTrue(isPremiumCardTier("World", listOf("Mastercard")))
        assertFalse(isPremiumCardTier("Platinum", listOf("Mastercard")))
        assertTrue(isPremiumCardTier("钻石卡", networkTokens("银联, Visa")))
        assertFalse(isPremiumCardTier("金卡", networkTokens("银联")))
        assertFalse(isPremiumCardTier("World", emptyList()))
        assertFalse(isPremiumCardTier(null, listOf("Mastercard")))
    }

    @Test fun networkTiersRoundTripAndFallBackToTheLegacyTier() {
        val encoded = encodeNetworkTiers(mapOf("Visa" to "Signature", "Mastercard" to "World"))
        assertEquals("""{"Mastercard":"World","Visa":"Signature"}""", encoded)
        assertEquals(mapOf("Mastercard" to "World", "Visa" to "Signature"), decodeNetworkTiers(encoded))
        assertTrue(decodeNetworkTiers("not json").isEmpty())
        assertNull(encodeNetworkTiers(emptyMap()))
        assertEquals(mapOf("Mastercard" to "World", "Visa" to "Signature"), decodeNetworkTiers(encoded))
        assertEquals(
            mapOf("Mastercard" to "World"),
            resolveNetworkTiers(null, "World", "Mastercard, Visa"),
        )
        assertTrue(resolveNetworkTiers(null, "World", null).isEmpty())
    }

    @Test fun tierSanitizingKeepsOnlySelectedNetworks() {
        val tiers = mapOf("Mastercard" to "World", "Visa" to "Signature")
        assertEquals(mapOf("Mastercard" to "World"), sanitizeNetworkTiers(tiers, listOf("Mastercard")))
        assertTrue(sanitizeNetworkTiers(tiers, emptyList()).isEmpty())
    }
}
