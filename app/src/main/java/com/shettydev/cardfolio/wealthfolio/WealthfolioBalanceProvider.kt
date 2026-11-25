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
        remoteProfileBalances(dao.observeConnection(profileId)) { connectionId ->
            dao.observeAccounts(connectionId)
        }

    override suspend fun refresh(profileId: String): Result<ProfileBalances> = try {
        refreshAction(profileId)
        // A direct read, not observe(...).first(): `observe` stays silent while the selection row
        // is being rebuilt, so first() there could suspend forever and leave the UI spinning.
        Result.success(snapshot(profileId))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * The selected connection's cached accounts. No connection means the caller's profile has no
     * selected connection yet, so there is genuinely nothing to report.
     */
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
    accounts.associate { account -> account.accountId to account.toAccountBalance(connection) }
)

/**
 * The profile's balances, always emitting.
 *
 * A profile with no selected connection emits an empty snapshot instead of staying silent. Its
 * callers combine this flow with the card bindings and the local ledger, and `combine` waits for
 * every source: silence there leaves every card face and the top-bar total in Loading forever,
 * with no error and no way back. An empty snapshot is the same answer [snapshot] already gives for
 * this state, so it is the honest one. Bound accounts resolve to the "account missing" marker
 * rather than a false zero.
 */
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
        "现金余额" -> TextRef.Resource(R.string.remote_value_cash)
        "原币现金余额" -> TextRef.Resource(R.string.remote_value_cash_original)
        "资产市值（不含现金）" -> TextRef.Resource(R.string.remote_value_securities)
        "资产总值（含现金）" -> TextRef.Resource(R.string.remote_value_total)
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
        // REST account values come from /api/v1/valuations/latest. A securities account with no
        // row at all is cached as zero (no position to price), so a null value here means the row
        // existed but was incomplete; that stays unknown and is reported as such.
        value == null && type in setOf("SECURITIES", "CRYPTOCURRENCY") &&
            connection.authMode == "REST" -> TextRef.Resource(R.string.balance_valuation_unavailable)
        value == null && type == "CREDIT_CARD" -> TextRef.Resource(R.string.remote_value_credit_unsupported)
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
