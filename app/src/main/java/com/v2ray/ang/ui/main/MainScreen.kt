package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.subscription.SubscriptionsViewModel
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.QRCodeDialog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    updates: com.v2ray.ang.ui.checkupdate.CheckUpdateViewModel,
    subscriptionsViewModel: SubscriptionsViewModel,
    onAddSubscription: () -> Unit,
    onEditSubscription: (String) -> Unit,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
) {
    val uiState by remember(mainViewModel) {
        mainViewModel.uiState.map { it.copy(traffic = TrafficUiState()) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = MainUiState())
    val selectHint = androidx.compose.ui.res.stringResource(R.string.home_pick_config_hint)
    val snackbarHostState = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val displayText = mainViewModel.formatStatus(uiState.status)
    val selectedGuid = uiState.selectedGuid
    val doubleColumnDisplay = uiState.doubleColumnDisplay
    val confirmRemove = uiState.confirmRemove
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap

    val isDarkTheme = LocalDarkTheme.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.Home) }
    val subsLoading by subscriptionsViewModel.isLoading.collectAsStateWithLifecycle()
    val subsList by subscriptionsViewModel.subsFlow.collectAsStateWithLifecycle()
    // MainViewModel reads groups straight from storage; the subscriptions ViewModel keeps a
    // snapshot. A subscription imported from the home screen changes the groups but not that
    // snapshot, so its url was missing (no copy-url button on the card). Resync on every change.
    LaunchedEffect(groups, uiState.subscriptionRevision) { subscriptionsViewModel.reload() }
    var subsWereLoading by remember { mutableStateOf(false) }
    LaunchedEffect(subsLoading) {
        // An in-app subscription update just finished: pull the new configs into the pager.
        if (subsWereLoading && !subsLoading) onAction(MainAction.RefreshGroups)
        subsWereLoading = subsLoading
    }


    val searchQuery = uiState.searchQuery
    var tabbed by rememberSaveable { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(searchQuery.isNotEmpty()) }
    val addition = uiState.addedTarget
    LaunchedEffect(addition) {
        if (addition == null) return@LaunchedEffect
        adding = false
        showSearch = false
        selectedTab = MainTab.Servers
    }
    LaunchedEffect(addition, uiState.locateTarget, tabbed, groups.any { it.id == addition?.groupId }) {
        if (addition == null) return@LaunchedEffect
        if (tabbed && addition.serverGuid.isEmpty()) {
            if (groups.none { it.id == addition.groupId }) return@LaunchedEffect
        } else if (uiState.locateTarget == addition) {
            kotlinx.coroutines.delay(15000)
            mainViewModel.finishAddition(addition)
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(3600)
        mainViewModel.finishAddition(addition)
    }
    var confirmManual by remember { mutableStateOf(false) }
    if (confirmManual) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmManual = false },
            title = { Text(stringResource(R.string.net_clear_manual)) },
            text = { Text(stringResource(R.string.net_clear_manual_confirm)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmManual = false
                    mainViewModel.clearManualServers()
                }) { Text(stringResource(android.R.string.ok), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmManual = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
    val activeGroup = groups.firstOrNull { it.id == uiState.selectedGroupId }
    val groupTitle = activeGroup?.remarks?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home_manual_group)
    var pendingCleanup by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val cleanup = pendingCleanup
    val cleanupGroup = groups.firstOrNull { it.id == cleanup?.first }
    val cleanupName = cleanupGroup?.remarks?.ifBlank { null } ?: stringResource(R.string.home_manual_group)
    fun confirmCleanup() {
        pendingCleanup = null
        if (cleanup != null && cleanupGroup != null)
            mainViewModel.cleanGroup(cleanup.first, cleanup.second)
    }
    LaunchedEffect(cleanup, cleanupGroup) {
        if (cleanupGroup == null) pendingCleanup = null
    }
    var showRemoveConfirm by remember { mutableStateOf<String?>(null) }

    var shareTarget by remember { mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null) }
    val removeServer: (String) -> Unit = { guid ->
        if (confirmRemove) showRemoveConfirm = guid else onAction(MainAction.RemoveServer(guid))
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { groups.size.coerceAtLeast(1) }
    )

    val lazyListStates = remember { mutableStateMapOf<String, LazyListState>() }
    val lazyGridStates = remember { mutableStateMapOf<String, LazyGridState>() }

    LaunchedEffect(groups) {
        val validGroupIds = groups.map { it.id }.toSet()
        lazyListStates.keys.retainAll(validGroupIds)
        lazyGridStates.keys.retainAll(validGroupIds)
    }

    LaunchedEffect(groups, uiState.selectedGroupId, selectedTab, tabbed) {
        if (!tabbed || selectedTab != MainTab.Servers) return@LaunchedEffect
        if (groups.isEmpty()) return@LaunchedEffect
        val selectedIndex = groups.indexOfFirst { it.id == uiState.selectedGroupId }
            .takeIf { it >= 0 } ?: 0
        if (!pagerState.isScrollInProgress && pagerState.settledPage != selectedIndex) {
            pagerState.scrollToPage(selectedIndex)
        }
    }

    val latestGroups by rememberUpdatedState(groups)
    val latestSelectedGroup by rememberUpdatedState(uiState.selectedGroupId)

    LaunchedEffect(pagerState, selectedTab, tabbed, addition) {
        if (!tabbed || selectedTab != MainTab.Servers) return@LaunchedEffect
        var initial = true
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val currentGroups = latestGroups
                // On entry the pager can still report the page from the previous visit.
                if (initial) {
                    initial = false
                    if (currentGroups.getOrNull(page)?.id != latestSelectedGroup) return@collect
                }
                if (addition != null && currentGroups.none { it.id == addition.groupId }) return@collect
                if (page in currentGroups.indices && currentGroups[page].id != latestSelectedGroup) {
                    onAction(MainAction.SelectGroup(currentGroups[page].id))
                }
            }
    }

    androidx.activity.compose.BackHandler(selectedTab != MainTab.Home && !drawerState.isOpen && !adding) {
        if (showSearch) {
            showSearch = false
            onAction(MainAction.Search(""))
        } else selectedTab = MainTab.Home
    }

    MainDialogs(
        cleanupName = cleanupName,
        showDelDuplicateConfirm = cleanupGroup != null && cleanup?.second == false,
        onDismissDelDuplicate = { pendingCleanup = null },
        onConfirmDelDuplicate = { confirmCleanup() },
        showDelInvalidConfirm = cleanupGroup != null && cleanup?.second == true,
        onDismissDelInvalid = { pendingCleanup = null },
        onConfirmDelInvalid = { confirmCleanup() },
        showRemoveConfirm = showRemoveConfirm,
        onDismissRemove = { showRemoveConfirm = null },
        onConfirmRemove = { guid -> showRemoveConfirm = null; onAction(MainAction.RemoveServer(guid)) }
    )

    if (shareTarget != null) {
        val (guid, profile, more) = shareTarget!!
        ShareMethodDialog(
            guid = guid,
            profile = profile,
            more = more,
            onDismiss = { shareTarget = null },
            onAction = onAction,
            onRemove = removeServer,
        )
    }
    if (shareQRCodeBitmap != null) {
        QRCodeDialog(bitmap = shareQRCodeBitmap, onDismiss = { onAction(MainAction.DismissQRCodeDialog) })
    }

    ModalNavigationDrawer(
        gesturesEnabled = selectedTab != MainTab.Store || drawerState.isOpen,
        drawerState = drawerState,
        drawerContent = {
            MainDrawerContent(
                updates = updates,
                drawerState = drawerState,
                onNavigate = { route ->
                    scope.launch {
                        drawerState.close()
                        if (drawerState.isClosed) onNavigate(route)
                    }
                }
            )
        }
    ) {
        Scaffold(
            snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) },
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
            topBar = {
                if (selectedTab != MainTab.Servers) BrandHeader(store = selectedTab == MainTab.Store) { scope.launch { drawerState.open() } }
                else MainTopBar(
                    onGroupPing = if (tabbed && !uiState.isTesting && !uiState.connecting) {
                        groups.getOrNull(pagerState.currentPage)?.let { group ->
                            { mainViewModel.testWholeGroup(group.id) }
                        }
                    } else null,
                    clearManual = if (tabbed && uiState.selectedGroupId.isEmpty()) ({ confirmManual = true }) else null,
                    tabbed = tabbed,
                    onToggleTabs = { tabbed = !tabbed },
                    menuTitle = groupTitle,
                    groupTitle = if (tabbed) groupTitle else androidx.compose.ui.res.stringResource(R.string.net_servers),
                    isLoading = isLoading || subsLoading,
                    showSearch = showSearch,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { query: String ->
                        onAction(MainAction.Search(query))
                    },
                    onSearchClose = {
                        onAction(MainAction.Search(""))
                        showSearch = false
                    },
                    onSearchToggle = { show ->
                        showSearch = show
                        if (!show) onAction(MainAction.Search(""))
                    },
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onAdd = { adding = true },
                    onSubscriptions = { onNavigate(MainDestination.Subscriptions) },
                    onMoreMenuAction = { action ->
                        when (action) {
                            MainMoreMenuAction.RestartService -> onAction(MainAction.RestartService)
                            MainMoreMenuAction.DeleteDuplicate -> pendingCleanup = uiState.selectedGroupId to false
                            MainMoreMenuAction.DeleteInvalid -> pendingCleanup = uiState.selectedGroupId to true
                            MainMoreMenuAction.ExportAll -> onAction(MainAction.ExportAll)
                            MainMoreMenuAction.LocateSelected -> {
                                showSearch = false
                                onAction(MainAction.Search(""))
                                onAction(MainAction.LocateSelectedServer)
                            }
                            MainMoreMenuAction.SortByTestResults -> onAction(MainAction.SortByTestResults)
                            MainMoreMenuAction.UpdateSubscriptions -> onAction(MainAction.UpdateSubscriptions)
                        }
                    }
                )
            },
            bottomBar = {
                Column {
                    androidx.compose.animation.AnimatedVisibility(visible = selectedTab == MainTab.Servers && (uiState.isTesting || uiState.status is MainStatus.TestProgress)) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(displayText, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.bodySmall)
                            androidx.compose.material3.TextButton(onClick = { onAction(MainAction.CancelTesting) }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    }
                    MainNavBar(
                        running = isRunning, connecting = uiState.connecting,
                        onPower = {
                            if (isRunning || !selectedGuid.isNullOrBlank()) {
                                onAction(MainAction.ToggleService)
                            } else scope.launch {
                                val empty = !isLoading && !subsLoading &&
                                    !mainViewModel.hasStoredServers(groups.map { it.id })
                                if (selectedTab == MainTab.Servers) {
                                    if (empty) adding = true
                                    else snackbarHostState.showSnackbar(selectHint)
                                }
                            }
                        },
                        adding = adding, setAdding = { adding = it },
                        onAddSubscription = onAddSubscription,
                        onAction = onAction,
                        selectedTab = selectedTab,
                        onTabSelected = { tab ->
                            when (tab) {
                                MainTab.Store -> {
                                    showSearch = false
                                    onAction(MainAction.Search(""))
                                    selectedTab = tab
                                }
                                MainTab.PerApp -> onNavigate(MainDestination.PerAppProxy)
                                MainTab.Servers -> selectedTab = tab
                                MainTab.Home -> {
                                    showSearch = false
                                    onAction(MainAction.Search(""))
                                    selectedTab = tab
                                }
                            }
                        }
                    )
                }
            },
            floatingActionButton = {},
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current

            val tabState = rememberSaveableStateHolder()
            val fade = remember(selectedTab) { Animatable(0.65f) }
            LaunchedEffect(fade) { fade.animateTo(1f, tween(180)) }
            androidx.compose.runtime.CompositionLocalProvider(LocalAddition provides addition) {
            tabState.SaveableStateProvider(selectedTab.name) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
                    if (selectedTab == MainTab.Home) {
                        ConnectionDashboard(mainViewModel, uiState, Modifier.padding(innerPadding),
                            subscriptions = subsList,
                            onToggle = {
                                if (uiState.findingServer) onAction(MainAction.CancelTesting)
                                else if (!uiState.isRunning && !uiState.connecting && mainViewModel.connectionMode.value == ConnectionMode.MANUAL && uiState.selectedGuid.isNullOrBlank()) {
                                    selectedTab = MainTab.Servers
                                } else onAction(MainAction.ToggleHomeService)
                            },
                            onServers = {
                                selectedTab = MainTab.Servers
                                if (!uiState.selectedGuid.isNullOrBlank()) onAction(MainAction.LocateSelectedServer)
                            })
                    } else if (selectedTab == MainTab.Store) {
                        StoreScreen(Modifier.padding(innerPadding),
                            onPurchase = { onNavigate(MainDestination.Store) })
                    } else if (!tabbed || groups.isEmpty()) {
                        MainHomeScreen(
                            requestCleanup = { id, invalid -> pendingCleanup = id to invalid },
                            clearManual = { confirmManual = true },
                            query = searchQuery,
                            viewModel = mainViewModel,
                            loadingServers = isLoading || subsLoading,
                            onPurchase = { selectedTab = MainTab.Store },
                            groups = groups,
                            selectedGuid = selectedGuid,
                            doubleColumn = doubleColumnDisplay,
                            locate = uiState.locateTarget,
                            subUrlFor = { groupId ->
                                subsList.firstOrNull { it.guid == groupId }?.subscription?.url
                            },
                            autoUpdateFor = { groupId ->
                                subsList.firstOrNull { it.guid == groupId }?.subscription?.autoUpdate == true
                            },
                            onToggleAutoUpdate = { subId, enabled ->
                                subscriptionsViewModel.setAutoUpdate(subId, enabled)
                            },
                            onEditSubscription = onEditSubscription,
                            onShareServer = { guid, profile -> shareTarget = Triple(guid, profile, false) },
                            onRemoveServer = removeServer,
                            onRemoveSubscription = { subId ->
                                subscriptionsViewModel.remove(subId) { onAction(MainAction.RefreshGroups) }
                            },
                            onUpdateSubscription = { subId -> subscriptionsViewModel.updateOne(subId) },
                            onAction = onAction,
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else if (groups.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (groups.size > 1) {
                                GroupTabBar(
                                    groups = groups,
                                    selectedTabIndex = pagerState.currentPage.coerceIn(0, groups.lastIndex),
                                    mainViewModel = mainViewModel,
                                    onTabClick = { targetIndex ->
                                        scope.launch {
                                            pagerState.navigateToPageOptimized(
                                                targetPage = targetIndex,
                                                animateAdjacentPage = true
                                            )
                                        }
                                    }
                                )
                            }

                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                userScrollEnabled = true,
                                beyondViewportPageCount = 1,
                                key = { page -> groups.getOrNull(page)?.id ?: "group-page-$page" }
                            ) { page ->
                                val group = groups.getOrNull(page) ?: return@HorizontalPager

                                GroupPagerPage(
                                    groupId = group.id,
                                    mainViewModel = mainViewModel,
                                    selectedGuid = selectedGuid,
                                    locateTarget = uiState.locateTarget,
                                    doubleColumnDisplay = doubleColumnDisplay,
                                    searchQuery = searchQuery,
                                    lazyListStates = lazyListStates,
                                    lazyGridStates = lazyGridStates,
                                    onSelectServer = { guid -> onAction(MainAction.SelectServer(guid)) },
                                    onEditServer = { guid, profile -> onAction(MainAction.EditServer(guid, profile)) },
                                    onShareServer = { guid, profile ->
                                        shareTarget = Triple(guid, profile, false)
                                    },
                                    onRemoveServer = removeServer,
                                    contentPadding = PaddingValues(
                                        start = 0.dp,
                                        top = 0.dp,
                                        end = 0.dp,
                                        bottom = 80.dp
                                    )
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

