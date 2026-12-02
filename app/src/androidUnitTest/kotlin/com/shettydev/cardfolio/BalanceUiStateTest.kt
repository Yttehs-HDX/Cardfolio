package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class BalanceUiStateTest {
    @Test fun visibilityAndFailuresDoNotMasqueradeAsZero() {
        val balance = CardBalance("Cash", Money.parse("12.34", "USD"), false)
        val ready = WalletBalanceState.Ready(mapOf("bound" to balance))
        assertEquals(BalanceUiState.Unbound, balanceUiState("other", true, false, ready))
        assertEquals(BalanceUiState.Hidden, balanceUiState("bound", false, false, ready))
        assertEquals(BalanceUiState.Hidden, balanceUiState("bound", true, true, ready))
        assertEquals(BalanceUiState.Available(balance), balanceUiState("bound", true, false, ready))
        assertEquals(BalanceUiState.Loading, balanceUiState("bound", true, false, WalletBalanceState.Loading))
        assertEquals(BalanceUiState.Error, balanceUiState("bound", true, false, WalletBalanceState.Error))
        assertEquals(BalanceUiState.Error, balanceUiState("bound", true, false, WalletBalanceState.Ready(mapOf("bound" to balance.copy(amount = null)))))
        // Unbound cards never inherit a profile-wide loading/error state.
        assertEquals(BalanceUiState.Unbound, balanceUiState("unbound", true, false, WalletBalanceState.Loading, bound = false))
        assertEquals(BalanceUiState.Unbound, balanceUiState("unbound", true, false, WalletBalanceState.Error, bound = false))
        assertEquals(BalanceUiState.Loading, balanceUiState("bound", true, false, WalletBalanceState.Loading, bound = true))
    }
}
