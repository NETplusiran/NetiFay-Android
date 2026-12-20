package com.v2ray.ang.ui.main
import androidx.compose.foundation.layout.height

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.v2ray.ang.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MainTopBar(
    onGroupPing: (() -> Unit)?,
    clearManual: (() -> Unit)?,
    groupTitle: String,
    isLoading: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    onSearchToggle: (Boolean) -> Unit,
    onMenuClick: () -> Unit,
    onAdd: () -> Unit,
    onSubscriptions: () -> Unit,
    tabbed: Boolean,
    onToggleTabs: () -> Unit,
    menuTitle: String,
    onMoreMenuAction: (MainMoreMenuAction) -> Unit
) {

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var showMenu by remember { mutableStateOf(false) }

    if (showMenu) {
        ServerSheet(menuTitle, dismiss = { showMenu = false }, visibleRows = MainMoreMenuAction.entries.size + 2) {
            SheetOption(R.string.title_sub_setting, R.drawable.ic_subscriptions_24dp) {
                showMenu = false
                onSubscriptions()
            }
            SheetOption(R.string.net_group_tabs, checked = tabbed) {
                showMenu = false
                onToggleTabs()
            }
            if (clearManual != null) SheetOption(R.string.net_clear_manual, danger = true) {
                showMenu = false
                clearManual()
            }
            MainMoreMenuAction.entries.forEach { action ->
                SheetOption(action.labelRes, danger = action == MainMoreMenuAction.DeleteDuplicate ||
                    action == MainMoreMenuAction.DeleteInvalid) {
                    showMenu = false
                    onMoreMenuAction(action)
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { focusManager.clearFocus(); onMenuClick() }) {
                Icon(painterResource(R.drawable.ic_drawer_menu), stringResource(R.string.acc_open_menu))
            }
            Text(groupTitle, Modifier.weight(1f).padding(horizontal = 6.dp),
                fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { focusManager.clearFocus(); onAdd() }) {
                Icon(painterResource(R.drawable.ic_nav_add), stringResource(R.string.acc_add),
                    tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { if (showSearch) onSearchClose() else onSearchToggle(true) }) {
                if (showSearch) Icon(painterResource(R.drawable.ic_nav_add), stringResource(R.string.net_close),
                    Modifier.rotate(45f))
                else Icon(painterResource(R.drawable.ic_srv_search), stringResource(R.string.acc_search))
            }
            if (tabbed) IconButton(enabled = onGroupPing != null, onClick = { onGroupPing?.invoke() }) {
                Icon(painterResource(R.drawable.ic_srv_ping), stringResource(R.string.net_group_ping_all))
            }
            IconButton(onClick = { focusManager.clearFocus(); showMenu = true }) {
                Icon(painterResource(R.drawable.ic_srv_more), stringResource(R.string.acc_more))
            }
        }
        if (isLoading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
        else androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
        if (showSearch) {
            val focus = remember { FocusRequester() }
            val paper = MaterialTheme.colorScheme.surface
            TextField(value = searchQuery, onValueChange = onSearchQueryChange, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
                placeholder = { Text(stringResource(R.string.net_search_server)) },
                shape = RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = paper, unfocusedContainerColor = paper,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
    }
}
