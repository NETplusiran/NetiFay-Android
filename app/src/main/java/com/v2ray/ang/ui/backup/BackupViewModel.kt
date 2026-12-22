package com.v2ray.ang.ui.backup

import android.app.Application
import android.net.Uri
import com.v2ray.ang.handler.completeBackup
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.WebDavManager
import com.v2ray.ang.ui.base.BaseViewModel
import com.v2ray.ang.ui.base.ViewModelEvent
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.ZipUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

class BackupViewModel(application: Application) : BaseViewModel(application) {

    private val legacyPrompt = MutableStateFlow<kotlinx.coroutines.CompletableDeferred<Boolean>?>(null)
    val pendingLegacyRestore = legacyPrompt.asStateFlow()

    fun confirmLegacyRestore(allow: Boolean) {
        legacyPrompt.value?.complete(allow)
    }

    private suspend fun confirmPartialRestore(): Boolean {
        val reply = kotlinx.coroutines.CompletableDeferred<Boolean>()
        if (!legacyPrompt.compareAndSet(null, reply)) return false
        return try { reply.await() } finally { legacyPrompt.compareAndSet(reply, null) }
    }

    private val _webDavConfig = MutableStateFlow(MmkvManager.decodeWebDavConfig())
    val webDavConfig: StateFlow<WebDavConfig?> = _webDavConfig.asStateFlow()

    sealed interface BackupViewModelEvent : ViewModelEvent {
        data class ShareFile(val filePath: String) : BackupViewModelEvent
        data class ExportLocal(val cachePath: String, val targetUri: Uri) : BackupViewModelEvent
        object RestoreSuccess : BackupViewModelEvent
    }

    fun saveWebDavConfig(config: WebDavConfig) {
        MmkvManager.encodeWebDavConfig(config)
        _webDavConfig.value = config
        toastSuccess(R.string.toast_success)
    }

    fun cleanupProfileStorage() {
        launchLoading {
            try {
                val removed = withContext(Dispatchers.IO) {
                    MmkvManager.removeOrphanedServerProfiles()
                }
                if (removed == null) {
                    toastError(R.string.toast_profile_storage_cleanup_skipped)
                } else {
                    toastSuccess(getString(R.string.toast_profile_storage_cleanup, removed))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to clean up profile storage", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun shareBackup(cacheDir: File, appName: String) {
        launchLoading {
            val ret = backupConfigurationToCache(cacheDir, appName)
            if (ret.first) {
                _viewModelEvent.send(BackupViewModelEvent.ShareFile(ret.second))
            } else {
                toastError(R.string.toast_failure)
            }
        }
    }

    fun prepareBackupForUri(cacheDir: File, appName: String, targetUri: Uri) {
        launchLoading {
            val ret = backupConfigurationToCache(cacheDir, appName)
            if (ret.first) {
                _viewModelEvent.send(BackupViewModelEvent.ExportLocal(ret.second, targetUri))
            } else {
                toastError(R.string.toast_failure)
            }
        }
    }

    fun restoreConfiguration(cacheDir: File, zipFile: File) {
        launchLoading {
            val success = try {
                performRestore(cacheDir, zipFile)
            } finally {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { zipFile.delete() }
            }
            if (success == null) return@launchLoading
            if (success) {
                toastSuccess(R.string.toast_success)
                _viewModelEvent.send(BackupViewModelEvent.RestoreSuccess)
            } else {
                toastError(R.string.toast_failure)
            }
        }
    }

    fun backupViaWebDav(cacheDir: File, appName: String) {
        val config = _webDavConfig.value
        if (config == null || (config.baseUrl.isEmpty())) {
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }

        launchLoading {
            var tempFile: File? = null
            try {
                val ret = backupConfigurationToCache(cacheDir, appName)
                if (!ret.first) {
                    toastError(R.string.toast_failure)
                    return@launchLoading
                }

                tempFile = File(ret.second)
                WebDavManager.init(config)

                val ok = try {
                    WebDavManager.uploadFile(tempFile, AppConfig.WEBDAV_BACKUP_FILE_NAME)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "WebDAV upload error", e)
                    false
                }

                if (ok) {
                    toastSuccess(R.string.toast_success)
                } else {
                    toastError(R.string.toast_failure)
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "WebDAV backup error", e)
                toastError(R.string.toast_failure)
            } finally {
                tempFile?.delete()
            }
        }
    }

    fun restoreViaWebDav(cacheDir: File) {
        val config = _webDavConfig.value
        if (config == null || (config.baseUrl.isEmpty())) {
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }

        launchLoading {
            var target: File? = null
            try {
                target = File(cacheDir, "download_${System.currentTimeMillis()}.zip")
                WebDavManager.init(config)
                val ok = WebDavManager.downloadFile(AppConfig.WEBDAV_BACKUP_FILE_NAME, target)
                if (!ok) {
                    toastError(R.string.toast_failure)
                    return@launchLoading
                }

                val restored = performRestore(cacheDir, target) ?: return@launchLoading
                if (restored) {
                    toastSuccess(R.string.toast_success)
                    _viewModelEvent.send(BackupViewModelEvent.RestoreSuccess)
                } else {
                    toastError(R.string.toast_failure)
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "WebDAV download error", e)
                toastError(R.string.toast_failure)
            } finally {
                target?.delete()
            }
        }
    }

    private suspend fun backupConfigurationToCache(cacheDir: File, appName: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            try {
                createBackup(cacheDir, appName) { directory, archive ->
                    MmkvManager.exportBackup(directory) &&
                        ZipUtil.zipFromFolder(directory.absolutePath, archive.absolutePath)
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Backup creation failed", e)
                false to ""
            }
        }

    private suspend fun performRestore(cacheDir: File, zipFile: File): Boolean? =
        withContext(Dispatchers.IO) {
            val backupDir = File(cacheDir, "restore_${System.nanoTime()}")
            try {
                if (!ZipUtil.unzipToFolder(zipFile, backupDir.absolutePath)) {
                    return@withContext false
                }

                var expected = completeBackup(backupDir)
                if (expected <= 0) {
                    expected = com.v2ray.ang.handler.legacyStoreCount(backupDir)
                    if (expected <= 0) return@withContext false
                    if (!confirmPartialRestore()) return@withContext null
                }
                val inventory = File(backupDir, "netifay-stores.txt")
                if (inventory.exists() && !inventory.delete()) return@withContext false
                val oldSubscriptions = MmkvManager.decodeSubsList().toSet()
                if (!MmkvManager.restoreWithRollback(backupDir, expected)) return@withContext false
                // The data has committed. Scheduling failure must not report a failed restore.
                SettingsChangeManager.makeSetupGroupTab()
                SettingsChangeManager.makeRestartService()
                try {
                    (oldSubscriptions + MmkvManager.decodeSubsList()).forEach { id ->
                        try {
                            if (MmkvManager.decodeSubscription(id) == null)
                                com.v2ray.ang.handler.SubscriptionUpdater.cancelOne(subId = id)
                            else com.v2ray.ang.handler.SubscriptionUpdater.syncOne(subId = id)
                        } catch (failure: Exception) {
                            LogUtil.e(AppConfig.TAG, "Restore scheduling failed for $id", failure)
                            toastError(R.string.net_sub_failed)
                        }
                    }
                } catch (failure: Exception) {
                    LogUtil.e(AppConfig.TAG, "Unable to enumerate restored subscriptions", failure)
                    toastError(R.string.net_sub_failed)
                }
                true
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                LogUtil.e(AppConfig.TAG, "Unable to restore backup", failure)
                false
            } finally {
                backupDir.deleteRecursively()
            }
        }
}
