package com.shettydev.cardfolio.wealthfolio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.AppStorage
import com.shettydev.cardfolio.R
import com.shettydev.cardfolio.WalletDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppStorage.openDatabase(app)
    private val repo = RemoteRepository(app, db)
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    private val _refreshing = MutableStateFlow(false); val refreshing = _refreshing.asStateFlow()
    private var refreshJob: Job? = null
    private val _error = MutableStateFlow<String?>(null); val error = _error.asStateFlow()
    private val _refreshedProfile = MutableStateFlow<String?>(null); val refreshedProfile = _refreshedProfile.asStateFlow()
    private val _createdProfile = MutableStateFlow<String?>(null); val createdProfile = _createdProfile.asStateFlow()
    private val _addedConnection = MutableStateFlow<String?>(null); val addedConnection = _addedConnection.asStateFlow()
    private val _updatedConnection = MutableStateFlow<String?>(null); val updatedConnection = _updatedConnection.asStateFlow()
    private val _restProfiles = MutableStateFlow<List<RemoteProfile>>(emptyList()); val restProfiles = _restProfiles.asStateFlow()
    private val _restProfilesLoaded = MutableStateFlow(false); val restProfilesLoaded = _restProfilesLoaded.asStateFlow()
    fun connection(profileId: String) = db.remoteDao().observeConnection(profileId)
    fun connections(profileId: String) = db.remoteDao().observeConnections(profileId)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun accounts(profileId: String) = connection(profileId).flatMapLatest { c -> if (c == null) flowOf(emptyList()) else db.remoteDao().observeAccounts(c.id) }
    fun create(name: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean) = action {
        _createdProfile.value = repo.create(name, url, remoteProfileId, token, skipTls)
    }
    fun discoverRestProfiles(url: String, password: String, skipTls: Boolean) = action {
        _restProfiles.value = emptyList(); _restProfilesLoaded.value = false
        _restProfiles.value = repo.discoverProfiles(url, password, skipTls)
        _restProfilesLoaded.value = true
    }
    fun clearRestProfiles() { _restProfiles.value = emptyList(); _restProfilesLoaded.value = false }
    fun createRest(name: String, url: String, profile: RemoteProfile, password: String, proof: String?, skipTls: Boolean) = action {
        _createdProfile.value = repo.createRest(name, url, profile, password, proof, skipTls)
    }
    fun refresh(profileId: String) {
        if (_busy.value || _refreshing.value) return
        _refreshing.value = true; _error.value = null
        refreshJob = viewModelScope.launch {
            try { repo.refresh(profileId); _refreshedProfile.value = profileId }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (isActive) _error.value = errorText(e) }
            finally { _refreshing.value = false }
        }
    }
    fun reauthenticate(profileId: String, token: String) { refreshJob?.cancel(); action { repo.reauthenticate(profileId, token) } }
    fun reauthenticateRest(profileId: String, password: String, proof: String?) { refreshJob?.cancel(); action { repo.reauthenticateRest(profileId, password, proof) } }
    fun select(profileId: String, connectionId: String) { refreshJob?.cancel(); action { repo.select(profileId, connectionId); _refreshedProfile.value = null } }
    fun deleteConnection(profileId: String, connectionId: String) { refreshJob?.cancel(); action { repo.deleteConnection(profileId, connectionId); _refreshedProfile.value = null } }
    fun addRemoteProfile(profileId: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean) {
        refreshJob?.cancel()
        action { val id = repo.addRemoteProfile(profileId, url, remoteProfileId, token, skipTls); _refreshedProfile.value = null; _addedConnection.value = id }
    }
    fun addRestProfile(profileId: String, url: String, profile: RemoteProfile, password: String, proof: String?, skipTls: Boolean) {
        refreshJob?.cancel()
        action { val id = repo.addRestProfile(profileId, url, profile, password, proof, skipTls); _refreshedProfile.value = null; _addedConnection.value = id }
    }
    fun updateConnection(profileId: String, connectionId: String, url: String, skipTls: Boolean, credential: String?, proof: String?) {
        refreshJob?.cancel()
        action { repo.updateConnection(profileId, connectionId, url, skipTls, credential, proof); _refreshedProfile.value = profileId; _updatedConnection.value = connectionId }
    }
    fun consumeCreatedProfile() { _createdProfile.value = null }
    fun consumeAddedConnection() { _addedConnection.value = null }
    fun consumeUpdatedConnection() { _updatedConnection.value = null }
    fun clearError() { _error.value = null }
    private fun errorText(error: Throwable): String = when (error) {
        is RemoteInputException -> AppLocale.text(getApplication(), error.messageRes)
        is WealthfolioException -> AppLocale.text(getApplication(), error.reason.messageRes)
        else -> error.message ?: AppLocale.text(getApplication(), R.string.remote_error_generic)
    }

    private fun action(block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true; _error.value = null
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = errorText(e) }
            finally { _busy.value = false }
        }
    }
    override fun onCleared() { db.close() }
}
