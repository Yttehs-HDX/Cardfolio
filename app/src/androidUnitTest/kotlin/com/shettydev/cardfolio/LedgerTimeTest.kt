package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone

class LedgerTimeTest {
    @Test fun canonicalTimeRoundTripsInTheDeviceZone() {
        val previous = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
            val instant = Instant.parse("2026-11-13T02:03:04Z")
            val text = ledgerTime(instant)
            assertEquals("2026-11-13 10:03:04", text)
            assertEquals(instant, parseLedgerTime(text))
        } finally {
            java.util.TimeZone.setDefault(previous)
        }
    }

    @Test fun nonexistentLocalTimeIsRejectedInsteadOfShifted() {
        val previous = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
            assertThrows(InvalidLedgerTimeException::class.java) {
                parseLedgerTime("2024-03-31 02:30:00")
            }
        } finally {
            java.util.TimeZone.setDefault(previous)
        }
    }

    @Test fun displayTimeIsDerivedFromTheSameInstant() {
        val previous = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
            val instant = Instant.parse("2026-11-13T02:03:04Z")
            assertEquals(TimeZone.of("Asia/Shanghai"), currentTimeZone())
            assertEquals(instant, parseLedgerTime(ledgerTime(instant)))
        } finally {
            java.util.TimeZone.setDefault(previous)
        }
    }
}
