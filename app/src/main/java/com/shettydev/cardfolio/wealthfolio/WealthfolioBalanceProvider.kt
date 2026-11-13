package com.shettydev.cardfolio.wealthfolio

import com.shettydev.cardfolio.R
import com.shettydev.cardfolio.TextRef
import com.shettydev.cardfolio.finance.AccountBalance
import com.shettydev.cardfolio.finance.BalanceProvider
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileBalances
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.math.RoundingMode
import java.util.Currency

/**
 * Reads the selected connection's cached accounts. The cache status is part of the balance label
 * so a card never presents stale remote data as a fresh total.
 */
class WealthfolioBalanceProvider(
    private val dao: RemoteDao,
    private val refreshAction: suspend (String) -> Unit,
) : BalanceProvider {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observe(profileId: String): Flow<ProfileBalances> =
        dao.observeConnection(profileId).flatMapLatest { connection ->
            if (connection == null) flowOf(ProfileBalances(emptyMap()))
            else dao.observeAccounts(connection.id).map { accounts ->
                ProfileBalances(accounts.associate { account ->
                    account.accountId to account.toAccountBalance(connection)
                })
            }
        }

    override suspend fun refresh(profileId: String): Result<ProfileBalances> = try {
        refreshAction(profileId)
        Result.success(observe(profileId).first())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

}

internal fun remoteValueType(valueType: String?): TextRef? {
    val raw = valueType?.trim().orEmpty()
    return when (raw) {
        "现金余额" -> TextRef.Resource(R.string.remote_value_cash)
        "原币现金余额" -> TextRef.Resource(R.string.remote_value_cash_original)
        "资产市值（不含现金）" -> TextRef.Resource(R.string.remote_value_securities)
        "资产市值" -> TextRef.Resource(R.string.remote_value_market)
        "当前欠款" -> TextRef.Resource(R.string.remote_value_credit)
        else -> raw.takeIf { it.isNotEmpty() }?.let(TextRef::Raw)
    }
}

internal fun RemoteAccountEntity.toAccountBalance(connection: RemoteConnectionEntity): AccountBalance {
    val amount = runCatching {
        val value = requireNotNull(value).toBigDecimal()
        val digits = Currency.getInstance(currency).defaultFractionDigits
        require(digits >= 0)
        val minor = value.setScale(digits, RoundingMode.HALF_EVEN).movePointRight(digits).longValueExact()
        Money.fromMinorUnits(minor, currency)
    }.getOrNull()
    // Cache/debug state stays on the connection screen; card faces show only the
    // value type the user understands.
    val label = remoteValueType(valueType)
    val note = if (connection.authMode != "REST" && type in setOf("SECURITIES", "CRYPTOCURRENCY") && value != null) {
        TextRef.Resource(R.string.remote_value_securities_unsupported)
    } else null
    val unavailable = when {
        connection.authMode == "REST" && type in setOf("SECURITIES", "CRYPTOCURRENCY") ->
            TextRef.Resource(R.string.balance_valuation_unavailable)
        type == "CREDIT_CARD" && value == null -> TextRef.Resource(R.string.remote_value_credit_unsupported)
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
