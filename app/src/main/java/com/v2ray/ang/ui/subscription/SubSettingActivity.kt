package com.v2ray.ang.ui.subscription

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.reorderableDragHandle
import com.v2ray.ang.ui.main.SubscriptionDetails
import com.v2ray.ang.dto.entities.SubscriptionItem
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.MmkvManager
import androidx.compose.runtime.saveable.rememberSaveable
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.DeleteConfirmDialog
import androidx.compose.material3.HorizontalDivider
import com.v2ray.ang.ui.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.compose.QRCodeDialog
import androidx.compose.material3.LinearProgressIndicator
import com.v2ray.ang.ui.compose.SelectListDialog
import com.v2ray.ang.ui.compose.SettingsSwitchItem
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
private fun SubscriptionOverview(
    total: Int, enabled: Int, scheduled: Int, loading: Boolean,
    add: () -> Unit, update: () -> Unit
) {
    val empty = total == 0
    val blue = if (LocalDarkTheme.current) Color(0xFF143476) else Color(0xFF073DB0)
    Row(
        Modifier.fillMaxWidth().background(
            Brush.linearGradient(listOf(blue, Color(0xFF0664CE))), RoundedCornerShape(24.dp)
        ).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(70.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator(
                progress = { if (empty) 0f else enabled.toFloat() / total },
                modifier = Modifier.fillMaxSize(), color = Color(0xFF65ECDC),
                trackColor = Color.White.copy(alpha = .23f), strokeWidth = 5.dp, strokeCap = StrokeCap.Round
            )
            if (empty) Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, tint = Color.White)
            else Text(total.toString(), color = Color.White, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (empty) stringResource(R.string.title_update_subscription_no_subscription)
                else stringResource(R.string.net_sub_enabled_count, enabled, total),
                color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (!empty) Text(stringResource(R.string.net_sub_scheduled_count, scheduled),
                color = Color.White.copy(alpha = .92f), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(2.dp))
            Surface(onClick = if (empty) add else update, enabled = !loading,
                color = Color.White, contentColor = Color(0xFF0649B5), shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(if (empty) R.drawable.ic_add_24dp else R.drawable.ic_srv_refresh),
                        null, Modifier.size(19.dp))
                    Text(stringResource(if (empty) R.string.acc_add_subscription else R.string.net_sub_update_all),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SubscriptionCard(
    sub: SubscriptionItem, dragging: Boolean, handle: Modifier, loading: Boolean,
    open: () -> Unit, toggle: (Boolean) -> Unit, refresh: () -> Unit,
    edit: () -> Unit, share: () -> Unit, remove: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (LocalDarkTheme.current) Color(0xFF83C6FF) else Color(0xFF065CE9)
    val remote = sub.url.isNotBlank()
    val host = remember(sub.url) { android.net.Uri.parse(sub.url).host.orEmpty() }
    val fallbackName = stringResource(R.string.title_sub_setting)
    val name = sub.remarks.ifBlank { host.ifBlank { fallbackName } }
    val last = if (sub.lastUpdated > 0)
        stringResource(R.string.net_sub_last_sync, Utils.formatTimestamp(sub.lastUpdated))
    else stringResource(R.string.net_sub_never)
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, if (dragging) accent else colors.outlineVariant.copy(alpha = .55f)),
        color = colors.surface, shadowElevation = if (dragging) 8.dp else 0.dp
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val dragLabel = stringResource(R.string.net_sub_drag)
                Box(Modifier.size(48.dp).background(accent.copy(alpha = .1f), RoundedCornerShape(15.dp))
                    .then(handle).semantics { contentDescription = dragLabel }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_subscriptions_24dp), null,
                        tint = if (sub.enabled) accent else colors.onSurfaceVariant)
                }
                Column(Modifier.weight(1f).clickable(onClick = open).heightIn(min = 48.dp),
                    verticalArrangement = Arrangement.Center) {
                    Text(name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (host.isNotBlank() && host != name) Text(host, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Switch(checked = sub.enabled, onCheckedChange = toggle,
                    modifier = Modifier.semantics { contentDescription = name },
                    colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = colors.surface))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (remote) Text(last, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                sub.usage?.let { usage ->
                    SubscriptionDetails(usage)
                    val total = usage.total
                    val left = usage.remaining
                    if (total != null && total > 0 && left != null) {
                        val fraction = (left.toFloat() / total).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                            color = if (fraction < .1f) colors.error else accent,
                            trackColor = accent.copy(alpha = .12f))
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = colors.outlineVariant.copy(alpha = .55f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                if (remote) {
                    IconButton(onClick = refresh, enabled = sub.enabled && !loading) {
                        Icon(painterResource(R.drawable.ic_srv_refresh), stringResource(R.string.title_sub_update),
                            tint = if (sub.enabled && !loading) accent else colors.onSurface.copy(alpha = .38f))
                    }
                    IconButton(onClick = share) {
                        Icon(painterResource(R.drawable.ic_share_24dp), stringResource(R.string.acc_share_subscription), tint = accent)
                    }
                }
                IconButton(onClick = edit) {
                    Icon(painterResource(R.drawable.ic_edit_24dp), stringResource(R.string.acc_edit), tint = accent)
                }
                IconButton(onClick = remove) {
                    Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.acc_delete), tint = colors.error)
                }
            }
        }
    }
}

private enum class SubscriptionShareAction(@StringRes val labelRes: Int) {
    QRCode(R.string.share_subscription_qrcode),
    Clipboard(R.string.share_subscription_clipboard)
}

class SubSettingActivity : BaseComponentActivity() {
    private val addSubscription = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data?.hasExtra("existingSubId") == true) {
            setResult(RESULT_OK, result.data)
            finish()
        }
    }
    private val viewModel: SubscriptionsViewModel by viewModels()



    @Composable
    override fun ScreenContent() {
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        SubSettingScreen(
            viewModel = viewModel,
            isLoading = isLoading,
            onBackClick = { finish() },
            onAddClick = { addSubscription.launch(Intent(this, SubEditActivity::class.java)) },
            onSubUpdate = { viewModel.updateSubscriptions() },
            onEditSub = { subId ->
                startActivity(Intent(this, SubEditActivity::class.java).putExtra("subId", subId))
            },
            onRemoveSub = { subId -> removeSub(subId) },
            onShareQRCode = viewModel::shareQRCode,
            onShareClipboard = { url ->
                toast(if (Utils.trySetClipboard(this, url)) R.string.toast_success else R.string.toast_failure)
            }
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload()
    }

    private fun removeSub(subId: String) {
        viewModel.remove(subId)
    }
}

@Composable
fun SubSettingScreen(
    viewModel: SubscriptionsViewModel,
    isLoading: Boolean,
    onBackClick: () -> Unit,
    onAddClick: () -> Unit,
    onSubUpdate: () -> Unit,
    onEditSub: (String) -> Unit,
    onRemoveSub: (String) -> Unit,
    onShareQRCode: (String) -> Unit,
    onShareClipboard: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** false hides the back arrow, for when the screen is hosted inside a tab */
    showBackButton: Boolean = true,
    /** non-null makes each row tappable, opening that subscription's configs */
    onSubClick: ((String) -> Unit)? = null
) {
    val subscriptions by viewModel.subsFlow.collectAsStateWithLifecycle()
    var showUpdateDialog by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<String?>(null) }
    val confirmRemove = MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)

    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val qrCodeBitmap by viewModel.qrCode.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        // The overview occupies the first lazy item and cannot be reordered.
        if (from.index > 0 && to.index > 0) viewModel.move(from.index - 1, to.index - 1)
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_sub_setting),
                onBackClick = onBackClick,
                navigationIcon = if (showBackButton) null else ({}),
                isLoading = isLoading,
                actions = {
                    IconButton(onClick = onAddClick) {
                        Icon(painterResource(R.drawable.ic_add_24dp), contentDescription = stringResource(R.string.acc_add_subscription))
                    }
                    if (subscriptions.isNotEmpty()) {
                        IconButton(enabled = !isLoading, onClick = { showUpdateDialog = true }) {
                            Icon(painterResource(R.drawable.ic_srv_refresh), stringResource(R.string.acc_update_subscriptions))
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        val dark = LocalDarkTheme.current
        val bottom = NavigationBarsBottomPadding().calculateBottomPadding()
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().padding(innerPadding)
                .background(if (dark) MaterialTheme.colorScheme.background else Color(0xFFF3F6FC))
                .verticalScrollbar(lazyListState),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottom + 24.dp)
        ) {
            item(key = "subscription-overview") {
                SubscriptionOverview(
                    subscriptions.size, subscriptions.count { it.subscription.enabled },
                    subscriptions.count { it.subscription.enabled && it.subscription.autoUpdate && it.subscription.url.isNotBlank() },
                    isLoading, onAddClick, { showUpdateDialog = true }
                )
            }
            itemsIndexed(subscriptions, key = { _, item -> item.guid }) { _, cache ->
                ReorderableItem(reorderableState, key = cache.guid) { dragging ->
                    val sub = cache.subscription
                    SubscriptionCard(
                        sub, dragging, reorderableDragHandle(), isLoading,
                        open = { (onSubClick ?: onEditSub)(cache.guid) },
                        toggle = { viewModel.update(cache.guid, sub.copy(enabled = it)) },
                        refresh = { viewModel.updateOne(cache.guid) },
                        edit = { onEditSub(cache.guid) },
                        share = { shareTarget = cache.guid to sub.url },
                        remove = {
                            if (confirmRemove) removeTarget = cache.guid else onRemoveSub(cache.guid)
                        }
                    )
                }
            }
        }
    }

    if (shareTarget != null) {
        val (_, url) = shareTarget!!
        SelectListDialog(
            options = SubscriptionShareAction.entries,
            optionText = { stringResource(it.labelRes) },
            onSelected = { action ->
                shareTarget = null
                when (action) {
                    SubscriptionShareAction.QRCode -> onShareQRCode(url)
                    SubscriptionShareAction.Clipboard -> onShareClipboard(url)
                }
            },
            onDismiss = { shareTarget = null }
        )
    }

    // QR Code Dialog
    if (qrCodeBitmap != null) {
        QRCodeDialog(
            bitmap = qrCodeBitmap,
            onDismiss = viewModel::dismissQRCode
        )
    }

    if (removeTarget != null) {
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_subscription_group),
            onConfirm = {
                onRemoveSub(removeTarget!!)
                removeTarget = null
            },
            onDismiss = { removeTarget = null }
        )
    }

    if (showUpdateDialog) {

        var updateSubscription by rememberSaveable { mutableStateOf(viewModel.option(AppConfig.PREF_UPDATE_SUBSCRIPTION)) }
        var autoTestAfterUpdateSubscription by rememberSaveable { mutableStateOf(viewModel.option(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION)) }
        var autoRemoveInvalidAfterTest by rememberSaveable { mutableStateOf(viewModel.option(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST)) }
        var autoSortAfterTest by rememberSaveable { mutableStateOf(viewModel.option(AppConfig.PREF_AUTO_SORT_AFTER_TEST)) }

        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSwitchItem(
                        title = stringResource(R.string.acc_update_subscriptions),
                        checked = updateSubscription,
                        onCheckedChange = { updateSubscription = it }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_pref_auto_test_after_update_subscription),
                        summary = stringResource(R.string.summary_pref_auto_test_after_update_subscription),
                        checked = autoTestAfterUpdateSubscription,
                        onCheckedChange = { autoTestAfterUpdateSubscription = it }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_pref_auto_remove_invalid_after_test),
                        summary = stringResource(R.string.summary_pref_auto_remove_invalid_after_test),
                        checked = autoRemoveInvalidAfterTest,
                        enabled = autoTestAfterUpdateSubscription,
                        onCheckedChange = { autoRemoveInvalidAfterTest = it }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_pref_auto_sort_after_test),
                        summary = stringResource(R.string.summary_pref_auto_sort_after_test),
                        checked = autoSortAfterTest,
                        enabled = autoTestAfterUpdateSubscription,
                        onCheckedChange = { autoSortAfterTest = it }
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = updateSubscription || autoTestAfterUpdateSubscription, onClick = {
                    if (!viewModel.saveOptions(updateSubscription, autoTestAfterUpdateSubscription, autoRemoveInvalidAfterTest, autoSortAfterTest)) return@TextButton
                    showUpdateDialog = false
                    onSubUpdate()
                }) {
                    Text(text = stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
