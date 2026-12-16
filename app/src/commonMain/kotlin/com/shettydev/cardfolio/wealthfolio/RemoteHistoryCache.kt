package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.Platform
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

internal data class RemoteHistoryRead(val accounts: List<RemoteAccountHistory>, val cachedAt: Long? = null) {
    fun refreshStart(start: LocalDate, end: LocalDate): LocalDate {
        var refresh = maxOf(start, end.plus(-6, DateTimeUnit.DAY))
        for (account in accounts) {
            var expected = start
            for (point in account.points) {
                if (expected >= refresh || point.date != expected || point.status != RemoteValueStatus.COMPLETE) break
                expected = expected.plus(1, DateTimeUnit.DAY)
            }
            refresh = expected
        }
        return refresh
    }

    fun mergeTail(fresh: List<RemoteAccountHistory>, start: LocalDate): List<RemoteAccountHistory> {
        val previous = accounts.associateBy { it.accountId }
        return fresh.map { account ->
            val prefix = previous.getValue(account.accountId).points.takeWhile { it.date < start }
            account.copy(points = prefix + account.points.filter { it.date >= start })
        }
    }
}

internal class RemoteHistoryCache(private val root: Path) {
    private val fs = FileSystem.SYSTEM
    private fun key(value: String) = value.encodeUtf8().sha256().hex()
    private fun directory(id: String) = root / "remote-history-v1" / key(id)
    private fun file(connection: RemoteConnectionEntity, account: String, currency: String): Path {
        val identity = JsonArray(listOf(connection.profileId, connection.url, connection.remoteProfileId, account, currency).map { JsonPrimitive(it) })
        return directory(connection.id) / key(identity.toString())
    }

    private data class Day(val point: RemoteValuationPoint, val fetchedAt: Long)

    private fun read(path: Path): List<Day> = try {
        fs.read(path) {
            Json.parseToJsonElement(readUtf8()).jsonArray.map { row ->
                val fields = row.jsonArray
                Day(RemoteValuationPoint(
                    LocalDate.parse(fields[0].jsonPrimitive.content),
                    fields[1].jsonPrimitive.content.toBigDecimal(),
                    RemoteValueStatus.valueOf(fields[2].jsonPrimitive.content),
                    fields[3].jsonPrimitive.contentOrNull,
                ), fields[4].jsonPrimitive.long)
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun save(connection: RemoteConnectionEntity, accounts: List<RemoteAccountHistory>, start: LocalDate, end: LocalDate, now: Long) {
        val earliest = end.plus(-364, DateTimeUnit.DAY)
        for (account in accounts) {
            val path = file(connection, account.accountId, account.currency)
            val temp = directory(connection.id) / "${path.name}.tmp"
            try {
                val days = read(path).filter { it.point.date >= earliest && it.point.date < start }.toMutableList()
                account.points.filter { it.date in start..end }.mapTo(days) { Day(it, now) }
                val rows = buildJsonArray {
                    for ((point, time) in days) addJsonArray {
                        add(point.date.toString())
                        add(point.totalValue.toPlainString())
                        add(point.status.name)
                        add(JsonPrimitive(point.calculatedAt))
                        add(time)
                    }
                }
                fs.createDirectories(directory(connection.id))
                fs.write(temp) { writeUtf8(rows.toString()) }
                fs.atomicMove(temp, path)
            } catch (_: okio.IOException) {
                runCatching { fs.delete(temp) }
            }
        }
    }

    fun load(connection: RemoteConnectionEntity, currencies: Map<String, String>, start: LocalDate, end: LocalDate): RemoteHistoryRead? {
        var oldest = Long.MAX_VALUE
        val accounts = currencies.map { (id, currency) ->
            var latest = Long.MIN_VALUE
            val points = read(file(connection, id, currency)).mapNotNull { day ->
                if (day.point.date !in start..end) return@mapNotNull null
                latest = maxOf(latest, day.fetchedAt)
                day.point
            }
            if (points.isEmpty()) return null
            oldest = minOf(oldest, latest)
            RemoteAccountHistory(id, currency, points.sortedBy { it.date })
        }
        return RemoteHistoryRead(accounts, oldest)
    }

    companion object {
        val shared by lazy { RemoteHistoryCache(Platform.cacheDir.toPath()) }
        val lock = kotlinx.coroutines.sync.Mutex()
        suspend fun clear(id: String) {
            lock.lock()
            try {
                runCatching { shared.fs.deleteRecursively(shared.directory(id)) }
            } finally {
                lock.unlock()
            }
        }
    }
}
