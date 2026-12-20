package com.v2ray.ang.ui.checkupdate

import android.app.Application
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.UpdateCheckerManager
import com.v2ray.ang.ui.base.BaseViewModel
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class CheckUpdateViewModel(application: Application) : BaseViewModel(application) {

    private val _checkPreRelease = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_CHECK_UPDATE_PRE_RELEASE, false)
    )
    val checkPreRelease: StateFlow<Boolean> = _checkPreRelease.asStateFlow()

    private val _updateResult = MutableStateFlow<CheckUpdateResult?>(null)
    val updateResult: StateFlow<CheckUpdateResult?> = _updateResult.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    fun toggleCheckPreRelease(enabled: Boolean) {
        if (_isLoading.value) return
        _checkPreRelease.value = enabled
        MmkvManager.encodeSettings(AppConfig.PREF_CHECK_UPDATE_PRE_RELEASE, enabled)
    }

    private var lastChecked = 0L

    private val _drawerError = MutableStateFlow<Int?>(null)
    val drawerError = _drawerError.asStateFlow()
    private var downloadRequested = false

    fun startDrawerUpdate() {
        if (_progress.value != null) return
        if (_ready.value?.isFile == true) {
            installChannel.trySend(Unit)
            return
        }
        _ready.value = null
        // A tap during the automatic badge check upgrades that same request.
        downloadRequested = true
        refreshDrawer()
    }

    internal fun refreshDrawer() {
        if (_isLoading.value || _ready.value != null) return
        val preview = MmkvManager.decodeSettingsBool(AppConfig.PREF_CHECK_UPDATE_PRE_RELEASE, false)
        if (!downloadRequested && _updateResult.value != null && preview == _checkPreRelease.value &&
            android.os.SystemClock.elapsedRealtime() - lastChecked < 15 * 60_000L) return
        _drawerError.value = null
        _checkPreRelease.value = preview
        _updateResult.value = null
        launchLoading {
            try {
                val result = UpdateCheckerManager.checkForUpdate(preview)
                _updateResult.value = result
                lastChecked = android.os.SystemClock.elapsedRealtime()
                if (downloadRequested && result.hasUpdate) downloadVerifiedRelease(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Unable to refresh update status", e)
                if (downloadRequested) _drawerError.value = R.string.net_check_failed
            } finally {
                downloadRequested = false
            }
        }
    }

    fun checkForUpdates(requestedVersion: String? = null) {
        if (_isLoading.value) return
        _showUpdateDialog.value = false
        _ready.value = null
        _updateResult.value = null
        launchLoading {
            toast(R.string.update_checking_for_update)
            try {
                val result = UpdateCheckerManager.checkForUpdate(_checkPreRelease.value)
                if (result.hasUpdate) {
                    _updateResult.value = result
                    if (!requestedVersion.isNullOrBlank() && requestedVersion == result.latestVersion) {
                        downloadVerifiedRelease(result)
                    } else {
                        _showUpdateDialog.value = true
                    }
                } else {
                    _updateResult.value = result
                    toastSuccess(R.string.update_already_latest_version)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to check for updates", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    private val _progress = MutableStateFlow<DownloadProgress?>(null)
    val progress = _progress.asStateFlow()
    @Volatile private var activeCall: okhttp3.Call? = null
    @Volatile private var cancelled = false
    private val installChannel = Channel<Unit>(Channel.CONFLATED)
    val installRequests = installChannel.receiveAsFlow()

    fun cancelDownload() {
        if (_progress.value == null) return
        cancelled = true
        activeCall?.cancel()
    }

    override fun onCleared() {
        cancelDownload()
        super.onCleared()
    }
    private val _ready = MutableStateFlow<java.io.File?>(null)
    val ready = _ready.asStateFlow()

    fun download() {
        if (_isLoading.value) return
        val result = _updateResult.value ?: return
        dismissUpdateDialog()
        launchLoading { downloadVerifiedRelease(result) }
    }

    private suspend fun downloadVerifiedRelease(result: CheckUpdateResult) {
        cancelled = false
        _progress.value = DownloadProgress()
        try {
            val apk = ApkUpdate.download(app, requireNotNull(result.downloadUrl),
                requireNotNull(result.latestVersion), onCall = { call ->
                    activeCall = call
                    if (cancelled) call.cancel()
                }) { _progress.value = it }
            if (cancelled) {
                apk.delete()
                return
            }
            _ready.value = apk
            installChannel.trySend(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!cancelled) {
                LogUtil.e(AppConfig.TAG, "Unable to download or verify APK", e)
                val message = if (e is InvalidUpdate) R.string.net_apk_invalid else R.string.net_apk_failed
                _drawerError.value = message
                toastError(message)
            }
        } finally {
            activeCall = null
            _progress.value = null
        }
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
    }
}
