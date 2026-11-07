package com.cardfolio.app

import androidx.room.withTransaction
import com.cardfolio.app.wealthfolio.CredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** The caller must hold DataSafetyCoordinator before starting this cross-resource operation. */
internal suspend fun deleteProfileData(db: WalletDatabase, profileId: String, credentials: CredentialStore) {
    val ids = db.withTransaction {
        val ids = db.remoteDao().listConnectionIds(profileId)
        check(db.walletDao().deleteProfile(profileId) == 1) { "卡包不存在" }
        ids
    }
    try { withContext(Dispatchers.IO) { ids.forEach(credentials::delete) } }
    catch (failure: CancellationException) { throw failure }
    catch (failure: Exception) { throw IllegalStateException("卡包已删除，但本地凭据清理失败", failure) }
}
