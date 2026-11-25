package com.shettydev.cardfolio.backup

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportFileNameTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val newYork = ZoneId.of("America/New_York")

    @Test fun nameCarriesTheExportTimestampInSortableForm() {
        val createdAt = Instant.parse("2026-11-25T07:04:00Z").toEpochMilli()
        assertEquals("Cardfolio-2026-11-25-1504.cardfolio", exportFileName(createdAt, zone = shanghai))
    }

    @Test fun namesSortChronologicallyAsPlainStrings() {
        val earlier = exportFileName(Instant.parse("2026-11-25T07:04:00Z").toEpochMilli(), zone = shanghai)
        val later = exportFileName(Instant.parse("2026-11-25T07:05:00Z").toEpochMilli(), zone = shanghai)
        assertTrue(earlier < later)
    }

    @Test fun nameUsesLocalTimeWithoutColons() {
        val createdAt = Instant.parse("2026-01-02T23:59:00Z").toEpochMilli()
        val name = exportFileName(createdAt, zone = newYork)
        assertEquals("Cardfolio-2026-01-02-1859.cardfolio", name)
        assertFalse(name.contains(':'))
        assertFalse(name.contains('/'))
        assertFalse(name.contains(' '))
    }

    @Test fun fallbackUsesTheCurrentTimeWhenNoExportTimeExists() {
        val now = Instant.parse("2026-03-04T05:06:00Z").toEpochMilli()
        assertEquals("Cardfolio-2026-03-04-0506.cardfolio", exportFileName(null, now, ZoneId.of("UTC")))
    }

    @Test fun preparedExportTimeWinsOverTheCurrentTime() {
        val createdAt = Instant.parse("2026-03-04T05:06:00Z").toEpochMilli()
        val now = Instant.parse("2026-07-08T09:10:00Z").toEpochMilli()
        assertEquals("Cardfolio-2026-03-04-0506.cardfolio", exportFileName(createdAt, now, ZoneId.of("UTC")))
    }
}
