package com.v2ray.ang.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.material3.*
import com.v2ray.ang.ui.compose.*

enum class MainTab(val iconRes: Int, val labelRes: Int) {
    Home(R.drawable.ic_nav_home, R.string.nav_home),
    Servers(R.drawable.ic_nav_servers, R.string.net_servers),
    Store(R.drawable.ic_nav_store, R.string.nav_store),
    PerApp(R.drawable.ic_nav_apps, R.string.nav_per_app)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainNavBar(running: Boolean, connecting: Boolean, onPower: () -> Unit,
    adding: Boolean, setAdding: (Boolean) -> Unit, onAddSubscription: () -> Unit, selectedTab: MainTab, onTabSelected: (MainTab) -> Unit, onAction: (MainAction) -> Unit) {
    if (adding) {
        var manual by remember { mutableStateOf(false) }
        val close = { setAdding(false) }
        ServerSheet(stringResource(if (manual) R.string.net_manual else R.string.net_shop_add),
            visibleRows = 5,
            dismiss = close, back = if (manual) ({ manual = false }) else null) {
            key(manual) {
                if (manual) ManualOptions { action -> close(); onAction(action) }
                else {
                    SheetOption(ImportMenuAction.QRCode.labelRes, R.drawable.ic_scan_24dp) {
                        close()
                        onAction(ImportMenuAction.QRCode.action)
                    }
                    SheetOption(ImportMenuAction.Clipboard.labelRes, R.drawable.ic_copy) {
                        close()
                        onAction(ImportMenuAction.Clipboard.action)
                    }
                    SheetOption(R.string.acc_add_subscription, R.drawable.ic_subscriptions_24dp) {
                        close()
                        onAddSubscription()
                    }
                    SheetOption(ImportMenuAction.LocalFile.labelRes, R.drawable.ic_file_24dp) {
                        close()
                        onAction(ImportMenuAction.LocalFile.action)
                    }
                    SheetOption(R.string.net_manual, R.drawable.ic_srv_edit) { manual = true }
                }
            }
        }
    }
    val dark = LocalDarkTheme.current
    val activeTint = if (dark) Color(0xFF59D9FF) else Color(0xFF065CE9)
    val activeBackground = if (dark) Color(0xFF163960) else Color(0xFFEAF4FF)
    val idleTint = if (dark) Color(0xFFF2F7FF) else Color(0xFF112239)
    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
        .padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Surface(Modifier.weight(1f), shape = RoundedCornerShape(32.dp), shadowElevation = 9.dp) {
            Row(Modifier.padding(6.dp)) {
                MainTab.entries.forEach { tab ->
                    val active = tab == selectedTab
                    val highlight by animateColorAsState(
                        if (active) activeBackground else Color.Transparent, label = "tabHighlight"
                    )
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(28.dp))
                        .background(highlight)
                        .selectable(active, role = Role.Tab, onClick = { onTabSelected(tab) }),
                        contentAlignment = Alignment.Center) {
                        Icon(painterResource(tab.iconRes), stringResource(tab.labelRes),
                            Modifier.size(22.dp), tint = if (active) activeTint else idleTint)
                    }
                }
            }
        }
        val power = selectedTab == MainTab.Servers
        val gradient = when {
            power && running -> listOf(Color(0xFF00A966), Color(0xFF005D3A))
            power -> listOf(Color(0xFF00BAFF), Color(0xFF0054FF), Color(0xFF0329B2))
            else -> listOf(Color(0xFF0052FA), Color(0xFF00CDE9))
        }
        Box(Modifier.size(60.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(Brush.linearGradient(gradient))
            .clickable(enabled = !power || !connecting, role = Role.Button) {
                if (power) onPower() else setAdding(true)
            }, contentAlignment = Alignment.Center) {
            if (power && connecting) {
                CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                val label = if (!power) R.string.acc_add else if (running) R.string.acc_stop else R.string.acc_start
                Icon(painterResource(if (power) R.drawable.ic_nav_power else R.drawable.ic_nav_add),
                    stringResource(label), Modifier.size(28.dp), tint = Color.White)
            }
        }
    }
}

@Composable
fun BrandHeader(store: Boolean, onMenu: () -> Unit) {
    if (store) {
        Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(60.dp),
            contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.nav_store), fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }
        return
    }
    val dark = LocalDarkTheme.current
    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(52.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = onMenu) {
            Icon(painterResource(R.drawable.ic_drawer_menu), stringResource(R.string.acc_open_menu))
        }
        Text(if (androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "fa") "نتیفای" else "NetiFay", fontWeight = FontWeight.Bold, fontSize = 22.sp)
        IconButton(onClick = { ThemeManager.setThemeMode(if (dark) "1" else "2") }) {
            val tint = LocalContentColor.current
            val label = stringResource(R.string.title_pref_ui_mode_night)
            androidx.compose.foundation.Canvas(Modifier.size(24.dp).semantics { contentDescription = label }) {
                val u = size.minDimension / 24f
                val stroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round)
                if (dark) {
                    drawCircle(tint, radius = 4.8f * u, style = stroke)
                    repeat(8) { i ->
                        val angle = i * Math.PI / 4
                        val direction = Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
                        drawLine(tint, center + direction * (8f * u), center + direction * (10.5f * u),
                            strokeWidth = stroke.width, cap = StrokeCap.Round)
                    }
                } else {
                    val moon = Path().apply {
                        moveTo(21.5f * u, 14f * u)
                        cubicTo(19f * u, 25f * u, 2.5f * u, 23.5f * u, 2.5f * u, 12f * u)
                        cubicTo(2.5f * u, 7f * u, 6f * u, 3f * u, 10f * u, 2.5f * u)
                        cubicTo(7f * u, 10f * u, 14f * u, 17f * u, 21.5f * u, 14f * u)
                        close()
                    }
                    drawPath(moon, tint, style = stroke)
                }
            }
        }
    }
}


@Composable
internal fun ManualOptions(onAction: (MainAction) -> Unit) {
    ImportMenuAction.entries.filter { it.action is MainAction.ImportManually }.forEach { entry ->
        SheetOption(entry.labelRes, R.drawable.ic_srv_edit) { onAction(entry.action) }
    }
}
