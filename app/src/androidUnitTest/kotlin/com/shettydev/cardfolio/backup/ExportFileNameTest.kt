package com.shettydev.cardfolio.backup

import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportFileNameTest {
    private val shanghai = TimeZone.of("Asia/Shanghai")
    private val newYork = TimeZone.of("America/New_York")

    @Test fun nameCarriesTheExportTimestampInSortableForm() {
        val createdAt = Instant.parse("2026-11-25T07:04:00Z").toEpochMilliseconds()
        assertEquals("Cardfolio-2026-11-25-1504.cardfolio", exportFileName(createdAt, zone = shanghai))
    }

    @Test fun namesSortChronologicallyAsPlainStrings() {
        val earlier = exportFileName(Instant.parse("2026-11-25T07:04:00Z").toEpochMilliseconds(), zone = shanghai)
        val later = exportFileName(Instant.parse("2026-11-25T07:05:00Z").toEpochMilliseconds(), zone = shanghai)
        assertTrue(earlier < later)
    }

    @Test fun nameUsesLocalTimeWithoutColons() {
        val createdAt = Instant.parse("2026-01-02T23:59:00Z").toEpochMilliseconds()
        val name = exportFileName(createdAt, zone = newYork)
        assertEquals("Cardfolio-2026-01-02-1859.cardfolio", name)
        assertFalse(name.contains(':'))
        assertFalse(name.contains('/'))
        assertFalse(name.contains(' '))
    }

    @Test fun fallbackUsesTheCurrentTimeWhenNoExportTimeExists() {
        val now = Instant.parse("2026-03-04T05:06:00Z").toEpochMilliseconds()
        assertEquals("Cardfolio-2026-03-04-0506.cardfolio", exportFileName(null, now, TimeZone.of("UTC")))
    }

    @Test fun preparedExportTimeWinsOverTheCurrentTime() {
        val createdAt = Instant.parse("2026-03-04T05:06:00Z").toEpochMilliseconds()
        val now = Instant.parse("2026-07-08T09:10:00Z").toEpochMilliseconds()
        assertEquals("Cardfolio-2026-03-04-0506.cardfolio", exportFileName(createdAt, now, TimeZone.of("UTC")))
    }
}
