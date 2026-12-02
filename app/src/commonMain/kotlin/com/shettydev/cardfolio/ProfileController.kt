package com.shettydev.cardfolio

import com.benasher44.uuid.uuid4
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import com.shettydev.cardfolio.backup.PortableRestorePrototype
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
data class ProfileSelection(val profiles: List<ProfileEntity> = emptyList(), val current: ProfileEntity? = null, val ready: Boolean = false)

class ProfileController(private val appScope: AppScope) : ViewModel() {
    private val db = appScope.database
    private val dao = db.walletDao()
    private val errorState = MutableStateFlow<String?>(null)
    private val busyState = MutableStateFlow(false)
    private val ready = MutableStateFlow(false)
    val busy = busyState.asStateFlow()
    val error = errorState.asStateFlow()
    val selection = combine(dao.profiles(), appScope.settings.data, ready) { profiles, preferences, ready ->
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
            try { PortableRestorePrototype.recoverPendingRestore(appScope) }
            catch (failure: CancellationException) { throw failure }
            catch (_: Exception) { }
            ready.value = true
        }
    }

    private fun name(value: String): String {
        val result = value.trim()
        require(result.isNotEmpty() && result.length <= 60 && result.none(Char::isISOControl)) {
            AppLocale.text(CardfolioResources.string.error_name_invalid)
        }
        return result
    }
    fun create(value: String) = action {
        val id = uuid4().toString()
        DataSafetyCoordinator.locked {
            dao.insertProfile(Profile(id, name(value)).toEntity())
            appScope.settings.edit { it[CURRENT_PROFILE] = id }
        }
        selection.first { it.current?.id == id }
    }
    fun rename(id: String, value: String) = action { dao.renameProfile(id, name(value)) }
    fun select(id: String) = action {
        DataSafetyCoordinator.locked {
            require(dao.profile(id).first() != null) { AppLocale.text(CardfolioResources.string.error_profile_missing) }
            appScope.settings.edit { it[CURRENT_PROFILE] = id }
        }
        selection.first { it.current?.id == id }
    }
    fun delete(id: String) = action {
        val profiles = dao.profiles().first()
        require(profiles.size > 1) { AppLocale.text(CardfolioResources.string.error_at_least_one_profile) }
        require(profiles.any { it.id == id }) { AppLocale.text(CardfolioResources.string.error_profile_missing) }
        val remaining = profiles.filterNot { it.id == id }
        DataSafetyCoordinator.locked {
            if (appScope.settings.data.first()[CURRENT_PROFILE] == id) {
                appScope.settings.edit { it[CURRENT_PROFILE] = remaining.first().id }
            }
            deleteProfileData(db, id, appScope.credentials)
        }
        selection.first { state -> state.profiles.none { it.id == id } && state.current != null }
    }
    fun clearError() { errorState.value = null }
    private fun action(block: suspend () -> Unit) {
        if (busyState.value) return
        busyState.value = true
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errorState.value = e.message ?: AppLocale.text(CardfolioResources.string.error_generic) }
            finally { busyState.value = false }
        }
    }
}
