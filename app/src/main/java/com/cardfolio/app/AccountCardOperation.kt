package com.cardfolio.app

import android.content.Context
import androidx.room.withTransaction
import com.cardfolio.app.finance.FinancialAccount
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository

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
