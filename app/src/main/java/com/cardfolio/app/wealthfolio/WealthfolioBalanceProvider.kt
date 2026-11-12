package com.cardfolio.app.wealthfolio

import com.cardfolio.app.finance.AccountBalance
import com.cardfolio.app.finance.BalanceProvider
import com.cardfolio.app.finance.Money
import com.cardfolio.app.finance.ProfileBalances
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
                    account.accountId to account.toBalance(connection)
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

    private fun RemoteAccountEntity.toBalance(connection: RemoteConnectionEntity): AccountBalance {
        val amount = runCatching {
            val value = requireNotNull(value).toBigDecimal()
            val digits = Currency.getInstance(currency).defaultFractionDigits
            require(digits >= 0)
            val minor = value.setScale(digits, RoundingMode.HALF_EVEN).movePointRight(digits).longValueExact()
            Money.fromMinorUnits(minor, currency)
        }.getOrNull()
        val cacheStatus = when {
            connection.lastFailure == "AUTH" -> "缓存（认证失败）"
            connection.lastFailure != null -> "缓存（刷新失败）"
            stale -> "未在本次结果中，显示缓存"
            else -> "缓存"
        }
        val label = listOfNotNull(valueType, cacheStatus).joinToString(" · ").ifEmpty { null }
        val note = if (connection.authMode != "REST" && type in setOf("SECURITIES", "CRYPTOCURRENCY") && value != null) {
            "资产市值暂不支持"
        } else null
        val unavailable = if (connection.authMode == "REST" && type in setOf("SECURITIES", "CRYPTOCURRENCY")) {
            "估值不可用"
        } else null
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
}
