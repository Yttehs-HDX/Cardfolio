package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class OrderingTest {
    @Test fun movesWithinBoundsWithoutLosingCards() {
        assertEquals(listOf("b", "c", "a"), moveCard(listOf("a", "b", "c"), "a", 9))
        assertEquals(listOf("c", "a", "b"), moveCard(listOf("a", "b", "c"), "c", -9))
    }
    @Test fun ignoresUnknownAndEmptyLists() {
        assertEquals(listOf("a"), moveCard(listOf("a"), "missing", 1))
        assertEquals(emptyList<String>(), moveCard(emptyList(), "a", 1))
    }
}
