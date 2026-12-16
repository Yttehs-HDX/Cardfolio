package com.shettydev.cardfolio.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.AppScope
import com.shettydev.cardfolio.CardfolioResources
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.Path

internal class BackupViewModel(internal val scope: AppScope) : ViewModel() {
    private val mutableState = MutableStateFlow(BackupScreenState())
    val state = mutableState.asStateFlow()
    private var exportFile: Path? = null
    private var exportDirectory: Path? = null
    private var stagedImport: PortableArchiveTransfer.StagedImport? = null
    private var pendingEncryptedImport: Path? = null

    fun prepareExport(password: String? = null) {
        if (mutableState.value.busy) return
        discardExport()
        mutableState.update { it.copy(busy = true, readyToExport = false, exportCreatedAt = null, message = null) }
        viewModelScope.launch {
            var directory: Path? = null
            var archive: Path? = null
            try {
                val createdDirectory = PortableFiles.tempDirectory(scope.platform, "portable-export-")
                directory = createdDirectory
                val plain = createdDirectory / "backup.cardfolio"
                val createdAt = Clock.System.now().toEpochMilliseconds()
                PortableSnapshotExporter.export(scope, plain, createdAt)
                archive = if (password == null) plain else {
                    val encrypted = createdDirectory / "backup-encrypted.cardfolio"
                    PortableEncryption.encrypt(scope.platform, plain, encrypted, password)
                    val verify = createdDirectory / "backup-verify.cardfolio"
                    try {
                        PortableEncryption.decrypt(scope.platform, encrypted, verify, password)
                        PortableRestorePrototype.preview(scope, verify)
                    } finally {
                        PortableFiles.delete(verify)
                    }
                    PortableFiles.delete(plain)
                    encrypted
                }
                exportFile = archive
                exportDirectory = directory
                mutableState.update {
                    it.copy(
                        busy = false,
                        readyToExport = true,
                        exportCreatedAt = createdAt,
                        message = if (password == null) {
                            AppLocale.text(CardfolioResources.string.backup_prepared_plain)
                        } else {
                            AppLocale.text(CardfolioResources.string.backup_prepared_encrypted)
                        },
                    )
                }
            } catch (failure: CancellationException) {
                archive?.let(PortableFiles::delete)
                directory?.let(PortableFiles::delete)
                throw failure
            } catch (failure: Exception) {
                archive?.let(PortableFiles::delete)
                directory?.let(PortableFiles::delete)
                val message = when (failure.message) {
                    "Remote URL path is not supported" -> AppLocale.text(CardfolioResources.string.backup_error_remote_path)
                    "Remote URL has sensitive or unsupported components" -> AppLocale.text(CardfolioResources.string.backup_error_remote_components)
                    "Image validation requires Android 9 or later" -> AppLocale.text(CardfolioResources.string.backup_error_image_validation)
                    else -> AppLocale.text(CardfolioResources.string.backup_error_prepare)
                }
                mutableState.update { it.copy(busy = false, message = message) }
            }
        }
    }

    fun publish(uri: String) {
        val archive = exportFile ?: run {
            mutableState.update { it.copy(message = AppLocale.text(CardfolioResources.string.backup_error_state_lost)) }
            return
        }
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                PortableArchiveTransfer.publish(scope, uri, archive)
                mutableState.update { it.copy(busy = false, message = AppLocale.text(CardfolioResources.string.backup_saved)) }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                mutableState.update { it.copy(busy = false, message = AppLocale.text(CardfolioResources.string.backup_save_failed)) }
            }
        }
    }

    fun restore() {
        val staged = stagedImport ?: run {
            mutableState.update { it.copy(message = AppLocale.text(CardfolioResources.string.backup_choose_first)) }
            return
        }
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null, restoring = true, restored = false) }
        viewModelScope.launch {
            try {
                val result = PortableRestorePrototype.restoreIntoCurrentWorkspace(scope, staged.file)
                PortableFiles.delete(staged.file)
                stagedImport = null
                mutableState.update {
                    it.copy(
                        busy = false,
                        preview = null,
                        restoring = false,
                        restored = true,
                        message = result.warning ?: AppLocale.text(CardfolioResources.string.backup_default_message),
                    )
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                mutableState.update { it.copy(busy = false, restoring = false, message = AppLocale.text(CardfolioResources.string.backup_restore_failed)) }
            }
        }
    }

    fun openImport(uri: String) {
        if (mutableState.value.busy) return
        discardImport()
        mutableState.update { it.copy(busy = true, preview = null, needsPassword = false, message = null) }
        viewModelScope.launch {
            var staged: Path? = null
            try {
                staged = PortableArchiveTransfer.stageCiphertext(scope, uri)
                val opened = PortableArchiveTransfer.openStaged(scope, staged, null)
                stagedImport = opened
                if (opened.file != staged) PortableFiles.delete(staged)
                mutableState.update {
                    it.copy(busy = false, preview = opened.preview, message = AppLocale.text(CardfolioResources.string.backup_prepared_plain))
                }
            } catch (failure: PortableEncryption.PasswordRequiredException) {
                pendingEncryptedImport = staged
                mutableState.update {
                    it.copy(busy = false, needsPassword = true, message = AppLocale.text(CardfolioResources.string.backup_needs_password))
                }
            } catch (failure: CancellationException) {
                staged?.let(PortableFiles::delete)
                throw failure
            } catch (_: Exception) {
                staged?.let(PortableFiles::delete)
                mutableState.update { it.copy(busy = false, message = AppLocale.text(CardfolioResources.string.backup_verify_failed)) }
            }
        }
    }

    fun unlockImport(password: String) {
        val encrypted = pendingEncryptedImport ?: return
        if (password.isEmpty() || mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                val opened = PortableArchiveTransfer.openStaged(scope, encrypted, password)
                PortableFiles.delete(encrypted)
                pendingEncryptedImport = null
                stagedImport = opened
                mutableState.update {
                    it.copy(
                        busy = false,
                        needsPassword = false,
                        preview = opened.preview,
                        message = AppLocale.text(CardfolioResources.string.backup_verified_encrypted),
                    )
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                val wrong = failure is PortableEncryption.WrongPasswordException
                mutableState.update {
                    it.copy(
                        busy = false,
                        needsPassword = true,
                        message = if (wrong) {
                            AppLocale.text(CardfolioResources.string.backup_wrong_password)
                        } else {
                            AppLocale.text(CardfolioResources.string.backup_verify_failed)
                        },
                    )
                }
            }
        }
    }

    private fun discardExport() {
        exportFile?.let(PortableFiles::delete)
        exportDirectory?.let(PortableFiles::delete)
        exportFile = null
        exportDirectory = null
    }

    private fun discardImport() {
        stagedImport?.file?.let(PortableFiles::delete)
        stagedImport = null
        pendingEncryptedImport?.let(PortableFiles::delete)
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
    }
}
