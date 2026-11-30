package com.shettydev.cardfolio

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.Clock
import kotlinx.datetime.toLocalDateTime

internal fun currentTimeZone(): TimeZone = runCatching { TimeZone.of(Platform.timeZone()) }
    .getOrDefault(TimeZone.currentSystemDefault())

internal fun formatLocalDateTime(value: LocalDateTime): String = buildString {
    append(value.year.toString().padStart(4, '0'))
    append('-').append(value.monthNumber.toString().padStart(2, '0'))
    append('-').append(value.dayOfMonth.toString().padStart(2, '0'))
    append(' ').append(value.hour.toString().padStart(2, '0'))
    append(':').append(value.minute.toString().padStart(2, '0'))
    append(':').append(value.second.toString().padStart(2, '0'))
}

fun ledgerTime(value: Instant): String = formatLocalDateTime(value.toLocalDateTime(currentTimeZone()))

fun ledgerDisplayTime(value: Instant): String {
    val locale = AppLocale.currentLocale()
    val pattern = Platform.bestDatePattern("yMMMdHm", locale)
    return Platform.formatDate(value.toEpochMilliseconds(), pattern, locale)
}

internal fun parseLocalDateTimeOrNow(value: String): LocalDateTime =
    runCatching { parseLocalDateTime(value) }.getOrDefault(Clock.System.now().toLocalDateTime(currentTimeZone()))

internal fun parseLocalDateTime(value: String): LocalDateTime {
    val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2}) (\\d{2}):(\\d{2}):(\\d{2})$").matchEntire(value.trim())
        ?: throw IllegalArgumentException("Invalid local timestamp")
    val values = match.destructured.toList().map(String::toInt)
    val result = LocalDateTime(values[0], values[1], values[2], values[3], values[4], values[5])
    require(formatLocalDateTime(result) == value.trim()) { "Invalid local timestamp" }
    return result
}

internal fun formatDateAtMidnightUtc(date: LocalDate): Long =
    date.atTime(LocalTime(0, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds()

internal fun localDateAtMidnightUtc(epochMillis: Long): LocalDate =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.UTC).date

internal fun formatHistoryDate(date: LocalDate, locale: String, skeleton: String): String {
    val millis = date.atTime(LocalTime(0, 0)).toInstant(currentTimeZone()).toEpochMilliseconds()
    return Platform.formatDate(millis, Platform.bestDatePattern(skeleton, locale), locale)
}

internal fun formatHistoryReadTime(epochMillis: Long, locale: String): String =
    Platform.formatDate(epochMillis, Platform.bestDatePattern("MMMdHm", locale), locale)

internal fun LocalDate.plusDays(days: Int): LocalDate = plus(days, DateTimeUnit.DAY)
