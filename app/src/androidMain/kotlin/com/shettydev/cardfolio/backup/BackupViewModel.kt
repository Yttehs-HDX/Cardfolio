package com.shettydev.cardfolio.backup

import android.app.Application
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.AppStorage
import com.shettydev.cardfolio.R
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.settings
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class BackupViewModel @JvmOverloads constructor(
    private val app: Application,
    database: WalletDatabase? = null,
    settingsStore: DataStore<Preferences>? = null
) : AndroidViewModel(app) {
    private val db = database ?: AppStorage.openDatabase(app)
    private val settings = settingsStore ?: app.settings
    private val mutableState = MutableStateFlow(BackupScreenState())
    val state = mutableState.asStateFlow()
    private var exportFile: File? = null
    private var exportDirectory: File? = null
    private var stagedImport: PortableArchiveTransfer.StagedImport? = null
    private var pendingEncryptedImport: File? = null

    fun prepareExport(password: String? = null) {
        if (mutableState.value.busy) return
        discardExport()
        mutableState.update { it.copy(busy = true, readyToExport = false, exportCreatedAt = null, message = null) }
        viewModelScope.launch {
            var directory: File? = null
            var archive: File? = null
            try {
                directory = withContext(Dispatchers.IO) { Files.createTempDirectory(app.cacheDir.toPath(), "portable-export-").toFile() }
                val plain = File(directory, "backup.cardfolio")
                val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
                val createdAt = System.currentTimeMillis()
                PortableSnapshotExporter.export(app, db, plain, version, createdAt, settings)
                archive = if (password == null) plain else {
                    val encrypted = File(directory, "backup-encrypted.cardfolio")
                    PortableEncryption.encrypt(plain, encrypted, password)
                    val verify = File(directory, "backup-verify.cardfolio")
                    try {
                        PortableEncryption.decrypt(encrypted, verify, password)
                        PortableRestorePrototype.preview(app, verify)
                    } finally {
                        verify.delete()
                    }
                    plain.delete()
                    encrypted
                }
                exportFile = archive
                exportDirectory = directory
                mutableState.update {
                    it.copy(
                        busy = false, readyToExport = true, exportCreatedAt = createdAt,
                        message = if (password == null) AppLocale.text(app, R.string.backup_prepared_plain) else AppLocale.text(app, R.string.backup_prepared_encrypted)
                    )
                }
            } catch (failure: CancellationException) {
                archive?.delete(); directory?.delete()
                throw failure
            } catch (failure: Exception) {
                archive?.delete(); directory?.delete()
                val message = when (failure.message) {
                    "Remote URL path is not supported" -> AppLocale.text(app, R.string.backup_error_remote_path)
                    "Remote URL has sensitive or unsupported components" -> AppLocale.text(app, R.string.backup_error_remote_components)
                    "Image validation requires Android 9 or later" -> AppLocale.text(app, R.string.backup_error_image_validation)
                    else -> AppLocale.text(app, R.string.backup_error_prepare)
                }
                mutableState.update { it.copy(busy = false, message = message) }
            }
        }
    }

    fun publish(uri: Uri) {
        val archive = exportFile ?: run {
            mutableState.update { it.copy(message = AppLocale.text(app, R.string.backup_error_state_lost)) }
            return
        }
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                PortableArchiveTransfer.publish(app, uri, archive)
                mutableState.update { it.copy(busy = false, message = AppLocale.text(app, R.string.backup_saved)) }
            } catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) {
                mutableState.update { it.copy(busy = false, message = AppLocale.text(app, R.string.backup_save_failed)) }
            }
        }
    }

    fun restore() {
        val staged = stagedImport ?: run {
            mutableState.update { it.copy(message = AppLocale.text(app, R.string.backup_choose_first)) }
            return
        }
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null, restored = false) }
        viewModelScope.launch {
            try {
                val result = PortableRestorePrototype.restoreIntoCurrentWorkspace(app, db, staged.file, settings)
                staged.file.delete()
                stagedImport = null
                mutableState.update {
                    it.copy(busy = false, preview = null, restored = true, message = result.warning ?: AppLocale.text(app, R.string.backup_default_message))
                }
            } catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) {
                mutableState.update { it.copy(busy = false, message = AppLocale.text(app, R.string.backup_restore_failed)) }
            }
        }
    }

    fun openImport(uri: Uri) {
        if (mutableState.value.busy) return
        discardImport()
        mutableState.update { it.copy(busy = true, preview = null, needsPassword = false, message = null) }
        viewModelScope.launch {
            var staged: File? = null
            try {
                staged = PortableArchiveTransfer.stageCiphertext(app, uri)
                val opened = PortableArchiveTransfer.openStaged(app, staged, null)
                stagedImport = opened
                if (opened.file != staged) staged.delete()
                mutableState.update { it.copy(busy = false, preview = opened.preview, message = AppLocale.text(app, R.string.backup_prepared_plain)) }
            } catch (failure: PortableEncryption.PasswordRequiredException) {
                pendingEncryptedImport = staged
                mutableState.update { it.copy(busy = false, needsPassword = true, message = AppLocale.text(app, R.string.backup_needs_password)) }
            } catch (failure: CancellationException) {
                staged?.delete()
                throw failure
            } catch (failure: Exception) {
                staged?.delete()
                mutableState.update { it.copy(busy = false, message = AppLocale.text(app, R.string.backup_verify_failed)) }
            }
        }
    }

    fun unlockImport(password: String) {
        val encrypted = pendingEncryptedImport ?: return
        if (password.isEmpty() || mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                val opened = PortableArchiveTransfer.openStaged(app, encrypted, password)
                encrypted.delete()
                pendingEncryptedImport = null
                stagedImport = opened
                mutableState.update {
                    it.copy(busy = false, needsPassword = false, preview = opened.preview, message = AppLocale.text(app, R.string.backup_verified_encrypted))
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                val wrong = failure is PortableEncryption.WrongPasswordException
                mutableState.update {
                    it.copy(
                        busy = false,
                        needsPassword = true,
                        message = if (wrong) AppLocale.text(app, R.string.backup_wrong_password) else AppLocale.text(app, R.string.backup_verify_failed)
                    )
                }
            }
        }
    }

    private fun discardExport() {
        exportFile?.delete()
        exportDirectory?.delete()
        exportFile = null
        exportDirectory = null
    }

    private fun discardImport() {
        stagedImport?.file?.delete()
        stagedImport = null
        pendingEncryptedImport?.delete()
        pendingEncryptedImport = null
    }

    fun closeScreen() {
        if (mutableState.value.busy) return
        discardExport()
        discardImport()
        mutableState.value = BackupScreenState()
    }

    override fun onCleared() {
        discardExport()
        discardImport()
        db.close()
    }
}
