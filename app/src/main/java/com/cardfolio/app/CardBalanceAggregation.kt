package com.cardfolio.app

import com.cardfolio.app.finance.Money
import com.cardfolio.app.fx.FxRates
import com.cardfolio.app.fx.convertMoney

/** One account's contribution to a card face. */
internal data class CardBalancePart(
    val accountId: String,
    val accountName: String,
    val amount: Money?,
    val archived: Boolean = false,
    val label: String? = null,
    val note: String? = null,
    val unavailable: String? = null,
    val loading: Boolean = false,
    val syncedAt: Long? = null,
    val dataTime: String? = null,
)

/**
 * Combines every bound account into one card balance.
 *
 * A single account keeps the historical [CardBalance] shape. Multiple accounts are summed only when
 * their currencies match or an explicit [displayCurrency] converts all of them; otherwise the card
 * shows per-currency subtotals and an explanatory note instead of a misleading total.
 */
internal fun aggregateCardBalance(
    parts: List<CardBalancePart>,
    displayCurrency: String?,
    rates: FxRates?,
): CardBalance? {
    if (parts.isEmpty()) return null
    if (parts.size == 1) {
        val part = parts.single()
        return CardBalance(
            accountName = part.accountName,
            amount = part.amount,
            archived = part.archived,
            loading = part.loading,
            label = part.label,
            syncedAt = part.syncedAt,
            note = part.note,
            unavailable = part.unavailable,
            dataTime = part.dataTime,
        )
    }

    val count = "${parts.size} 个账户"
    val statuses = parts.mapNotNull { it.label }.filter { it.isNotBlank() }.distinct()
    val notes = parts.mapNotNull { it.note }.filter { it.isNotBlank() }.distinct()
    val unavailable = parts.mapNotNull { it.unavailable }.filter { it.isNotBlank() }.distinct()
    val accountName = parts.first().accountName.takeIf { it.isNotBlank() }?.let { "$it 等 $count" } ?: count
    val archived = parts.all { it.archived }
    val syncedAt = parts.mapNotNull { it.syncedAt }.maxOrNull()
    val dataTime = parts.mapNotNull { it.dataTime }.distinct().singleOrNull()
    fun label(extra: List<String> = emptyList()): String =
        (listOf(count) + statuses + extra).filter { it.isNotBlank() }.joinToString(" · ")
    fun String?.orNull(): String? = this?.takeIf { it.isNotBlank() }
    fun noteText(extra: String? = null): String? =
        (notes + listOfNotNull(extra.orNull())).distinct().joinToString(" · ").orNull()

    if (parts.any { it.loading && it.amount == null }) {
        return CardBalance(
            accountName = accountName,
            amount = null,
            archived = archived,
            loading = true,
            label = label(),
            syncedAt = syncedAt,
            note = noteText(),
            unavailable = unavailable.joinToString(" · ").orNull(),
            dataTime = dataTime,
        )
    }

    val amounts = parts.map { it.amount }
    val missing = parts.filter { it.amount == null }
    if (missing.isNotEmpty()) {
        val subtotals = subtotals(amounts.filterNotNull())
        return CardBalance(
            accountName = accountName,
            amount = null,
            archived = archived,
            label = label(),
            syncedAt = syncedAt,
            note = noteText("部分账户不可用：" + missing.joinToString("、") { it.accountName.ifBlank { "账户" } }),
            unavailable = unavailable.joinToString(" · ").orNull(),
            dataTime = dataTime,
            subtotals = subtotals,
        )
    }

    val present = amounts.filterNotNull()
    val currencies = present.map { it.currencyCode }.distinct()
    if (currencies.size == 1 && (displayCurrency == null || displayCurrency == currencies.single())) {
        val total = sumMoney(present)
        return CardBalance(
            accountName = accountName,
            amount = total,
            archived = archived,
            label = label(),
            syncedAt = syncedAt,
            note = noteText(),
            unavailable = unavailable.joinToString(" · ").orNull(),
            dataTime = dataTime,
            subtotals = if (total == null) subtotals(present) else emptyList(),
        )
    }

    if (displayCurrency == null) {
        return CardBalance(
            accountName = accountName,
            amount = null,
            archived = archived,
            label = label(),
            syncedAt = syncedAt,
            note = noteText("请选择合计币种"),
            unavailable = unavailable.joinToString(" · ").orNull(),
            dataTime = dataTime,
            subtotals = subtotals(present),
        )
    }

    val target = displayCurrency
    val snapshot = rates ?: return mixedFallback(accountName, count, statuses, notes, unavailable, archived, syncedAt, dataTime, present)
    val converted = present.map { convertMoney(it, target, snapshot) }
    if (converted.any { it == null }) {
        return mixedFallback(accountName, count, statuses, notes, unavailable, archived, syncedAt, dataTime, present)
    }
    val convertedAmounts = converted.filterNotNull()
    val total = sumMoney(convertedAmounts)
    if (total == null) {
        return mixedFallback(accountName, count, statuses, notes, unavailable, archived, syncedAt, dataTime, present)
    }
    val conversionNote = "已按汇率折算" + if (rates?.stale == true) "（缓存汇率）" else ""
    return CardBalance(
        accountName = accountName,
        amount = total,
        archived = archived,
        label = label(),
        syncedAt = syncedAt,
        note = noteText(conversionNote),
        unavailable = unavailable.joinToString(" · ").orNull(),
        dataTime = dataTime,
        converted = true,
    )
}

private fun mixedFallback(
    accountName: String,
    count: String,
    statuses: List<String>,
    notes: List<String>,
    unavailable: List<String>,
    archived: Boolean,
    syncedAt: Long?,
    dataTime: String?,
    amounts: List<Money>,
): CardBalance = CardBalance(
    accountName = accountName,
    amount = null,
    archived = archived,
    label = (listOf(count) + statuses).filter { it.isNotBlank() }.joinToString(" · "),
    syncedAt = syncedAt,
    note = (notes + "汇率不可用，按币种显示").distinct().joinToString(" · "),
    unavailable = unavailable.joinToString(" · ").ifBlank { null },
    dataTime = dataTime,
    subtotals = subtotals(amounts),
)

private fun subtotals(amounts: List<Money>): List<Money> = amounts
    .groupBy { it.currencyCode }
    .toSortedMap()
    .mapNotNull { (_, values) -> sumMoney(values) }

private fun sumMoney(amounts: List<Money>): Money? =
    try {
        amounts.reduceOrNull { total, amount -> total + amount }
    } catch (_: Exception) {
        null
    }

/**
 * A single top-bar total for the cards whose balances are visible. Sums only when every
 * visible amount shares one currency; mixed currencies stay explicit instead of being
 * converted without the user's chosen target.
 */
internal fun totalCardBalance(
    cards: List<DisplayCard>,
    balances: Map<String, CardBalance>,
    hidden: Boolean,
): String {
    if (hidden) return "余额已隐藏"
    val amounts = cards
        .asSequence()
        .filter { it.showBalance }
        .mapNotNull { balances[it.entry.id] }
        .filterNot { it.archived }
        .mapNotNull { it.amount }
        .toList()
    if (amounts.isEmpty()) return "暂无余额"
    val currencies = amounts.map { it.currencyCode }.distinct()
    if (currencies.size > 1) return "多币种"
    return runCatching {
        amounts.drop(1).fold(amounts.first()) { total, amount -> total + amount }.format()
    }.getOrElse { "余额不可用" }
}
