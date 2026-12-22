package com.v2ray.ang.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionUsage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale
import com.v2ray.ang.R
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ServersCache

/**
 * Servers tab with collapsible groups and per-profile actions.
 */
@Composable
fun MainHomeScreen(
    requestCleanup: (String, Boolean) -> Unit,
    clearManual: () -> Unit,
    query: String,
    viewModel: MainViewModel,
    loadingServers: Boolean,
    onPurchase: () -> Unit,
    groups: List<GroupMapItem>,
    selectedGuid: String?,
    doubleColumn: Boolean,
    locate: com.v2ray.ang.dto.LocateTarget?,
    /** Subscription url by group id; null for the ungrouped bucket. */
    subUrlFor: (String) -> String?,
    /** Whether background auto-update is on for a subscription group. */
    autoUpdateFor: (String) -> Boolean,
    onToggleAutoUpdate: (String, Boolean) -> Unit,
    onEditSubscription: (String) -> Unit,
    onShareServer: (String, com.v2ray.ang.dto.entities.ProfileItem) -> Unit,
    onRemoveServer: (String) -> Unit,
    onRemoveSubscription: (String) -> Unit,
    onUpdateSubscription: (String) -> Unit,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var collapsed by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val grid = rememberLazyGridState()
    val rows = groups.associate { group ->
        key(group.id) {
            val servers by viewModel.serversForGroup(group.id).collectAsStateWithLifecycle()
            group.id to servers
        }
    }
    val ids = groups.map { it.id }
    val searching = query.isNotBlank()
    val expanded = if (searching) ids else ids.filterNot { it in collapsed }
    val checkEmpty = !searching && !loadingServers && rows.values.all { it.isEmpty() }
    var empty by remember(ids, checkEmpty) { mutableStateOf(false) }
    LaunchedEffect(ids, checkEmpty) {
        if (checkEmpty) empty = !viewModel.hasStoredServers(ids)
    }
    LaunchedEffect(query) {
        if (searching) grid.scrollToItem(0)
    }
    LaunchedEffect(locate, groups, rows, expanded, searching, empty) {
        if (searching) return@LaunchedEffect
        val target = locate ?: return@LaunchedEffect
        if (target.groupId !in expanded) {
            collapsed = ArrayList(collapsed - target.groupId)
            return@LaunchedEffect
        }
        val visibleIds = if (empty) ids.filterNot { it.isEmpty() } else ids
        val index = locateIndex(visibleIds, expanded, rows, target) ?: return@LaunchedEffect
        grid.scrollToItem(index)
        onAction(MainAction.LocateHandled)
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (doubleColumn) 2 else 1),
            state = grid,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 16.dp,
                vertical = 0.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(if (doubleColumn) 8.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            groups.forEach { group ->
                if (empty && group.id.isEmpty()) return@forEach
                val servers = rows[group.id].orEmpty()
                if (searching && servers.isEmpty()) return@forEach
                item(key = "header:${group.id}", span = { GridItemSpan(maxLineSpan) }) {
                    GroupCard(
                        viewModel = viewModel,
                        requestCleanup = requestCleanup,
                        clearManual = clearManual,
                        group = group,
                        count = servers.size,
                        isExpanded = group.id in expanded,
                        onToggleExpand = {
                            onAction(MainAction.SelectGroup(group.id))
                            if (!searching) collapsed = ArrayList(if (group.id in collapsed) collapsed - group.id else collapsed + group.id)
                        },
                        subUrl = subUrlFor(group.id),
                        autoUpdate = autoUpdateFor(group.id),
                        onToggleAutoUpdate = onToggleAutoUpdate,
                        onEditSubscription = onEditSubscription,
                        onRemoveSubscription = onRemoveSubscription,
                        onUpdateSubscription = onUpdateSubscription,
                        onAction = onAction
                    )
                }
                if (group.id in expanded) {
                    itemsIndexed(servers, key = { _, server -> "server:${group.id}:${server.guid}" }) { index, server ->
                        ServerRow(
                            server = server,
                            compact = doubleColumn,
                            first = index == 0,
                            last = index == servers.lastIndex,
                            rowGap = if (doubleColumn && index >= 2) 8.dp else 0.dp,
                            divider = index > 0 && !doubleColumn && servers[index - 1].guid != selectedGuid,
                            isSelected = server.guid == selectedGuid,
                            onClick = {
                                onAction(MainAction.SelectGroup(group.id))
                                onAction(MainAction.SelectServer(server.guid))
                            },
                            onShare = { onShareServer(server.guid, server.profile) },
                            onPing = { viewModel.testProfile(group.id, server.guid) },
                            onEdit = { onAction(MainAction.EditServer(server.guid, server.profile)) },
                            onRemove = { onRemoveServer(server.guid) }
                        )
                    }
                }
            }
            if (searching && !loadingServers && rows.values.all { it.isEmpty() }) {
                item(key = "no-results", span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.net_no_results), Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (empty) {
                item(key = "empty-store", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyServerStore(onPurchase)
                }
            }
        }


        Spacer(Modifier.height(8.dp))
    }
}

/* ---------------------------------------------------------------- power */

/** Green reads as "tunnel is up" everywhere on this screen. */
private val ConnectedGreen: Color
    @Composable get() = if (com.v2ray.ang.ui.compose.LocalDarkTheme.current) Color(0xFF33DB95) else Color(0xFF006943)

@Composable
fun ConnectionDashboard(viewModel: MainViewModel, state: MainUiState, modifier: Modifier,
    subscriptions: List<SubscriptionCache>,
    onToggle: () -> Unit, onServers: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lists = state.groups.map { group ->
        key(group.id) { viewModel.serversForGroup(group.id).collectAsStateWithLifecycle().value }
    }
    val selected = remember(lists, state.selectedGuid) {
        lists.firstNotNullOfOrNull { rows -> rows.firstOrNull { it.guid == state.selectedGuid } }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxHeight < 580.dp
        val gap = if (compact) 10.dp else 16.dp
        val powerSize = (maxHeight * .32f - 92.dp).coerceIn(80.dp, 112.dp)
        Column(Modifier.fillMaxSize().background(colors.background)
            .verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
            StatusHeader(viewModel, state.isRunning, state.connecting, state.findingServer, state.startError, powerSize, gap, onToggle, state)
            if (state.autoFailure != null && !state.isRunning && !state.connecting && !state.findingServer) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = onToggle) { Text(stringResource(R.string.net_auto_retry)) }
                    androidx.compose.material3.OutlinedButton(onClick = {
                        viewModel.setConnectionMode(ConnectionMode.MANUAL)
                        onServers()
                    }) { Text(stringResource(R.string.net_auto_manual)) }
                }
            }
            androidx.compose.material3.Surface(onClick = onServers,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {
                Column {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        val name = selected?.profile?.remarks.orEmpty()
                        ServerBadge(name)
                        Column(Modifier.weight(1f)) {
                            Text(serverTitle(name).takeIf { it.isNotBlank() } ?: stringResource(R.string.net_choose),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                            val latency = selected?.testDelayMillis ?: 0L
                            val detail = if (selected == null) stringResource(R.string.home_pick_config_hint)
                                else serverProtocolDescription(selected.profile) +
                                    if (latency > 0) " · " + stringResource(R.string.home_ping_ms, latency) else ""
                            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(painterResource(R.drawable.ic_net_forward), null, tint = colors.onSurfaceVariant)
                    }
                    val owner = selected?.profile?.subscriptionId
                    if (!owner.isNullOrBlank()) {
                        subscriptions.firstOrNull { it.guid == owner && it.subscription.url.isNotBlank() }
                            ?.subscription?.usage?.let { usage ->
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HorizontalDivider(color = colors.outlineVariant)
                                    SubscriptionDetails(usage)
                                }
                            }
                    }
                }
            }
            TrafficCard(viewModel, state.isRunning, compact)
            val ready = state.isRunning && !state.connecting && !state.isTesting
            val mode by viewModel.connectionMode.collectAsStateWithLifecycle()
            var expanded by remember { mutableStateOf(false) }
            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (ping in listOf(rtl, !rtl)) {
                    Box(Modifier.weight(1f)) {
                        androidx.compose.material3.Surface(
                            onClick = { if (ping) viewModel.testCurrentServerRealPing() else expanded = true },
                            enabled = if (ping) ready else !state.connecting,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
                            color = colors.surface
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp).heightIn(min = 72.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (ping && state.testingCurrent && state.isTesting) {
                                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(painterResource(if (ping) R.drawable.ic_srv_ping else R.drawable.ic_net_forward),
                                        null, Modifier.size(18.dp), tint = if (!ping || ready) colors.primary else colors.onSurfaceVariant)
                                }
                                Column(Modifier.weight(1f)) {
                                    val bulk = state.isTesting && !state.testingCurrent
                                    val showTitle = !ping || bulk || state.status == MainStatus.Connected ||
                                        state.status == MainStatus.Disconnected
                                    if (showTitle) {
                                        Text(stringResource(if (ping) R.string.net_ping_label else R.string.net_mode_label),
                                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(when {
                                        !ping -> stringResource(mode.title)
                                        bulk || state.status == MainStatus.Connected -> stringResource(R.string.net_probe)
                                        else -> viewModel.formatStatus(state.status)
                                    }, style = MaterialTheme.typography.bodySmall,
                                        color = if (showTitle) colors.onSurfaceVariant else colors.onSurface,
                                        modifier = Modifier.padding(vertical = if (showTitle) 0.dp else 8.dp))
                                }
                            }
                        }
                        if (!ping) androidx.compose.material3.DropdownMenu(expanded, { expanded = false }) {
                            for (choice in ConnectionMode.entries) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(stringResource(choice.option),
                                        fontWeight = if (choice == mode) FontWeight.Bold else FontWeight.Normal) },
                                    trailingIcon = {
                                        androidx.compose.material3.RadioButton(selected = choice == mode, onClick = null)
                                    },
                                    onClick = { expanded = false; viewModel.setConnectionMode(choice) }
                                )
                            }
                        }
                    }
                }
            }
            ExitLocationCard(state)
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val sec = totalSeconds % 60
    // Same locale as toSpeedString() right above it, so a Persian UI does not show
    // Persian digits for speed and Latin digits for the timer.
    return String.format(Locale.getDefault(), "%02d:%02d:%02d", h, m, sec)
}

/* ------------------------------------------------------------- header */

@Composable
private fun StatusHeader(
    viewModel: MainViewModel,
    isRunning: Boolean,
    connecting: Boolean,
    findingServer: Boolean,
    startError: Int?,
    powerSize: androidx.compose.ui.unit.Dp,
    gap: androidx.compose.ui.unit.Dp,
    onToggle: () -> Unit,
    state: MainUiState,
) {
    val connectedSince by remember(viewModel) {
        viewModel.uiState.map { it.traffic.connectedSince }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0L)

    // Only ask the daemon for ticks while this header is composed and resumed; a screen
    // nobody can see is not worth waking the other process once a second.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel, isRunning) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setTrafficSubscribed(true)
                Lifecycle.Event.ON_STOP -> viewModel.setTrafficSubscribed(false)
                else -> Unit
            }
        }
        // addObserver replays ON_CREATE/ON_START to bring a new observer up to the current
        // state, so this also covers "already started" and, via the isRunning key, a tunnel
        // that came up while we were composed. No extra explicit subscribe needed.
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setTrafficSubscribed(false)
        }
    }

    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isRunning, connectedSince) {
        if (!isRunning || connectedSince == 0L) {
            elapsedSeconds = 0L
            return@LaunchedEffect
        }
        while (true) {
            elapsedSeconds = ((android.os.SystemClock.elapsedRealtime() - connectedSince) / 1000).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PowerButton(powerSize = powerSize, isRunning = isRunning, connecting = connecting || findingServer, cancellable = findingServer, onClick = onToggle)
            Spacer(Modifier.height(gap / 2f))
            Text(
                text = stringResource(
                    when {
                        findingServer && state.refreshingSubs -> R.string.net_auto_refresh
                        state.retryingServer -> R.string.net_auto_next
                        findingServer -> R.string.net_finding_server
                        connecting -> R.string.net_connecting
                        isRunning && startError != null -> startError
                        isRunning -> R.string.home_connected
                        else -> R.string.home_disconnected
                    }
                ),
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = if (isRunning && startError == null) ConnectedGreen else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = when {
                    findingServer && state.scanTotal > 0 -> stringResource(R.string.net_auto_progress, state.scanned, state.scanTotal)
                    findingServer -> stringResource(R.string.action_cancel)
                    state.autoFailure != null && !isRunning && !connecting -> stringResource(state.autoFailure)
                    connecting -> "…"
                    isRunning && startError != null -> stringResource(R.string.acc_stop)
                    isRunning -> formatDuration(elapsedSeconds)
                    startError != null -> stringResource(startError)
                    else -> stringResource(R.string.net_tap)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
                fontSize = 13.sp, lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = if (startError != null && !isRunning) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SubscriptionLine(label: String, level: UsageLevel) {
    val dark = com.v2ray.ang.ui.compose.LocalDarkTheme.current
    val ink = when (level) {
        UsageLevel.Available -> if (dark) Color(0xFF61E6A3) else Color(0xFF006B41)
        UsageLevel.Low -> if (dark) Color(0xFFFFDA58) else Color(0xFF805900)
        UsageLevel.Finished -> if (dark) Color(0xFFFF9292) else Color(0xFFB52030)
        UsageLevel.Unknown -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(10.dp).background(if (level == UsageLevel.Low) Color(0xFFFFC400) else ink, CircleShape))
        Text(label, Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyMedium, fontSize = 15.sp, lineHeight = 24.sp)
    }
}

private fun Long.remainingLabel(): String =
    if (this in (195L * 1024 * 1024 * 1024 / 100) until (2L * 1024 * 1024 * 1024))
        "${this / (1024 * 1024)} MB"
    else toTrafficString()

@Composable
internal fun SubscriptionDetails(usage: SubscriptionUsage) {
    usage.total?.let { total ->
        val remaining = usage.remaining
        val label = when {
            remaining == null -> stringResource(R.string.net_sub_total, total.toTrafficString())
            remaining <= 0L -> stringResource(R.string.net_sub_empty)
            else -> stringResource(R.string.net_sub_remaining, remaining.remainingLabel(), total.toTrafficString())
        }
        SubscriptionLine(label, UsageLevel.volume(remaining))
    }
    val expiry = usage.expiresAt ?: return
    var now by remember(expiry) { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(expiry) {
        while (now < expiry) {
            delay(UsageLevel.nextChangeSeconds(expiry - now) * 1000L)
            now = System.currentTimeMillis() / 1000L
        }
    }
    val seconds = expiry - now
    val label = when {
        seconds <= 0 -> stringResource(R.string.net_sub_expired)
        seconds >= 86400 -> stringResource(R.string.net_sub_days, seconds / 86400, seconds / 3600 % 24)
        seconds >= 3600 -> stringResource(R.string.net_sub_hours, seconds / 3600, seconds / 60 % 60)
        else -> stringResource(R.string.net_sub_minutes, (seconds + 59) / 60)
    }
    SubscriptionLine(label, UsageLevel.time(seconds))
}

@Composable
private fun TrafficCard(viewModel: MainViewModel, running: Boolean, compact: Boolean) {
    val data by remember(viewModel) {
        viewModel.uiState.map { it.traffic }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = TrafficUiState())
    val colors = MaterialTheme.colorScheme
    val samples = remember(data.downSamples, data.upSamples, running) {
        if (!running) emptyList() else data.downSamples.zip(data.upSamples) { down, up -> down + up }.takeLast(28)
    }
    androidx.compose.material3.Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = if (compact) 7.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpeedValue("↓ " + stringResource(R.string.home_download), if (running) data.downSpeed else 0.0)
            Sparkline(samples, colors.primary, Modifier.weight(1f).height(36.dp))
            SpeedValue("↑ " + stringResource(R.string.home_upload), if (running) data.upSpeed else 0.0)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SpeedValue(label: String, speed: Double) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(speed.toLong().toSpeedString(), fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum", textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
    }
}

/**
 * Minimal filled line chart. With no data it draws a flat baseline rather than
 * nothing, so the card keeps its height and the layout never jumps.
 */
@Composable
private fun Sparkline(samples: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        if (samples.size < 2 || samples.none { it > 0f }) {
            drawLine(
                color = color.copy(alpha = 0.5f),
                start = Offset(0f, h / 2f),
                end = Offset(w, h / 2f),
                strokeWidth = 2f
            )
            return@Canvas
        }

        val peak = (samples.maxOrNull() ?: 0f).coerceAtLeast(1f)
        val step = w / (samples.size - 1)
        fun pointAt(i: Int) = Offset(i * step, h - (samples[i] / peak) * (h - 2f) - 1f)

        val line = Path().apply {
            moveTo(pointAt(0).x, pointAt(0).y)
            for (i in 1 until samples.size) lineTo(pointAt(i).x, pointAt(i).y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(area, color = color.copy(alpha = 0.18f))
        drawPath(line, color = color, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
    }
}

@Composable
private fun PowerButton(powerSize: androidx.compose.ui.unit.Dp, isRunning: Boolean, connecting: Boolean, cancellable: Boolean, onClick: () -> Unit) {

    val accent by animateColorAsState(if (isRunning) Color(0xFF00A66A) else Color(0xFF007BFF), label = "power")
    val top by animateColorAsState(if (isRunning) Color(0xFF00A966) else Color(0xFF00BAFF), tween(260), label = "powerTop")
    val bottom by animateColorAsState(if (isRunning) Color(0xFF005D3A) else Color(0xFF0329B2), tween(260), label = "powerBottom")
    val gradient = listOf(top, bottom)
    Box(Modifier.fillMaxWidth().height(powerSize + 48.dp)
        .background(Brush.radialGradient(listOf(accent.copy(alpha = .09f), Color.Transparent))),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(powerSize).drawBehind {
            drawCircle(accent.copy(alpha = .04f), size.minDimension / 2 + 18.dp.toPx())
            drawCircle(accent.copy(alpha = .08f), size.minDimension / 2 + 9.dp.toPx())
        }.shadow(10.dp, CircleShape, ambientColor = accent, spotColor = accent)
            .clip(CircleShape).background(Brush.linearGradient(gradient))
            .border(2.dp, Color.White.copy(alpha = .86f), CircleShape)
            .clickable(enabled = !connecting || cancellable, role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = if (cancellable) stringResource(R.string.action_cancel) else null, onClick = onClick),
            contentAlignment = Alignment.Center) {
            if (connecting) androidx.compose.material3.CircularProgressIndicator(
                Modifier.size(powerSize * .44f), color = Color.White, strokeWidth = 3.dp)
            else Icon(painterResource(R.drawable.ic_power_24dp),
                stringResource(if (isRunning) R.string.acc_stop else R.string.acc_start),
                Modifier.size(powerSize * .44f), tint = Color.White)
        }
    }
}

private val flagPattern = Regex("[\\x{1F1E6}-\\x{1F1FF}]{2}")
private fun serverTitle(name: String) = flagPattern.replaceFirst(name, "").trim().ifEmpty { name }

@Composable
private fun ServerBadge(name: String) {
    val flag = remember(name) { flagPattern.find(name)?.value }
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center) {
        if (flag != null) Text(flag, fontSize = 21.sp)
        else Icon(painterResource(R.drawable.ic_nav_servers), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/* ----------------------------------------------------------- group card */

@Composable
private fun GroupCard(
    viewModel: MainViewModel,
    requestCleanup: (String, Boolean) -> Unit,
    clearManual: () -> Unit,
    count: Int,
    group: GroupMapItem,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    subUrl: String?,
    autoUpdate: Boolean,
    onToggleAutoUpdate: (String, Boolean) -> Unit,
    onEditSubscription: (String) -> Unit,
    onRemoveSubscription: (String) -> Unit,
    onUpdateSubscription: (String) -> Unit,
    onAction: (MainAction) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isSubscription = group.id.isSubscriptionGroup()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    var manual by remember { mutableStateOf(false) }
    val name = group.remarks.ifEmpty { stringResource(R.string.home_manual_group) }
    val colors = MaterialTheme.colorScheme
    val dark = com.v2ray.ang.ui.compose.LocalDarkTheme.current
    val headerBlue = if (dark) Color(0xFF75B8FF) else Color(0xFF065CE9)
    val headerShape = RoundedCornerShape(20.dp)
    // Leave space outside the shadow layer before the first grid row.
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = if (isExpanded && count > 0) 8.dp else 0.dp)
        .shadow(if (dark) 4.dp else 3.dp, headerShape, clip = true)
        .background(colors.surface).additionPulse(group = group.id).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onToggleExpand).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ServerBadge("")
            Column(Modifier.weight(1f)) {
                Text(name, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.home_group_server_count, count),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(painterResource(R.drawable.ic_srv_expand), null,
                Modifier.size(22.dp).rotate(if (isExpanded) 180f else 0f),
                tint = headerBlue)
        }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        IconButton(onClick = { viewModel.testWholeGroup(group.id) },
            enabled = count > 0 && !state.isTesting && !state.connecting) {
            Icon(painterResource(R.drawable.ic_srv_ping), stringResource(R.string.net_group_ping_all),
                modifier = Modifier.size(22.dp), tint = headerBlue)
        }
        if (isSubscription && !subUrl.isNullOrBlank()) {
            IconButton(onClick = { onUpdateSubscription(group.id) }) {
                Icon(painterResource(R.drawable.ic_srv_refresh), stringResource(R.string.title_sub_update),
                    modifier = Modifier.size(22.dp), tint = headerBlue)
            }
        }
        IconButton(onClick = { menuOpen = true }) {
            Icon(painterResource(R.drawable.ic_srv_more), stringResource(R.string.acc_more),
                tint = headerBlue)
        }
    }

    if (menuOpen) {
        val close = { menuOpen = false; manual = false }
        fun groupAction(action: MainAction) {
            close()
            onAction(MainAction.SelectGroup(group.id))
            onAction(action)
        }
        ServerSheet(if (manual) stringResource(R.string.net_manual) else name,
            visibleRows = when {
                isSubscription -> if (subUrl.isNullOrBlank()) 7 else 9
                group.id == ALL_GROUP -> 3
                else -> 5
            },
            dismiss = close, back = if (manual) ({ manual = false }) else null) {
            key(manual) {
                if (manual) {
                    ManualOptions { groupAction(it) }
                } else {
                    SheetOption(R.string.net_group_sort) { groupAction(MainAction.SortByTestResults) }
                    if (isSubscription) {
                        SheetOption(R.string.title_sub_update) { close(); onUpdateSubscription(group.id) }
                        SheetOption(R.string.net_group_edit) { close(); onEditSubscription(group.id) }
                        SheetOption(R.string.home_sub_auto_update, checked = autoUpdate) {
                            onToggleAutoUpdate(group.id, !autoUpdate)
                        }
                        if (!subUrl.isNullOrBlank()) {
                            SheetOption(R.string.acc_share) {
                                close()
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, subUrl)
                                }
                                context.startActivity(android.content.Intent.createChooser(send, name))
                            }
                            SheetOption(R.string.home_copy_sub_url) { close(); onAction(MainAction.ShareSubUrl(subUrl)) }
                        }
                    } else if (group.id != ALL_GROUP) {
                        SheetOption(R.string.net_manual) { manual = true }
                        if (group.id.isEmpty()) SheetOption(R.string.net_clear_manual, danger = true) {
                            close()
                            clearManual()
                        }
                    }
                    SheetOption(R.string.title_del_duplicate_config, danger = true) {
                        close()
                        requestCleanup(group.id, false)
                    }
                    SheetOption(R.string.title_del_invalid_config, danger = true) {
                        close()
                        requestCleanup(group.id, true)
                    }
                    if (isSubscription) {
                        SheetOption(R.string.home_delete_subscription, danger = true) {
                            close()
                            confirmDelete = true
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.home_delete_subscription)) },
            text = { Text(stringResource(R.string.confirm_delete_subscription_group)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onRemoveSubscription(group.id)
                }) {
                    Text(
                        text = stringResource(android.R.string.ok),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun ServerRow(
    server: ServersCache,
    compact: Boolean,
    first: Boolean,
    last: Boolean,
    rowGap: androidx.compose.ui.unit.Dp,
    divider: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    /** null hides the share icon, as for configs that belong to a subscription */
    onShare: (() -> Unit)?,
    onPing: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val delay = server.testDelayMillis
    if (compact) {
        CompactServerCard(server.guid, server.profile.remarks, serverProtocolDescription(server.profile),
            delay, isSelected, onClick, onEdit, onPing, onShare, onRemove,
            modifier = Modifier.padding(top = rowGap))
        return
    }
    val top = if (first) 20.dp else 0.dp
    val bottom = if (last) 20.dp else 0.dp
    Column(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(colors.surface)
        .padding(horizontal = 6.dp).padding(top = if (first) 6.dp else 0.dp, bottom = if (last) 6.dp else 0.dp)) {
        if (divider && !isSelected) HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) selectedServerColor() else colors.surface)
            .additionPulse(server = server.guid),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).selectable(selected = isSelected, onClick = onClick)
                .heightIn(min = 68.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ServerBadge(server.profile.remarks)
                Column(Modifier.weight(1f)) {
                    Text(serverTitle(server.profile.remarks),
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(serverProtocolDescription(server.profile), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (delay != 0L) Latency(delay)
            }
            ServerPopup(server.guid, onEdit, onPing, onShare, onRemove)
        }
    }
}

@Composable
internal fun CompactServerCard(
    guid: String, name: String, protocol: String, delay: Long, selected: Boolean,
    select: () -> Unit, edit: () -> Unit, ping: () -> Unit, share: (() -> Unit)?, remove: () -> Unit,
    modifier: Modifier = Modifier, details: String? = null
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth().clip(shape)
        .background(if (selected) selectedServerColor() else colors.surface)
        .border(1.dp, if (selected) colors.primary else colors.outlineVariant.copy(alpha = .55f), shape)
        .additionPulse(server = guid)
        .selectable(selected = selected, onClick = select)
        .padding(top = 10.dp, bottom = 3.dp)) {
        Text(name, Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (details != null) Text(details, Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(protocol, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when {
                    delay < 0 -> stringResource(R.string.toast_failure)
                    delay == 0L -> "—"
                    else -> "$delay ms"
                }, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when {
                        delay == 0L -> colors.onSurfaceVariant
                        delay in 1L..500L -> ConnectedGreen
                        else -> colors.error
                    })
            }
            ServerPopup(guid, edit, ping, share, remove)
        }
    }
}

@Composable
internal fun selectedServerColor(): Color =
    if (com.v2ray.ang.ui.compose.LocalDarkTheme.current) Color(0xFF1D4975) else Color(0xFFD9ECFF)

@Composable
internal fun ServerPopup(guid: String, onEdit: () -> Unit, onPing: () -> Unit,
                         onShare: (() -> Unit)?, onRemove: () -> Unit) {
    var expanded by remember(guid) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_srv_more), stringResource(R.string.acc_more),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.width(188.dp), shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            ServerOption(R.string.acc_edit, R.drawable.ic_srv_edit) { expanded = false; onEdit() }
            ServerOption(R.string.net_ping, R.drawable.ic_srv_ping) { expanded = false; onPing() }
            if (onShare != null) ServerOption(R.string.acc_share, R.drawable.ic_srv_share) {
                expanded = false
                onShare()
            }
            HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ServerOption(R.string.acc_delete, R.drawable.ic_srv_delete, true) { expanded = false; onRemove() }
        }
    }
}

@Composable
private fun ServerOption(label: Int, icon: Int, destructive: Boolean = false, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = com.v2ray.ang.ui.compose.LocalDarkTheme.current
    val danger = if (dark) Color(0xFFFF858E) else Color(0xFFDC3545)
    val accent = if (dark) Color(0xFF59D9FF) else Color(0xFF065CE9)
    DropdownMenuItem(
        modifier = Modifier.padding(horizontal = 5.dp).clip(RoundedCornerShape(11.dp)),
        text = { Text(stringResource(label), fontSize = 14.sp, color = if (destructive) danger else colors.onSurface) },
        leadingIcon = { Icon(painterResource(icon), null, Modifier.size(19.dp),
            tint = if (destructive) danger else accent) },
        onClick = action
    )
}

@Composable
private fun Latency(delay: Long) {
    Text(if (delay < 0) stringResource(R.string.toast_failure) else stringResource(R.string.home_ping_ms, delay),
        fontSize = 12.sp, color = if (delay <= 0 || delay > 500) MaterialTheme.colorScheme.error else ConnectedGreen)
}

/* ------------------------------------------------------ import buttons */

@Composable
private fun ImportShortcutRow(onAction: (MainAction) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ShortcutButton(
            iconRes = R.drawable.ic_copy,
            labelRes = R.string.home_clipboard,
            modifier = Modifier.weight(1f)
        ) { onAction(MainAction.ImportClipboard) }

        ShortcutButton(
            iconRes = R.drawable.ic_scan_24dp,
            labelRes = R.string.home_qrcode,
            modifier = Modifier.weight(1f)
        ) { onAction(MainAction.ImportQRcode) }
    }
}

@Composable
private fun ShortcutButton(
    iconRes: Int,
    labelRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}
