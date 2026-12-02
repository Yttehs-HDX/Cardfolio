package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.withTransaction
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository

internal suspend fun createAccountWithCard(
    db: WalletDatabase,
    accounts: RoomFinancialAccountRepository,
    platform: PlatformServices,
    profileId: String,
    draft: AccountDraft,
    currency: String,
): FinancialAccount {
    return DataSafetyCoordinator.locked {
        db.withTransaction {
            val created = accounts.createAccount(profileId, draft.name.trim(), draft.category, draft.kind, currency, draft.note.trim())
            AccountCardCreator(db, platform).createWhileLocked(profileId, created.id, created.name)
            created
        }
    }
}
