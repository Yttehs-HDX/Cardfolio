package com.shettydev.cardfolio

sealed interface BalanceUiState {
    data object Unbound : BalanceUiState
    data object Hidden : BalanceUiState
    data object Loading : BalanceUiState
    data class Available(val balance: CardBalance) : BalanceUiState
    data object Error : BalanceUiState
}

fun balanceUiState(
    entryId: String,
    showBalance: Boolean,
    hideBalances: Boolean,
    state: WalletBalanceState,
    bound: Boolean? = null,
): BalanceUiState {
    if (hideBalances || !showBalance) return BalanceUiState.Hidden
    // A card without bindings has no balance source. Manual and Wealthfolio profiles behave
    // identically: it stays unbound instead of inheriting a profile-wide loading/error state.
    if (bound == false) return BalanceUiState.Unbound
    return when (state) {
        WalletBalanceState.Loading -> BalanceUiState.Loading
        WalletBalanceState.Error -> BalanceUiState.Error
        is WalletBalanceState.Ready -> {
            val balance = state.cards[entryId] ?: return BalanceUiState.Unbound
            if (balance.amount == null && balance.subtotals.isEmpty()) BalanceUiState.Error else BalanceUiState.Available(balance)
        }
    }
}
