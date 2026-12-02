package com.shettydev.cardfolio

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.fx.FxRates
import com.shettydev.cardfolio.fx.convertMoney

/**
 * The currency holding the largest summed balance among a card's accounts. Used as the card's
 * own currency when it has not been chosen explicitly; ties fall back to the alphabetical code.
 * Amounts are compared in major units so currencies with different minor-unit scales stay
 * comparable without inventing an exchange rate.
 */
internal fun dominantCurrency(parts: List<CardBalancePart>): String? =
    parts.mapNotNull { it.amount }
        .groupBy { it.currencyCode }
        .mapNotNull { (code, amounts) -> sumMoney(amounts)?.let { code to it } }
        .sortedWith(
            compareByDescending<Pair<String, Money>> { money -> majorUnits(money.second) }
                .thenBy { it.first }
        )
        .firstOrNull()
        ?.first

private fun majorUnits(money: Money): BigDecimal =
    money.minorUnits.toBigDecimal().moveDecimalPoint(-money.scale.toLong())

/** The card's own currency, never the global primary currency. */
internal fun cardCurrency(card: DisplayCard, parts: List<CardBalancePart>?, fallback: String): String =
    card.displayCurrency?.takeIf { it.isNotBlank() } ?: dominantCurrency(parts.orEmpty()) ?: fallback

/** One bound account the card cannot value: [reason] is what upstream said is missing, if known. */
data class MissingBalanceAccount(val accountName: String, val reason: TextRef? = null)

/** One account's contribution to a card face. */
internal data class CardBalancePart(
    val accountId: String,
    val accountName: String,
    val amount: Money?,
    val archived: Boolean = false,
    val label: TextRef? = null,
    val note: TextRef? = null,
    val unavailable: TextRef? = null,
    val loading: Boolean = false,
    val syncedAt: Long? = null,
    val dataTime: String? = null,
    val identity: AccountIdentity? = null,
)

/**
 * Combines every bound account into one card balance.
 *
 * Accounts may hold different currencies. The card face always shows one total converted to
 * [targetCurrency]; [CardBalance.perCurrency] keeps the untouched per-currency totals for the
 * card detail page. An account without a usable amount is named in [CardBalance.missingAccounts]
 * but never turns the remaining convertible accounts into a list of currencies. Only when no rate
 * can be had for a multi-currency card does it fall back to per-currency subtotals instead of
 * inventing a total. User-visible labels stay as [TextRef]s so the presentation layer resolves them
 * in the active app language.
 */
internal fun aggregateCardBalance(
    parts: List<CardBalancePart>,
    targetCurrency: String?,
    rates: FxRates?,
    ratesPending: Boolean = false,
): CardBalance? {
    if (parts.isEmpty()) return null
    val single = parts.size == 1
    val count = TextRef.Quantity(CardfolioResources.plurals.accounts_count, parts.size)
    val statuses = parts.mapNotNull { it.label }.distinct()
    val notes = parts.mapNotNull { it.note }.distinct()
    val unavailable = parts.mapNotNull { it.unavailable }.distinct()
    val accountName = if (single) {
        parts.single().accountName
    } else {
        parts.first().accountName.takeIf { it.isNotBlank() } ?: parts.first().accountId
    }
    val archived = parts.all { it.archived }
    val syncedAt = parts.mapNotNull { it.syncedAt }.maxOrNull()
    val dataTime = parts.mapNotNull { it.dataTime }.distinct().singleOrNull()
    fun label(extra: List<TextRef> = emptyList()): List<TextRef> =
        if (single) (listOfNotNull(parts.single().label) + extra).distinct()
        else (listOf(count) + statuses + extra).distinct()
    fun noteText(extra: List<TextRef> = emptyList()): List<TextRef> =
        (notes + extra).distinct()

    if (parts.any { it.loading && it.amount == null }) {
        return CardBalance(
            accountName = accountName,
            amount = null,
            archived = archived,
            loading = true,
            label = label(),
            syncedAt = syncedAt,
            note = noteText(),
            unavailable = unavailable,
            dataTime = dataTime,
        )
    }

    val amounts = parts.map { it.amount }
    val present = amounts.filterNotNull()
    val perCurrency = subtotals(present)
    val missing = parts.filter { it.amount == null }
    // A missing account never erases the usable ones and is never counted as zero. Its name and
    // the reason upstream gave are carried structurally in [CardBalance.missingAccounts] so the
    // presentation layer can mark an incomplete amount and name what is missing.
    val missingAccounts = missing.map {
        MissingBalanceAccount(it.accountName.ifBlank { it.accountId }, it.unavailable)
    }
    val missingNotes: List<TextRef> = if (missingAccounts.isEmpty()) emptyList() else {
        listOf(TextRef.Resource(CardfolioResources.string.balance_partial_unavailable, listOf(missingAccounts.joinToString(", ") { it.accountName })))
    }

    if (present.isEmpty()) {
        return CardBalance(
            accountName = accountName,
            amount = null,
            archived = archived,
            label = label(),
            syncedAt = syncedAt,
            note = noteText(missingNotes),
            unavailable = unavailable,
            dataTime = dataTime,
            missingAccounts = missingAccounts,
        )
    }

    val currencies = present.map { it.currencyCode }.distinct()
    val target = targetCurrency?.takeIf { it.isNotBlank() }

    if (target != null) {
        val converted = if (currencies.size == 1 && currencies.single() == target) {
            perCurrency
        } else {
            rates?.let { snapshot -> perCurrency.map { convertMoney(it, target, snapshot) } }
        }
        if (converted != null && converted.none { it == null }) {
            val total = sumMoney(converted.filterNotNull())
            if (total != null) {
                val convertedSome = currencies.any { it != target }
                return CardBalance(
                    accountName = accountName,
                    amount = total,
                    archived = archived,
                    label = label(),
                    syncedAt = syncedAt,
                    note = noteText(
                        listOfNotNull(if (convertedSome) TextRef.Resource(CardfolioResources.string.balance_converted) else null) + missingNotes
                    ),
                    unavailable = unavailable,
                    dataTime = dataTime,
                    converted = convertedSome,
                    perCurrency = perCurrency,
                    missingAccounts = missingAccounts,
                )
            }
        }
    }

    // No usable target rate (or the user has not picked a primary currency yet).
    if (currencies.size == 1) {
        val total = sumMoney(present)
        val missingRate = target != null && target != currencies.single()
        return CardBalance(
            accountName = accountName,
            amount = total,
            archived = archived,
            label = label(),
            syncedAt = syncedAt,
            note = noteText(
                listOfNotNull(
                    if (missingRate) {
                        TextRef.Resource(if (ratesPending) CardfolioResources.string.balance_rate_loading else CardfolioResources.string.balance_missing_rate_original)
                    } else {
                        null
                    }
                ) + missingNotes
            ),
            unavailable = unavailable,
            dataTime = dataTime,
            subtotals = if (total == null) perCurrency else emptyList(),
            missingRate = missingRate,
            perCurrency = perCurrency,
            missingAccounts = missingAccounts,
        )
    }

    return CardBalance(
        accountName = accountName,
        amount = null,
        archived = archived,
        label = label(),
        syncedAt = syncedAt,
        note = noteText(
            missingNotes + TextRef.Resource(
                when {
                    target == null -> CardfolioResources.string.balance_per_currency
                    ratesPending -> CardfolioResources.string.balance_rate_loading
                    else -> CardfolioResources.string.balance_missing_rate_per_currency
                }
            )
        ),
        unavailable = unavailable,
        dataTime = dataTime,
        subtotals = perCurrency,
        missingRate = target != null,
        perCurrency = perCurrency,
        missingAccounts = missingAccounts,
    )
}

private fun subtotals(amounts: List<Money>): List<Money> = amounts
    .groupBy { it.currencyCode }
    .entries.sortedBy { it.key }.associate { it.key to it.value }
    .mapNotNull { (_, values) -> sumMoney(values) }

private fun sumMoney(amounts: List<Money>): Money? =
    try {
        amounts.reduceOrNull { total, amount -> total + amount }
    } catch (_: Exception) {
        null
    }

/**
 * Top-bar total. Every account is counted at most once even when several included cards bind it.
 * A card contributes only while it tracks its balance and is not opted out of the total.
 * Raw per-account amounts are summed per source currency and only then converted to
 * [primaryCurrency]; per-card display currencies never change the total.
 */
internal fun totalAccountBalance(
    cards: List<DisplayCard>,
    partsByEntry: Map<String, List<CardBalancePart>>,
    hidden: Boolean,
    primaryCurrency: String? = null,
    rates: FxRates? = null,
    ratesPending: Boolean = false,
): TextRef {
    if (hidden) return TextRef.Resource(CardfolioResources.string.state_balance_hidden)
    val visibleEntries = cards.asSequence()
        .filter { it.showBalance && it.includeInTotal }
        .map { it.entry.id }
        .toSet()
    val unique = LinkedHashMap<AccountIdentity, CardBalancePart>()
    for ((entryId, parts) in partsByEntry) {
        if (entryId !in visibleEntries) continue
        for (part in parts) {
            val identity = part.identity ?: AccountIdentity(
                source = AccountSource.MANUAL,
                profileId = "",
                connectionId = null,
                accountId = part.accountId,
            )
            if (identity !in unique) unique[identity] = part
        }
    }
    val active = unique.values.filterNot { it.archived }
    if (active.isEmpty()) return TextRef.Resource(CardfolioResources.string.balance_no_balance)
    if (active.any { it.amount == null }) return TextRef.Resource(CardfolioResources.string.balance_partial_unavailable_total)

    val totals = active.mapNotNull { it.amount }
        .groupBy { it.currencyCode }
        .entries.sortedBy { it.key }.associate { it.key to it.value }
        .mapValues { (_, values) -> sumMoney(values) }
    if (totals.values.any { it == null }) return TextRef.Resource(CardfolioResources.string.state_balance_unavailable)
    val sums = totals.mapValues { (_, total) -> requireNotNull(total) }
    if (sums.isEmpty()) return TextRef.Resource(CardfolioResources.string.balance_no_balance)

    val target = primaryCurrency?.takeIf { it.isNotBlank() }
    if (target != null && rates != null) {
        val converted = sums.mapValues { (_, total) -> convertMoney(total, target, rates) }
        if (converted.values.any { it == null }) return TextRef.Resource(CardfolioResources.string.balance_rate_unavailable)
        return sumMoney(converted.values.filterNotNull())?.let { TextRef.Amount(it) }
            ?: TextRef.Resource(CardfolioResources.string.state_balance_unavailable)
    }
    if (sums.size > 1) {
        return TextRef.Resource(
            when {
                target != null && rates == null && ratesPending -> CardfolioResources.string.balance_rate_loading
                target != null && rates == null -> CardfolioResources.string.balance_multi_currency_missing_rate
                else -> CardfolioResources.string.balance_multi_currency
            }
        )
    }
    val (currency, total) = sums.entries.single()
    if (target != null && rates == null && target != currency) {
        return TextRef.Resource(if (ratesPending) CardfolioResources.string.balance_rate_loading else CardfolioResources.string.balance_missing_rate)
    }
    return TextRef.Amount(total)
}
