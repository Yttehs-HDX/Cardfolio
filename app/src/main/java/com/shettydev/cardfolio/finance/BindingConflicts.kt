package com.shettydev.cardfolio.finance

/** Source of a bound balance account. Local and remote accounts never share an identity. */
enum class AccountSource { MANUAL, REMOTE }

/**
 * Identity of one account inside one profile. Remote accounts additionally carry their
 * connection id: two connections may expose the same remote account id for different data.
 */
data class AccountIdentity(
    val source: AccountSource,
    val profileId: String,
    val connectionId: String? = null,
    val accountId: String,
)

/** One account that is already bound to other cards in the current profile. */
data class BindingConflict(
    val identity: AccountIdentity,
    val accountName: String,
    val cardNames: List<String>,
)

/**
 * Raised inside the binding transaction when a newly added account is already bound to another
 * card and the caller has not confirmed exactly these conflicts. No row has been written yet.
 */
class DuplicateBindingException(val conflicts: List<BindingConflict>) : IllegalStateException(
    conflicts.joinToString("; ") { conflict ->
        val name = conflict.accountName.ifBlank { conflict.identity.accountId }
        val cards = conflict.cardNames.joinToString(", ").ifBlank { "other cards" }
        "$name already bound to $cards"
    }
)
