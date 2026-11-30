package com.shettydev.cardfolio.backup

import java.time.ZoneId
import kotlinx.datetime.TimeZone

internal fun exportFileName(
    createdAt: Long?,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): String = exportFileName(createdAt, now, TimeZone.of(zone.id))
