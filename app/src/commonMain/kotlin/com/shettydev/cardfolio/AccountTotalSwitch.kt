package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource

internal fun manualAccountIdentity(profileId: String, accountId: String): AccountIdentity =
    AccountIdentity(AccountSource.MANUAL, profileId, null, accountId)

internal fun remoteAccountIdentity(profileId: String, connectionId: String, accountId: String): AccountIdentity =
    AccountIdentity(AccountSource.REMOTE, profileId, connectionId, accountId)

internal fun accountTotalSwitchTag(identity: AccountIdentity): String =
    "account-total-${identity.source.name.lowercase()}-${identity.connectionId.orEmpty()}-${identity.accountId}"

@Composable
internal fun AccountTotalSwitch(
    accountName: String,
    identity: AccountIdentity,
    excluded: Boolean,
    onIncludedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = accountName.ifBlank { identity.accountId } + " · " +
        stringResource(CardfolioResources.string.detail_include_in_total)
    LabeledSwitch(
        label = label,
        checked = !excluded,
        onCheckedChange = onIncludedChange,
        modifier = modifier.testTag(accountTotalSwitchTag(identity)),
    )
}
