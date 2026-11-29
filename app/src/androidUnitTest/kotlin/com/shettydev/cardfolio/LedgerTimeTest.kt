package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

class LedgerTimeTest {
    @Test fun canonicalTimeRoundTripsInTheDeviceZone() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            val instant = Instant.parse("2026-11-13T02:03:04Z")
            val text = ledgerTime(instant)
            assertEquals("2026-11-13 10:03:04", text)
            assertEquals(instant, parseLedgerTime(text))
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test fun nonexistentLocalTimeIsRejectedInsteadOfShifted() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            assertThrows(InvalidLedgerTimeException::class.java) {
                parseLedgerTime("2024-03-31 02:30:00")
            }
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test fun displayTimeIsDerivedFromTheSameInstant() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            val instant = Instant.parse("2026-11-13T02:03:04Z")
            assertEquals(ZoneId.of("Asia/Shanghai"), ZoneId.systemDefault())
            assertEquals(instant, parseLedgerTime(ledgerTime(instant)))
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
