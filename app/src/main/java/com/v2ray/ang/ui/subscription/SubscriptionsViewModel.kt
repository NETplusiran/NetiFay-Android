package com.v2ray.ang.ui.subscription

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionUpdateMessage
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.ui.base.BaseViewModel
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.QRCodeDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SubscriptionsViewModel(application: Application) : BaseViewModel(application) {
    private var qrCodeJob: Job? = null
    private val _qrCode = MutableStateFlow<Bitmap?>(null)
    internal val qrCode = _qrCode.asStateFlow()
    private val subscriptions: MutableList<SubscriptionCache> =
        MmkvManager.decodeSubscriptions().toMutableList()

    private val _subsFlow = MutableStateFlow(subscriptions.toList())
    val subsFlow: StateFlow<List<SubscriptionCache>> = _subsFlow.asStateFlow()

    fun getAll(): List<SubscriptionCache> = subscriptions.toList()

    fun reload() {
        subscriptions.clear()
        subscriptions.addAll(MmkvManager.decodeSubscriptions())
        _subsFlow.value = subscriptions.toList()
    }

    private fun findFresh(subId: String): SubscriptionCache? =
        MmkvManager.decodeSubscription(subId)?.let { SubscriptionCache(subId, it) }

    fun remove(subId: String, onRemoved: () -> Unit = {}) {
        launchLoading {
            val removed = try {
                withContext(Dispatchers.IO) { SettingsManager.removeSubscriptionWithDefault(subId) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            reload()
            if (removed) {
                SettingsChangeManager.makeSetupGroupTab()
                onRemoved()
            } else toastError(R.string.toast_failure)
        }
    }

    /**
     * Turns background auto-update on or off for one subscription (the home card's menu).
     *
     * Uses whatever interval the subscription already has (24h unless edited), clamped to the
     * WorkManager minimum so an old too-small value cannot make scheduling fail silently.
     */
    fun setAutoUpdate(subId: String, enabled: Boolean) {
        val saved = MmkvManager.editSubscription(subId) { current ->
            current.copy(autoUpdate = enabled, updateInterval = if (enabled)
                maxOf(current.updateInterval, AppConfig.SUBSCRIPTION_MIN_INTERVAL_MINUTES)
            else current.updateInterval)
        }
        if (!saved) {
            reload()
            toastError(R.string.toast_failure)
            return
        }
        // Schedules the periodic task when enabled, cancels it when disabled.
        SubscriptionUpdater.syncOne(subId = subId)
        reload()
    }

    fun update(subId: String, item: SubscriptionItem) {
        val saved = MmkvManager.editSubscription(subId) { current -> current.copy(enabled = item.enabled) }
        if (!saved) toastError(R.string.toast_failure)
        reload()
    }

    internal fun shareQRCode(url: String) {
        dismissQRCode()
        qrCodeJob = viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) { QRCodeDecoder.createQRCode(url) }
            if (bitmap == null) toastError(R.string.toast_failure)
            _qrCode.value = bitmap
        }
    }

    internal fun dismissQRCode() {
        qrCodeJob?.cancel()
        qrCodeJob = null
        _qrCode.value = null
    }

    fun move(fromPosition: Int, toPosition: Int) {
        if (subscriptions.moveItem(fromPosition, toPosition)) {
            MmkvManager.reorderSubscriptions(subscriptions.map { it.guid })
            SettingsChangeManager.makeSetupGroupTab()
            reload()
        }
    }

    /**
     * Updates a single subscription and reports how many configs it produced.
     * Used when a subscription is opened before it has ever been fetched.
     */
    fun updateOne(subId: String) {
        launchLoading {
            try {
                val result = withContext(Dispatchers.IO) {
                    val cache = findFresh(subId) ?: return@withContext com.v2ray.ang.dto.SubscriptionUpdateResult(skipCount = 1)
                    AngConfigManager.updateConfigViaSub(cache).also { if (it.successCount > 0) SubscriptionUpdater.rescheduleUpdated(subId) }
                }
                when {
                    result.successCount > 0 -> toast(
                        getQuantityString(
                            R.plurals.title_update_config_count,
                            result.configCount,
                            result.configCount,
                        )
                    )

                    result.skipCount > 0 -> toast(R.string.sub_update_skipped)
                    else -> toastError(R.string.toast_failure)
                }
                SettingsChangeManager.makeSetupGroupTab()
                reload()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Single subscription update failed", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun option(key: String) = MmkvManager.decodeSettingsBool(key, false)

    fun saveOptions(update: Boolean, test: Boolean, remove: Boolean, sort: Boolean): Boolean {
        val options = listOf(
            AppConfig.PREF_UPDATE_SUBSCRIPTION to update,
            AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION to test,
            AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST to remove,
            AppConfig.PREF_AUTO_SORT_AFTER_TEST to sort
        )
        val old = options.map { it.first to option(it.first) }
        if (options.all { (key, value) -> MmkvManager.encodeSettings(key, value) }) return true
        old.forEach { (key, value) -> MmkvManager.encodeSettings(key, value) }
        toastError(R.string.toast_failure)
        return false
    }

    fun updateSubscriptions() {
        val updateSubscription = MmkvManager.decodeSettingsBool(AppConfig.PREF_UPDATE_SUBSCRIPTION, false)
        val autoTestAfterUpdateSubscription = MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION, false)

        when {
            // If auto test is enabled, trigger background service for long-running task
            autoTestAfterUpdateSubscription -> updateSubscriptionsMore()
            // If only update is enabled, perform local update with UI loading state
            updateSubscription -> updateSubscriptionsOnly()
        }
    }

    fun updateSubscriptionsOnly() {
        launchLoading {
            try {
                val result = withContext(Dispatchers.IO) {
                    AngConfigManager.updateConfigViaSubAll()
                }

                when {
                    result.successCount + result.failureCount + result.skipCount == 0 ->
                        toast(R.string.title_update_subscription_no_subscription)

                    result.successCount > 0 && result.failureCount + result.skipCount == 0 ->
                        toast(
                            getQuantityString(
                                R.plurals.title_update_config_count,
                                result.configCount,
                                result.configCount,
                            )
                        )

                    else ->
                        toast(getString(R.string.title_update_subscription_result, result.configCount, result.successCount, result.failureCount, result.skipCount))
                }
                reload()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription update failed", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun updateSubscriptionsMore() {
        SettingsChangeManager.makeSetupGroupTab()
        val subIds = MmkvManager.decodeSubscriptions()
            .filter { it.subscription.enabled && it.subscription.url.isNotEmpty() }
            .map { it.guid }

        if (subIds.isEmpty()) {
            toast(R.string.title_update_subscription_no_subscription)
            return
        }
        val started = MessageHelper.sendMsg2SubscriptionService(app,
            SubscriptionUpdateMessage(AppConfig.MSG_SUB_UPDATE_START,
                forcedUpdate = option(AppConfig.PREF_UPDATE_SUBSCRIPTION), subIds = subIds,
                test = true, remove = option(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST),
                sort = option(AppConfig.PREF_AUTO_SORT_AFTER_TEST)))
        if (started) toast(R.string.subscription_updater_job_tips) else toastError(R.string.toast_failure)
    }
}
