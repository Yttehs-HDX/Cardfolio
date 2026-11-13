package com.shettydev.cardfolio

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.backup.PortableRestorePrototype
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

data class ProfileSelection(val profiles: List<ProfileEntity> = emptyList(), val current: ProfileEntity? = null, val ready: Boolean = false)

class ProfileController(private val app: Application) : AndroidViewModel(app) {
    private val db = AppStorage.openDatabase(app)
    private val dao = db.walletDao()
    private val errorState = MutableStateFlow<String?>(null)
    private val busyState = MutableStateFlow(false)
    private val ready = MutableStateFlow(false)
    val busy = busyState.asStateFlow()
    val error = errorState.asStateFlow()
    val selection = combine(dao.profiles(), app.settings.data, ready) { profiles, preferences, ready ->
        if (!ready) ProfileSelection()
        else {
            val requested = preferences[CURRENT_PROFILE]
            ProfileSelection(
                profiles = profiles,
                current = profiles.firstOrNull { it.id == requested } ?: profiles.firstOrNull(),
                ready = true,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ProfileSelection())
    init {
        viewModelScope.launch {
            try { PortableRestorePrototype.recoverPendingRestore(app, db, app.settings) }
            catch (failure: CancellationException) { throw failure }
            catch (_: Exception) { }
            ready.value = true
        }
    }

    private fun name(value: String): String {
        val result = value.trim()
        require(result.isNotEmpty() && result.length <= 60 && result.none(Char::isISOControl)) {
            AppLocale.text(app, R.string.error_name_invalid)
        }
        return result
    }
    fun create(value: String) = action {
        val id = UUID.randomUUID().toString()
        DataSafetyCoordinator.locked {
            dao.insertProfile(Profile(id, name(value)).toEntity())
            app.settings.edit { it[CURRENT_PROFILE] = id }
        }
        selection.first { it.current?.id == id }
    }
    fun rename(id: String, value: String) = action { dao.renameProfile(id, name(value)) }
    fun select(id: String) = action {
        DataSafetyCoordinator.locked {
            require(dao.profile(id).first() != null) { AppLocale.text(app, R.string.error_profile_missing) }
            app.settings.edit { it[CURRENT_PROFILE] = id }
        }
        selection.first { it.current?.id == id }
    }
    fun delete(id: String) = action {
        val profiles = dao.profiles().first()
        require(profiles.size > 1) { AppLocale.text(app, R.string.error_at_least_one_profile) }
        require(profiles.any { it.id == id }) { AppLocale.text(app, R.string.error_profile_missing) }
        val remaining = profiles.filterNot { it.id == id }
        DataSafetyCoordinator.locked {
            if (app.settings.data.first()[CURRENT_PROFILE] == id) {
                app.settings.edit { it[CURRENT_PROFILE] = remaining.first().id }
            }
            deleteProfileData(app, db, id, AppStorage.secrets(app))
        }
        selection.first { state -> state.profiles.none { it.id == id } && state.current != null }
    }
    fun clearError() { errorState.value = null }
    private fun action(block: suspend () -> Unit) {
        if (busyState.value) return
        busyState.value = true
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errorState.value = e.message ?: AppLocale.text(app, R.string.error_generic) }
            finally { busyState.value = false }
        }
    }
    override fun onCleared() { db.close() }
}

class ProfileViewModelFactory(private val app: Application, private val profileId: String, private val isRemote: Boolean = false) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val savedState = runCatching { extras.createSavedStateHandle() }.getOrElse { SavedStateHandle() }
        return when (modelClass) {
            WalletViewModel::class.java -> WalletViewModel(app, profileId, isRemote)
            AccountViewModel::class.java -> AccountViewModel(app, profileId, savedState)
            LedgerViewModel::class.java -> LedgerViewModel(app, profileId, savedState)
            BalanceManagementViewModel::class.java -> BalanceManagementViewModel(app, profileId, savedState)
            else -> error("Unknown ViewModel: $modelClass")
        } as T
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = create(modelClass, CreationExtras.Empty)
}
