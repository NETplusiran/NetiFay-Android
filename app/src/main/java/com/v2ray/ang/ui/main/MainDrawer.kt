package com.v2ray.ang.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.R
import com.v2ray.ang.ui.checkupdate.CheckUpdateViewModel
import com.v2ray.ang.ui.compose.LocalDarkTheme

enum class MainDestination(@DrawableRes val iconRes: Int, @StringRes val labelRes: Int) {
    Subscriptions(R.drawable.ic_subscriptions_24dp, R.string.title_sub_setting),
    PerAppProxy(R.drawable.ic_per_apps_24dp, R.string.per_app_proxy_settings),
    Routing(R.drawable.ic_drawer_routing, R.string.routing_settings_title),
    UserAssets(R.drawable.ic_file_24dp, R.string.title_user_asset_setting),
    Settings(R.drawable.ic_drawer_settings, R.string.title_settings),
    Channel(R.drawable.ic_telegram_24dp, R.string.net_drawer_channel),
    Project(R.drawable.ic_github_24dp, R.string.net_drawer_project),
    Logcat(R.drawable.ic_logcat_24dp, R.string.title_logcat),
    CheckUpdate(R.drawable.ic_drawer_update, R.string.update_check_for_update),
    BackupRestore(R.drawable.ic_drawer_backup, R.string.title_configuration_backup_restore),
    ShareApp(R.drawable.ic_share_24dp, R.string.net_share_app),
    Store(R.drawable.ic_drawer_bot, R.string.net_drawer_bot)
}

private val linkItems = listOf(MainDestination.Channel, MainDestination.Store, MainDestination.Project)

private val primaryDrawerItems = listOf(
    MainDestination.Settings,
    MainDestination.Routing,
    MainDestination.BackupRestore
)

private val helpItems = listOf(MainDestination.ShareApp)

@Composable
fun MainDrawerContent(
    drawerState: DrawerState, updates: CheckUpdateViewModel,
    onNavigate: (MainDestination) -> Unit
) {
    val result by updates.updateResult.collectAsStateWithLifecycle()
    val loading by updates.isLoading.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    LaunchedEffect(drawerState.isOpen) {
        if (drawerState.isOpen) updates.refreshDrawer()
    }
    ModalDrawerSheet(
        drawerState = drawerState,
        modifier = Modifier.fillMaxWidth(.86f),
        drawerShape = RoundedCornerShape(topEnd = 30.dp, bottomEnd = 30.dp),
        drawerContainerColor = if (dark) Color(0xFF071529) else Color(0xFFF3F7FD)
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            DrawerIdentity()
            DrawerSection(R.string.net_drawer_links, linkItems, dark, onNavigate)
            DrawerSection(R.string.net_drawer_manage, primaryDrawerItems, dark, onNavigate)
            DrawerSection(R.string.net_drawer_help, helpItems, dark, onNavigate)
        }
        val progress by updates.progress.collectAsStateWithLifecycle()
        val ready by updates.ready.collectAsStateWithLifecycle()
        val error by updates.drawerError.collectAsStateWithLifecycle()
        val transfer = progress
        val available = result?.hasUpdate == true
        val accent = if (dark) Color(0xFF73DFFF) else Color(0xFF065CE9)
        val ink = if (available) Color.White else accent
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (available) Color(0xFF075AD7) else accent.copy(alpha = .10f))
            .clickable(enabled = transfer == null, role = Role.Button) { updates.startDrawerUpdate() }
            .heightIn(min = 70.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading && !available) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.dp)
            else Icon(painterResource(MainDestination.CheckUpdate.iconRes), null, tint = ink)
            Column(Modifier.weight(1f)) {
                val title = when {
                    ready != null -> R.string.net_install
                    transfer?.verifying == true -> R.string.net_verify
                    transfer != null -> R.string.net_download
                    loading -> R.string.update_checking_for_update
                    available -> R.string.update_now
                    else -> R.string.update_check_for_update
                }
                Text(stringResource(title), color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (transfer != null) {
                    val percent = transfer.percent
                    val bar = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    if (percent == null || transfer.verifying) {
                        LinearProgressIndicator(modifier = bar, color = ink, trackColor = ink.copy(alpha = .25f))
                    } else {
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = bar,
                            color = ink, trackColor = ink.copy(alpha = .25f))
                    }
                }
                val failure = error
                Text(when {
                    failure != null -> stringResource(failure)
                    transfer != null -> transfer.bytes.toTrafficString() +
                        if (transfer.total > 0) " / " + transfer.total.toTrafficString() + "  ${transfer.percent}%" else ""
                    available -> stringResource(R.string.update_new_version_found, result?.latestVersion.orEmpty())
                    result != null -> stringResource(R.string.update_already_latest_version)
                    else -> "v" + BuildConfig.VERSION_NAME
                }, color = if (available) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (transfer != null) {
                TextButton(onClick = updates::cancelDownload) {
                    Text(stringResource(R.string.action_cancel), color = ink)
                }
            } else Icon(painterResource(R.drawable.ic_drawer_arrow), null, Modifier.size(16.dp), tint = ink)
        }
    }
}

@Composable
private fun DrawerIdentity() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.size(60.dp))
        Column {
            Text("NetiFay", color = MaterialTheme.colorScheme.onSurface,
                fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text("v" + BuildConfig.VERSION_NAME, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DrawerSection(@StringRes title: Int, entries: List<MainDestination>, dark: Boolean,
    onNavigate: (MainDestination) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(stringResource(title), Modifier.padding(horizontal = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Surface(shape = RoundedCornerShape(21.dp), color = if (dark) Color(0xFF102440) else Color.White) {
            Column {
                entries.forEachIndexed { index, item ->
                    val tint = when (item) {
                        MainDestination.Routing -> if (dark) Color(0xFFBDA9FF) else Color(0xFF7044D9)
                        MainDestination.BackupRestore -> if (dark) Color(0xFF58E4C9) else Color(0xFF007E71)
                        MainDestination.Project -> if (dark) Color(0xFFDEEBFF) else Color(0xFF203047)
                        MainDestination.Channel -> if (dark) Color(0xFF63DBFF) else Color(0xFF007FA9)
                        MainDestination.ShareApp -> if (dark) Color(0xFFBED3ED) else Color(0xFF506483)
                        else -> if (dark) Color(0xFF72B9FF) else Color(0xFF065CE9)
                    }
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp, end = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onNavigate(item) }
                        .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(item.iconRes), null, Modifier.background(tint.copy(alpha = .12f),
                            RoundedCornerShape(13.dp)).padding(8.dp).size(22.dp), tint = tint)
                        Text(stringResource(item.labelRes), Modifier.weight(1f), fontSize = 14.sp,
                            fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        Icon(painterResource(R.drawable.ic_drawer_arrow), null, Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
