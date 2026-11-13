package com.cardfolio.app

import android.content.Context
import androidx.room.withTransaction
import com.cardfolio.app.AppLocale
import com.cardfolio.app.R
import com.cardfolio.app.wealthfolio.CredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** The caller must hold DataSafetyCoordinator before starting this cross-resource operation. */
internal suspend fun deleteProfileData(context: Context, db: WalletDatabase, profileId: String, credentials: CredentialStore) {
    val ids = db.withTransaction {
        val ids = db.remoteDao().listConnectionIds(profileId)
        check(db.walletDao().deleteProfile(profileId) == 1) { AppLocale.text(context, R.string.error_profile_missing) }
        ids
    }
    try { withContext(Dispatchers.IO) { ids.forEach(credentials::delete) } }
    catch (failure: CancellationException) { throw failure }
    catch (failure: Exception) { throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_deleted_cleanup), failure) }
}
