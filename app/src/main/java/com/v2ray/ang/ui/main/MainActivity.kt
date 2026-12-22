package com.v2ray.ang.ui.main

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.backup.BackupActivity
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.logcat.LogcatActivity
import com.v2ray.ang.ui.perappproxy.PerAppProxyActivity
import com.v2ray.ang.ui.routing.RoutingSettingActivity
import com.v2ray.ang.ui.server.ProfileEditorResult
import com.v2ray.ang.ui.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.server.ServerGroupActivity
import com.v2ray.ang.ui.server.ServerHttpActivity
import com.v2ray.ang.ui.server.ServerHysteria2Activity
import com.v2ray.ang.ui.server.ServerProxyChainActivity
import com.v2ray.ang.ui.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.server.ServerSocksActivity
import com.v2ray.ang.ui.server.ServerTrojanActivity
import com.v2ray.ang.ui.server.ServerVlessActivity
import com.v2ray.ang.ui.server.ServerVmessActivity
import com.v2ray.ang.ui.server.ServerWireguardActivity
import com.v2ray.ang.ui.settings.SettingsActivity
import com.v2ray.ang.ui.subscription.SubSettingActivity
import com.v2ray.ang.ui.subscription.SubscriptionsViewModel
import com.v2ray.ang.ui.subscription.SubEditActivity
import com.v2ray.ang.ui.userasset.UserAssetActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : HelperBaseComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application, MainRepository(application as AngApplication))
    }

    private val drawerUpdates: com.v2ray.ang.ui.checkupdate.CheckUpdateViewModel by viewModels()
    private val updateInstaller = com.v2ray.ang.ui.checkupdate.UpdateInstaller(this) { drawerUpdates }
    private val subscriptionsViewModel: SubscriptionsViewModel by viewModels()

    /** Reloads the subscription list after the edit screen returns. */
    private val subEditLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            subscriptionsViewModel.reload()
            it.data?.getStringExtra("existingSubId")?.let { id ->
                mainViewModel.showExistingSubscription(id)
                return@registerForActivityResult
            }
            val added = it.data?.getStringExtra("addedSubId")
            if (it.resultCode == RESULT_OK && !added.isNullOrBlank()) {
                SettingsChangeManager.consumeSetupGroupTab()
                mainViewModel.subscriptionAdded(added)
                return@registerForActivityResult
            }
            if (SettingsChangeManager.consumeSetupGroupTab()) {
                mainViewModel.onAction(MainAction.RefreshGroups)
            }
        }

    private val newProfileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data ?: return@registerForActivityResult
            if (result.resultCode == RESULT_OK &&
                data.getStringExtra(ProfileEditorResult.EXTRA_ACTION) == ProfileEditorResult.ACTION_SAVED
            ) {
                val guid = data.getStringExtra(ProfileEditorResult.EXTRA_GUID)
                if (!guid.isNullOrBlank()) mainViewModel.showAddition("", guid)
                else mainViewModel.setupGroupTab(true)
                if (data.getBooleanExtra(ProfileEditorResult.EXTRA_RESTART_SERVICE, false))
                    LauncherManager.restartService(this)
            }
        }

    private val requestVpnPermission = vpnPermissionLauncher(fromHome = false)
    private val requestHomeVpnPermission = vpnPermissionLauncher(fromHome = true)

    private fun vpnPermissionLauncher(fromHome: Boolean) =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startV2Ray(fromHome) else toastError(R.string.net_vpn_permission)
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val saved = data.getStringExtra(ProfileEditorResult.EXTRA_GUID)
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (action == ProfileEditorResult.ACTION_SAVED && !saved.isNullOrBlank()) {
                // Check the currently running profile in the daemon at dispatch time.
                com.v2ray.ang.helper.MessageHelper.sendMsg2Service(this, AppConfig.MSG_STATE_RESTART, saved)
            }
        }

    private val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val restartService = SettingsChangeManager.consumeRestartService()
            it.data?.getStringExtra("existingSubId")?.let(mainViewModel::showExistingSubscription)
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateInstaller.observe()
        drawerUpdates.resumePendingDownload()
        mainViewModel.onAction(MainAction.Initialize)
        if (savedInstanceState == null) revealExisting(intent)

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        revealExisting(intent)
    }

    private fun revealExisting(source: Intent) {
        val id = source.getStringExtra("existingSubId") ?: return
        if (id.isNotBlank()) mainViewModel.showExistingSubscription(id)
    }

    override fun onRestart() {
        super.onRestart()
        // An update may have completed while activity broadcasts were deferred.
        subscriptionsViewModel.reload()
        mainViewModel.onAction(MainAction.RefreshGroups)
    }

    @Composable
    override fun ScreenContent() {
        BackHandler { moveTaskToBack(false) }
        MainScreen(
            mainViewModel = mainViewModel,
            updates = drawerUpdates,
            subscriptionsViewModel = subscriptionsViewModel,
            onAddSubscription = {
                subEditLauncher.launch(Intent(this, SubEditActivity::class.java))
            },
            onEditSubscription = { subId ->
                subEditLauncher.launch(
                    Intent(this, SubEditActivity::class.java).putExtra("subId", subId)
                )
            },
            onAction = { action ->
                when (action) {
                    MainAction.ToggleService -> handleFabAction(fromHome = false)
                    MainAction.ToggleHomeService -> handleFabAction(fromHome = true)
                    MainAction.TestCurrentServer -> handleLayoutTestClick()
                    MainAction.ImportQRcode -> importQRcode()
                    MainAction.ImportClipboard -> importClipboard()
                    MainAction.ImportConfigLocal -> importConfigLocal()
                    is MainAction.ImportManually -> importManually(action.type)
                    MainAction.RestartService -> LauncherManager.restartServiceOrStart(this) { requestServiceStart(fromHome = false) }
                    MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
                    is MainAction.SelectServer -> setSelectServer(action.guid)
                    is MainAction.EditServer -> editServer(action.guid, action.profile)
                    is MainAction.ShareClipboard -> {
                        if (shareToClipboard(action.guid)) toastSuccess(R.string.toast_success)
                        else toastError(R.string.toast_failure)
                    }
                    is MainAction.ShareSubUrl -> {
                        if (Utils.trySetClipboard(this, action.url)) toastSuccess(R.string.toast_success)
                        else toastError(R.string.toast_failure)
                    }
                    is MainAction.ShareFullContent -> shareFullContentAsync(action.guid)
                    else -> mainViewModel.onAction(action)
                }
            },
            onNavigate = { route -> navigateTo(route) },
        )
    }

    private fun shareToClipboard(guid: String): Boolean =
        AngConfigManager.share2Clipboard(this, guid) == 0

    private fun shareFullContentAsync(guid: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val result = AngConfigManager.shareFullContent2Clipboard(this@MainActivity, guid)
            withContext(Dispatchers.Main) {
                if (result == 0) toastSuccess(R.string.toast_success)
                else toastError(R.string.toast_failure)
            }
        }
    }

    private fun navigateTo(destination: MainDestination) {
        val intent = when (destination) {
            MainDestination.Subscriptions -> Intent(this, SubSettingActivity::class.java)
            MainDestination.PerAppProxy -> Intent(this, PerAppProxyActivity::class.java)
            MainDestination.Routing -> Intent(this, RoutingSettingActivity::class.java)
            MainDestination.UserAssets -> Intent(this, UserAssetActivity::class.java)
            MainDestination.Settings -> Intent(this, SettingsActivity::class.java)
            MainDestination.Logcat -> Intent(this, LogcatActivity::class.java)
            MainDestination.CheckUpdate -> return drawerUpdates.startDrawerUpdate()
            MainDestination.BackupRestore -> Intent(this, BackupActivity::class.java)
            MainDestination.ShareApp -> {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name))
                    putExtra(Intent.EXTRA_TEXT, "NetiFay\n${AppConfig.NETIFAY_PROJECT_URL}")
                }
                try {
                    startActivity(Intent.createChooser(share, getString(R.string.net_share_app)))
                } catch (_: android.content.ActivityNotFoundException) {
                    toastError(R.string.toast_failure)
                }
                return
            }
            MainDestination.Store -> {
                Utils.openUri(this, AppConfig.NETIFAY_STORE_URL)
                return
            }

            MainDestination.Channel -> {
                Utils.openUri(this, AppConfig.NETIFAY_CHANNEL_URL)
                return
            }
            MainDestination.Project -> {
                Utils.openUri(this, AppConfig.NETIFAY_PROJECT_URL)
                return
            }
        }
        settingsActivityLauncher.launch(intent)
    }

    private fun handleFabAction(fromHome: Boolean) {
        if (mainViewModel.uiState.value.isRunning) {
            LauncherManager.stopService(this)
        } else {
            requestServiceStart(fromHome)
        }
    }

    private fun requestServiceStart(fromHome: Boolean) {
        if (!fromHome && mainViewModel.uiState.value.findingServer) mainViewModel.cancelAllPing()
        if (mainViewModel.uiState.value.connecting) return
        if (!SettingsManager.isVpnMode()) {
            startV2Ray(fromHome)
            return
        }
        val appScope = MmkvManager.appScope()
        if (appScope.enabled && !appScope.bypass &&
            appScope.packages
                .none { it.isNotBlank() && it != packageName }
        ) {
            toastError(R.string.net_vpn_apps)
            navigateTo(MainDestination.PerAppProxy)
            return
        }
        try {
            val intent = VpnService.prepare(this)
            if (intent == null) startV2Ray(fromHome)
            else if (fromHome) requestHomeVpnPermission.launch(intent)
            else requestVpnPermission.launch(intent)
        } catch (e: RuntimeException) {
            LogUtil.e(AppConfig.TAG, "Unable to request VPN permission", e)
            toastError(R.string.net_vpn_permission)
        }
    }

    private fun handleLayoutTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun startV2Ray(fromHome: Boolean) {
        if ((!fromHome || mainViewModel.connectionMode.value == ConnectionMode.MANUAL) && mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.home_pick_config_hint)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING)
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        mainViewModel.startSelectedService(fromHome)
    }

    private fun importManually(createConfigType: Int) {
        val intent = when (createConfigType) {
            EConfigType.POLICYGROUP.value -> Intent(this, ServerGroupActivity::class.java)
            EConfigType.PROXYCHAIN.value -> Intent(this, ServerProxyChainActivity::class.java)
            EConfigType.VMESS.value -> Intent(this, ServerVmessActivity::class.java)
            EConfigType.VLESS.value -> Intent(this, ServerVlessActivity::class.java)
            EConfigType.SHADOWSOCKS.value -> Intent(this, ServerShadowsocksActivity::class.java)
            EConfigType.SOCKS.value -> Intent(this, ServerSocksActivity::class.java)
            EConfigType.HTTP.value -> Intent(this, ServerHttpActivity::class.java)
            EConfigType.TROJAN.value -> Intent(this, ServerTrojanActivity::class.java)
            EConfigType.WIREGUARD.value -> Intent(this, ServerWireguardActivity::class.java)
            EConfigType.HYSTERIA2.value -> Intent(this, ServerHysteria2Activity::class.java)
            else -> Intent(this, ServerHttpActivity::class.java).apply {
                putExtra("createConfigType", createConfigType)
            }
        }.apply {
            putExtra("subscriptionId", "")
        }
        newProfileLauncher.launch(intent)
    }

    private fun importQRcode() {
        launchQRCodeScanner()
    }

    override fun onQrScanned(scanResult: String?) {
        if (scanResult != null) {
            mainViewModel.onAction(MainAction.ImportBatchConfig(scanResult))
        }
    }

    private fun importClipboard() {
        try {
            val text = Utils.getClipboard(this)
            if (text.isBlank()) {
                toastError(R.string.net_empty_clipboard)
                return
            }
            mainViewModel.onAction(MainAction.ImportBatchConfig(text))
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from clipboard", e)
            toastError(R.string.toast_failure)
        }
    }

    private fun importConfigLocal() {
        launchFileChooser()
    }

    override fun onFilePicked(uri: android.net.Uri?) {
        if (uri == null) return
        mainViewModel.importLocal(uri)
    }

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
            EConfigType.HYSTERIA2 -> ServerHysteria2Activity::class.java
            else -> ServerHttpActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning && guid == mainViewModel.uiState.value.selectedGuid)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", profile.subscriptionId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun setSelectServer(guid: String) {
        if (mainViewModel.uiState.value.findingServer) mainViewModel.cancelAllPing()
        if (mainViewModel.uiState.value.connecting) {
            toast(R.string.net_connecting)
            return
        }
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid != selected && mainViewModel.updateSelectedGuid(guid)) {
            LauncherManager.restartService(this)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
