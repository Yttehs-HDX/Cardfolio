package com.shettydev.cardfolio

import com.shettydev.cardfolio.wealthfolio.CredentialStore
import com.shettydev.cardfolio.wealthfolio.RemoteHistoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import com.shettydev.cardfolio.withTransaction
import kotlinx.coroutines.withContext

/** The caller must hold DataSafetyCoordinator before starting this cross-resource operation. */
internal suspend fun deleteProfileData(db: WalletDatabase, profileId: String, credentials: CredentialStore) {
    val ids = db.withTransaction {
        val ids = db.remoteDao().listConnectionIds(profileId)
        check(db.walletDao().deleteProfile(profileId) == 1) { AppLocale.text(CardfolioResources.string.error_profile_missing) }
        ids
    }
    try { withContext(Dispatchers.Default) {
        ids.forEach { RemoteHistoryCache.clear(it) }
        ids.forEach(credentials::delete)
    } }
    catch (failure: CancellationException) { throw failure }
    catch (failure: Exception) { throw IllegalStateException(AppLocale.text(CardfolioResources.string.remote_error_connection_deleted_cleanup), failure) }
}
