package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.RoundingMode
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.TextRef
import com.shettydev.cardfolio.finance.AccountBalance
import com.shettydev.cardfolio.finance.BalanceProvider
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileBalances
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Reads the selected connection's cached accounts. The cache status is part of the balance label
 * so a card never presents stale remote data as a fresh total.
 */
class WealthfolioBalanceProvider(
    private val dao: RemoteDao,
    private val refreshAction: suspend (String) -> Unit,
) : BalanceProvider {
    override fun observe(profileId: String): Flow<ProfileBalances> =
        remoteProfileBalances(dao.observeConnection(profileId)) { connectionId ->
            dao.observeAccounts(connectionId)
        }

    override suspend fun refresh(profileId: String): Result<ProfileBalances> = try {
        refreshAction(profileId)
        // A direct read avoids waiting forever while the selection row is rebuilt.
        Result.success(snapshot(profileId))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun snapshot(profileId: String): ProfileBalances {
        val connection = dao.connection(profileId) ?: return ProfileBalances(emptyMap())
        return profileBalances(connection, dao.accounts(connection.id))
    }
}

/** Maps cached account rows of one live connection to a profile snapshot. */
internal fun profileBalances(
    connection: RemoteConnectionEntity,
    accounts: List<RemoteAccountEntity>,
): ProfileBalances = ProfileBalances(
    accounts.associate { account -> account.accountId to account.toAccountBalance(connection) },
)

/** Always emits, including an empty snapshot when no connection is selected. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun remoteProfileBalances(
    connections: Flow<RemoteConnectionEntity?>,
    accountsFor: (connectionId: String) -> Flow<List<RemoteAccountEntity>>,
): Flow<ProfileBalances> = connections.flatMapLatest { connection ->
    if (connection == null) {
        flowOf(ProfileBalances(emptyMap()))
    } else {
        accountsFor(connection.id).map { accounts -> profileBalances(connection, accounts) }
    }
}

internal fun remoteValueType(valueType: String?): TextRef? {
    val raw = valueType?.trim().orEmpty()
    return when (raw) {
        "现金余额" -> TextRef.Resource(CardfolioResources.string.remote_value_cash)
        "原币现金余额" -> TextRef.Resource(CardfolioResources.string.remote_value_cash_original)
        "资产市值（不含现金）" -> TextRef.Resource(CardfolioResources.string.remote_value_securities)
        "资产总值（含现金）" -> TextRef.Resource(CardfolioResources.string.remote_value_total)
        "资产市值" -> TextRef.Resource(CardfolioResources.string.remote_value_market)
        "当前欠款" -> TextRef.Resource(CardfolioResources.string.remote_value_credit)
        else -> raw.takeIf { it.isNotEmpty() }?.let(TextRef::Raw)
    }
}

internal fun RemoteAccountEntity.toAccountBalance(connection: RemoteConnectionEntity): AccountBalance {
    val amount = runCatching {
        val value = requireNotNull(value).toBigDecimal()
        val digits = Platform.currencyFractionDigits(currency) ?: throw IllegalArgumentException("Invalid currency")
        require(digits >= 0)
        val minor = value.roundToDigitPositionAfterDecimalPoint(digits.toLong(), RoundingMode.ROUND_HALF_TO_EVEN)
            .moveDecimalPoint(digits.toLong()).longValue(true)
        Money.fromMinorUnits(minor, currency)
    }.getOrNull()
    val label = remoteValueType(valueType)
    val note = if (connection.authMode != "REST" && type in setOf("SECURITIES", "CRYPTOCURRENCY") && value != null) {
        TextRef.Resource(CardfolioResources.string.remote_value_securities_unsupported)
    } else null
    val unavailable = when {
        value == null && type in setOf("SECURITIES", "CRYPTOCURRENCY") && connection.authMode == "REST" ->
            TextRef.Resource(CardfolioResources.string.balance_valuation_unavailable)
        value == null && type == "CREDIT_CARD" -> TextRef.Resource(CardfolioResources.string.remote_value_credit_unsupported)
        else -> null
    }
    return AccountBalance(
        accountId = accountId,
        accountName = name,
        amount = amount,
        label = label,
        note = note,
        unavailable = unavailable,
        syncedAt = cachedAt,
        dataTime = updatedAt,
    )
}
