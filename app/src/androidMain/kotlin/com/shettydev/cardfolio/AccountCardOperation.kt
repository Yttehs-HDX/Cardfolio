package com.shettydev.cardfolio

import android.content.Context
import androidx.room.withTransaction
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository

internal suspend fun createAccountWithCard(
    context: Context,
    db: WalletDatabase,
    accounts: RoomFinancialAccountRepository,
    profileId: String,
    draft: AccountDraft,
    currency: String
): FinancialAccount {
    return DataSafetyCoordinator.locked {
        db.withTransaction {
            val created = accounts.createAccount(profileId, draft.name.trim(), draft.category, draft.kind, currency, draft.note.trim())
            AccountCardCreator(context, db).createWhileLocked(profileId, created.id, created.name)
            created
        }
    }
}
