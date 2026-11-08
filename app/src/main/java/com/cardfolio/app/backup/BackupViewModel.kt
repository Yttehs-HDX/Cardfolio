package com.cardfolio.app.backup

import android.app.Application
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cardfolio.app.AppStorage
import com.cardfolio.app.WalletDatabase
import com.cardfolio.app.settings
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

    fun prepareExport() {
        if (mutableState.value.busy) return
        discardExport()
        mutableState.update { it.copy(busy = true, readyToExport = false, exportCreatedAt = null, message = null) }
        viewModelScope.launch {
            var directory: File? = null
            var archive: File? = null
            try {
                directory = withContext(Dispatchers.IO) { Files.createTempDirectory(app.cacheDir.toPath(), "portable-export-").toFile() }
                archive = File(directory, "backup.cardfolio")
                val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
                val createdAt = System.currentTimeMillis()
                PortableSnapshotExporter.export(app, db, archive, version, createdAt, settings)
                exportFile = archive
                exportDirectory = directory
                mutableState.update { it.copy(busy = false, readyToExport = true, exportCreatedAt = createdAt, message = "备份已验证，请选择保存位置。") }
            } catch (failure: CancellationException) {
                archive?.delete(); directory?.delete()
                throw failure
            } catch (failure: Exception) {
                archive?.delete(); directory?.delete()
                val message = when (failure.message) {
                    "Remote URL path is not supported" -> "备份暂不支持此远程地址的路径。为避免泄露凭据，未生成备份；原数据未修改。"
                    "Remote URL has sensitive or unsupported components" -> "远程地址包含不受支持的身份信息或参数，未生成备份；原数据未修改。"
                    "Image validation requires Android 9 or later" -> "当前 Android 版本无法验证卡面，未生成备份；原数据未修改。"
                    else -> "备份准备失败，请检查卡面图片及远程连接配置。原数据未修改。"
                }
                mutableState.update { it.copy(busy = false, message = message) }
            }
        }
    }

    fun publish(uri: Uri) {
        val archive = exportFile ?: run {
            mutableState.update { it.copy(message = "备份准备状态已丢失，请重新导出；所选位置可能存在空文件。") }
            return
        }
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                PortableArchiveTransfer.publish(app, uri, archive)
                mutableState.update { it.copy(busy = false, message = "备份已保存并校验。请妥善保管文件。") }
            } catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) {
                mutableState.update { it.copy(busy = false, message = "保存或校验失败，所选位置可能存在不完整文件。请重新选择位置。") }
            }
        }
    }

    fun restore() {
        val staged = stagedImport ?: run {
            mutableState.update { it.copy(message = "请先选择并验证备份。") }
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
                    it.copy(busy = false, preview = null, restored = true, message = result.warning ?: "恢复完成。")
                }
            } catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) {
                mutableState.update { it.copy(busy = false, message = "恢复失败，现有数据未修改。请确认备份完整且版本兼容。") }
            }
        }
    }

    fun openImport(uri: Uri) {
        if (mutableState.value.busy) return
        stagedImport?.file?.delete()
        stagedImport = null
        mutableState.update { it.copy(busy = true, preview = null, message = null) }
        viewModelScope.launch {
            try {
                val staged = PortableArchiveTransfer.stageImport(app, uri)
                stagedImport = staged
                mutableState.update { it.copy(busy = false, preview = staged.preview, message = "备份内容已验证。") }
            } catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) {
                mutableState.update { it.copy(busy = false, message = "备份验证失败或格式不受支持，现有数据未修改。") }
            }
        }
    }

    private fun discardExport() {
        exportFile?.delete()
        exportDirectory?.delete()
        exportFile = null
        exportDirectory = null
    }

    fun closeScreen() {
        if (mutableState.value.busy) return
        discardExport()
        stagedImport?.file?.delete()
        stagedImport = null
        mutableState.value = BackupScreenState()
    }

    override fun onCleared() {
        discardExport()
        stagedImport?.file?.delete()
        db.close()
    }
}
