package com.shettydev.cardfolio

import androidx.lifecycle.SavedStateHandle
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.BalanceManagementMode
import com.shettydev.cardfolio.finance.TransactionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedStatePersistenceTest {
    @Test
    fun accountDraftRoundTripsThroughSavedState() {
        val handle = SavedStateHandle()
        val draft = AccountDraft(
            name = "旅行账户",
            category = AccountCategory.INVESTMENT,
            kind = AccountKind.LIABILITY,
            currency = "JPY",
            note = "仅用于测试",
            addCard = true,
        )

        persistAccountDraft(handle, "draft", draft)

        assertEquals(draft, restoreAccountDraft(handle, "draft"))
        assertNull(restoreAccountDraft(handle, "missing"))
    }

    @Test
    fun accountPageRoundTrips() {
        assertEquals(AccountPage.ListPage, decodeAccountPage(encodeAccountPage(AccountPage.ListPage)))
        assertEquals(AccountPage.Detail("abc"), decodeAccountPage(encodeAccountPage(AccountPage.Detail("abc"))))
        assertEquals(AccountPage.Edit("abc"), decodeAccountPage(encodeAccountPage(AccountPage.Edit("abc"))))
        assertEquals(AccountPage.Edit(null), decodeAccountPage(encodeAccountPage(AccountPage.Edit(null))))
        assertEquals(AccountPage.ListPage, decodeAccountPage("unknown"))
    }

    @Test
    fun ledgerDraftRoundTripsAndClears() {
        val handle = SavedStateHandle()
        val draft = LedgerDraft(
            id = "snapshot-1",
            kind = LedgerKind.EXPENSE,
            amount = "12.34",
            time = "2026-11-12 10:00:00",
            note = "午餐",
        )

        persistLedgerDraft(handle, draft)
        assertEquals(draft, restoreLedgerDraft(handle))

        persistLedgerDraft(handle, null)
        assertNull(restoreLedgerDraft(handle))
    }

    @Test
    fun balanceEntryDraftRoundTripsAndClears() {
        val handle = SavedStateHandle()
        val draft = BalanceEntryDraft(
            id = "transaction-1",
            accountId = "account-1",
            mode = BalanceManagementMode.TRANSACTION,
            transactionKind = TransactionKind.EXPENSE,
            amount = "12.34",
            time = "2026-11-12 10:00:00",
            description = "午餐",
        )

        persistBalanceEntryDraft(handle, draft)
        assertEquals(draft, restoreBalanceEntryDraft(handle))

        persistBalanceEntryDraft(handle, null)
        assertNull(restoreBalanceEntryDraft(handle))
    }
}
