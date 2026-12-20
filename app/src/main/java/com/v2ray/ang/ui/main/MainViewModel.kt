package com.v2ray.ang.ui.main

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.dto.TrafficTick
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.ui.base.BaseViewModel
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private fun applyTestDelayResults(
    servers: List<ServersCache>,
    updates: Map<String, Long>,
): List<ServersCache> = servers.map { server ->
    val delayMillis = updates[server.guid]
    if (delayMillis == null || delayMillis == server.testDelayMillis) {
        server
    } else {
        server.copy(testDelayMillis = delayMillis)
    }
}

private fun applyTestDelayResultsToRows(
    rows: List<ServerRowUiModel>,
    updates: Map<String, Long>,
): List<ServerRowUiModel> = rows.map { row ->
    val delayMillis = updates[row.guid]
    if (delayMillis == null || delayMillis == row.testDelayMillis) {
        row
    } else {
        row.copy(testDelayMillis = delayMillis)
    }
}

class MainViewModel(
    application: Application,
    private val dataSource: MainDataSource
) : BaseViewModel(application) {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    private val preloadDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    // ---------- UI state ----------
    private val _uiState = MutableStateFlow(
        MainUiState(
            selectedGroupId = dataSource.getSelectedSubscriptionId(),
            selectedGuid = dataSource.getSelectServer(),
            confirmRemove = dataSource.getConfirmRemove(),
            doubleColumnDisplay = dataSource.getDoubleColumnDisplay()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // ---------- Keyword filtering ----------
    private val keywordFilter: String get() = uiState.value.searchQuery
    private var filterJob: Job? = null

    // ---------- Groups & cache ----------
    private val cacheMutex = Mutex()
    private val groupDataCache = mutableMapOf<String, List<ServersCache>>()
    private val groupUiFlows = ConcurrentHashMap<String, MutableStateFlow<ServerGroupUiState>>()
    private val groupServerFlows = ConcurrentHashMap<String, StateFlow<List<ServersCache>>>()
    private val groupLoadMutexes = ConcurrentHashMap<String, Mutex>()
    private val serverOrderPersistenceJobs = mutableMapOf<String, Job>()

    private var setupGroupJob: Job? = null
    private var preloadJob: Job? = null
    private var selectedGroupLoadJob: Job? = null
    private var reloadJob: Job? = null
    private var testResultFlushJob: Job? = null
    private val pendingTestResults = linkedMapOf<String, Long>()

    private val testRequests = MainTestRequests()
    private var bulkTestJob: Job? = null
    private var shareQrJob: Job? = null

    private val initialPageReady = CompletableDeferred<Unit>()

    // ---------- Service events ----------
    init {
        collectServiceEvents()
        setupGroupTab()
    }

    private fun collectServiceEvents() {
        viewModelScope.launch {
            dataSource.mainServiceEvent.collect { event ->
                handleServiceEvent(event)
            }
        }
    }

    private fun handleServiceEvent(event: MainServiceEvent) {
        when (event) {
            MainServiceEvent.SubscriptionsChanged -> {
                _uiState.update { it.copy(subscriptionRevision = it.subscriptionRevision + 1) }
                setupGroupTab(forceRefresh = true)
            }
            MainServiceEvent.StateRunning -> updateRunningState(true, clearTestingText = false)
            MainServiceEvent.StateNotRunning -> updateRunningState(false, clearTestingText = false)
            MainServiceEvent.StateStartSuccess -> {
                toastSuccess(R.string.toast_services_success)
                updateRunningState(true)
            }

            is MainServiceEvent.StateStartFailure -> {
                val reason = startErrorResource(event.detail)
                updateRunningState(false, error = reason)
                toastError(reason)
            }

            MainServiceEvent.StateStopSuccess -> updateRunningState(false)
            is MainServiceEvent.Traffic -> applyTrafficTick(event.tick)
            is MainServiceEvent.MeasureDelayResult -> {
                if (!uiState.value.isRunning || !testRequests.completeCurrent(event.requestId)) return
                _uiState.update { it.copy(isTesting = testRequests.isTesting, status = MainStatus.ConnectionTest(event.result)) }
            }

            is MainServiceEvent.MeasureConfigSuccess -> {
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                request.record(event.result)
                queueTestResult(event.result, request)
            }

            is MainServiceEvent.MeasureConfigNotify -> {
                if (event.requestId == testRequests.bulk?.id) {
                    _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress)) }
                }
            }

            is MainServiceEvent.MeasureConfigFinish -> {
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                val scheduledFlush = testResultFlushJob
                testResultFlushJob = viewModelScope.launch {
                    scheduledFlush?.cancelAndJoin()
                    if (testRequests.bulk?.id != request.id) return@launch
                    flushPendingTestResults(request)
                    onTestsFinished(request.id)
                }
            }

            is MainServiceEvent.MeasureDelayCancelled -> {
                if (testRequests.completeCurrent(event.requestId)) resetTestStatus()
            }

            is MainServiceEvent.MeasureConfigCancelled -> {
                if (testRequests.completeBulk(event.requestId) != null) {
                    cancelPendingTestResults()
                    resetTestStatus()
                }
            }
        }
    }

    private fun queueTestResult(result: RealPingResult, request: MainTestRequests.Bulk) {
        pendingTestResults[result.guid] = result.delayMillis
        if (testResultFlushJob?.isActive == true) return

        testResultFlushJob = viewModelScope.launch {
            while (pendingTestResults.isNotEmpty()) {
                delay(TEST_RESULT_FLUSH_INTERVAL_MS)
                flushPendingTestResults(request)
            }
        }
    }

    private suspend fun flushPendingTestResults(request: MainTestRequests.Bulk) {
        if (pendingTestResults.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return

        val updates = cacheMutex.withLock {
            val drained = pendingTestResults.toMap()
            pendingTestResults.clear()
            groupDataCache[request.groupId]?.let { cached ->
                groupDataCache[request.groupId] = applyTestDelayResults(cached, drained)
            }
            drained
        }
        if (updates.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return
        mutableServerGroupState(request.groupId).update { current ->
            current.copy(
                servers = applyTestDelayResults(current.servers, updates),
                rows = applyTestDelayResultsToRows(current.rows, updates),
            )
        }
    }

    internal fun formatStatus(status: MainStatus): String = when (status) {
        MainStatus.Disconnected -> dataSource.getString(R.string.connection_not_connected)
        MainStatus.Connected -> dataSource.getString(R.string.connection_connected)
        MainStatus.Testing -> dataSource.getString(R.string.connection_test_testing)
        is MainStatus.TestProgress -> dataSource.getString(
            R.string.connection_running_task_left,
            status.progress
        )

        is MainStatus.ConnectionTest -> formatConnectionTestResult(status.result)
    }

    private fun formatConnectionTestResult(result: ConnectionTestResult): String {
        val status = if (result.delayMillis >= 0) {
            val delay = dataSource.getString(R.string.server_test_delay_value, result.delayMillis)
            dataSource.getString(R.string.connection_test_available, delay)
        } else {
            val detail = result.errorMessage.ifBlank {
                dataSource.getString(R.string.connection_test_empty_message)
            }
            dataSource.getString(R.string.connection_test_error, detail)
        }

        if (result.delayMillis < 0 || (result.country == null && result.ipAddress == null)) {
            return status
        }

        val unknown = dataSource.getString(R.string.value_unknown)
        return "$status\n(${result.country ?: unknown}) ${result.ipAddress ?: unknown}"
    }

    // ---------- Public state accessors ----------
    internal suspend fun hasStoredServers(groupIds: List<String>): Boolean =
        withContext(ioDispatcher) { groupIds.any { dataSource.getServerGuidList(it).isNotEmpty() } }

    fun serversForGroup(groupId: String): StateFlow<List<ServersCache>> =
        groupServerFlows.computeIfAbsent(groupId) {
            val groupState = mutableServerGroupState(groupId)
            groupState
                .map { it.servers }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
                    initialValue = groupState.value.servers,
                )
        }

    internal fun serverGroupState(groupId: String): StateFlow<ServerGroupUiState> =
        mutableServerGroupState(groupId).asStateFlow()

    private fun mutableServerGroupState(groupId: String): MutableStateFlow<ServerGroupUiState> =
        groupUiFlows.computeIfAbsent(groupId) { MutableStateFlow(ServerGroupUiState()) }


    // ---------- Action handler ----------
    fun onAction(action: MainAction) {
        when (action) {
            MainAction.Initialize -> initialize()
            MainAction.RefreshGroups -> setupGroupTab(forceRefresh = true)
            MainAction.TestAllServers -> testAllRealPing(true)
            MainAction.TestRealAllServers -> testAllRealPing()
            MainAction.CancelTesting -> cancelAllPing()
            MainAction.RemoveDuplicateServers -> removeDuplicateServerAsync()
            MainAction.RemoveInvalidServers -> removeInvalidServerAsync()
            MainAction.SortByTestResults -> sortByTestResultsAsync()
            MainAction.UpdateSubscriptions -> importConfigViaSub()
            MainAction.ExportAll -> exportAllAsync()
            is MainAction.SelectGroup -> subscriptionIdChanged(action.groupId)
            is MainAction.SelectServer -> updateSelectedGuid(action.guid)
            is MainAction.RemoveServer -> removeServerAndRefresh(action.guid)
            is MainAction.Search -> filterConfig(action.query)
            is MainAction.ImportBatchConfig -> importBatchConfig(action.configText)
            MainAction.LocateHandled -> consumeLocateTarget()
            is MainAction.ShareQRCode -> {
                shareQrJob?.cancel()
                shareQrJob = viewModelScope.launch {
                    val bitmap = withContext(defaultDispatcher) { dataSource.share2QRCode(action.guid) }
                    if (bitmap == null) toastError(R.string.toast_failure)
                    else _uiState.update { it.copy(shareQRCodeBitmap = bitmap) }
                }
            }

            MainAction.DismissQRCodeDialog -> {
                shareQrJob?.cancel()
                _uiState.update { it.copy(shareQRCodeBitmap = null) }
            }

            MainAction.ToggleHomeService,
            MainAction.ToggleService,
            MainAction.TestCurrentServer,
            MainAction.ImportQRcode,
            MainAction.ImportClipboard,
            MainAction.ImportConfigLocal,
            is MainAction.ImportManually,
            MainAction.RestartService,
            MainAction.LocateSelectedServer,
            is MainAction.EditServer,
            is MainAction.ShareClipboard,
            is MainAction.ShareSubUrl,
            is MainAction.ShareFullContent -> {
                // Handled by Activity via its onAction lambda
            }
        }
    }

    // ---------- Initialization ----------
    // Never hand the core a partially copied GeoIP/GeoSite database on first launch.
    private val assetInit by lazy {
        viewModelScope.launch(ioDispatcher) { dataSource.initAssets() }
    }

    fun initialize() {
        viewModelScope.launch(preloadDispatcher) {
            try {
                initialPageReady.await()
                delay(32)
                assetInit.join()
                dataSource.syncSubscriptions()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Main background initialization failed", error)
            }
        }
    }

    fun refreshUiSettings() {
        _uiState.update {
            it.copy(
                confirmRemove = dataSource.getConfirmRemove(),
                doubleColumnDisplay = dataSource.getDoubleColumnDisplay()
            )
        }
    }

    // ---------- Group & server loading ----------
    private suspend fun buildServersCache(guids: List<String>): List<ServersCache> =
        guids.mapNotNull { guid ->
            currentCoroutineContext().ensureActive()
            val profile = dataSource.decodeServerConfig(guid) ?: return@mapNotNull null
            val affiliation = dataSource.decodeAffiliationInfo(guid)
            ServersCache(
                guid = guid,
                profile = profile.copy(),
                testDelayMillis = affiliation?.testDelayMillis ?: 0L
            )
        }

    private suspend fun loadGroup(
        groupId: String,
        forceRefresh: Boolean = false
    ): List<ServersCache> {
        val loadMutex = groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }
        return loadMutex.withLock {
            cachedGroup(forceRefresh, { cacheMutex.withLock { groupDataCache[groupId] } }) {
                val servers = buildServersCache(dataSource.getServerGuidList(groupId))
                currentCoroutineContext().ensureActive()
                cacheMutex.withLock { groupDataCache[groupId] = servers }
                servers
            }
        }
    }

    private suspend fun updateGroupUi(groupId: String, servers: List<ServersCache>) {
        val query = keywordFilter
        val filtered = withContext(defaultDispatcher) { filterProfiles(servers, query) }
        val rows = withContext(ioDispatcher) { buildServerRows(groupId, filtered) }
        cacheMutex.withLock {
            currentCoroutineContext().ensureActive()
            // A refresh or a newer search may have finished while these rows were built.
            if (groupDataCache[groupId] === servers && keywordFilter == query) {
                mutableServerGroupState(groupId).value = ServerGroupUiState(filtered, rows)
            }
        }
    }

    private fun buildServerRows(groupId: String, servers: List<ServersCache>): List<ServerRowUiModel> {
        val subscriptionRemarks = if (groupId == ALL_GROUP) {
            servers.asSequence()
                .map { it.profile.subscriptionId }
                .filter { it.isNotEmpty() }
                .distinct()
                .associateWith { subscriptionId ->
                    dataSource.getSubscriptionItem(subscriptionId)?.remarks.orEmpty()
                }
        } else {
            emptyMap()
        }
        return servers.map { server ->
            buildServerRowUiModel(
                server = server,
                subscriptionRemarks = subscriptionRemarks[server.profile.subscriptionId].orEmpty()
            )
        }
    }

    fun getSubscriptions(): List<SubscriptionCache> = dataSource.getSubscriptions()

    private fun resolveSelectedGroup(groups: List<GroupMapItem>): String {
        val current = uiState.value.selectedGroupId
        val resolved = when {
            groups.isEmpty() -> ""
            groups.any { it.id == current } -> current
            else -> groups.first().id
        }
        if (resolved != current) {
            dataSource.setSelectedSubscriptionId(resolved)
        }
        return resolved
    }

    private fun radialPreloadOrder(groups: List<GroupMapItem>, selectedIndex: Int): List<String> {
        if (groups.isEmpty()) return emptyList()
        val result = ArrayList<String>((groups.size - 1).coerceAtLeast(0))
        for (distance in 1 until groups.size) {
            val right = selectedIndex + distance
            val left = selectedIndex - distance
            if (right in groups.indices) result += groups[right].id
            if (left in groups.indices) result += groups[left].id
        }
        return result
    }

    fun setupGroupTab(forceRefresh: Boolean = false): Job {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        if (forceRefresh) {
            reloadJob?.cancel()
            filterJob?.cancel()
        }

        return viewModelScope.launch(ioDispatcher) {
            try {
                if (forceRefresh) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                // The empty id is the bucket for configs added by hand; it always exists
                // so manual imports never get mixed into a subscription.
                val groups = buildList {
                    add(GroupMapItem(id = "", remarks = ""))
                    dataSource.getSubscriptions().forEach {
                        add(GroupMapItem(id = it.guid, remarks = it.subscription.remarks))
                    }
                }
                val selectedGroup = resolveSelectedGroup(groups)
                val validIds = groups.mapTo(HashSet()) { it.id }
                groupUiFlows.keys.removeAll { it !in validIds }
                groupServerFlows.keys.removeAll { it !in validIds }
                groupLoadMutexes.keys.removeAll { it !in validIds }

                _uiState.update {
                    it.copy(
                        groups = groups,
                        selectedGroupId = selectedGroup,
                        selectedGuid = dataSource.getSelectServer(),
                    )
                }
                groups.forEach { mutableServerGroupState(it.id) }

                if (groups.isEmpty()) {
                    cacheMutex.withLock { groupDataCache.clear() }
                    return@launch
                }

                val selectedServers = loadGroup(selectedGroup, forceRefresh)
                updateGroupUi(selectedGroup, selectedServers)

                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }

                val selectedIndex =
                    groups.indexOfFirst { it.id == selectedGroup }.coerceAtLeast(0)
                val preloadOrder = radialPreloadOrder(groups, selectedIndex)
                preloadJob = viewModelScope.launch(preloadDispatcher) {
                    preloadOrder.forEach { groupId ->
                        ensureActive()
                        delay(32)
                        val servers = loadGroup(groupId, forceRefresh)
                        updateGroupUi(groupId, servers)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to set up group tabs", error)
            } finally {
                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }
            }
        }.also { setupGroupJob = it }
    }

    // ---------- Business actions (coroutine-based) ----------
    fun importLocal(uri: android.net.Uri) {
        launchLoading {
            try {
                val text = withContext(ioDispatcher) {
                    checkNotNull(app.contentResolver.openInputStream(uri)).use {
                        com.v2ray.ang.handler.readConfigText(it)
                    }
                }
                onAction(MainAction.ImportBatchConfig(text))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Unable to import local configuration", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun clearManualServers() {
        viewModelScope.launch(ioDispatcher) {
            val state = uiState.value
            val cleared = try {
                com.v2ray.ang.handler.MmkvManager.clearManualProfiles(state.isRunning || state.connecting)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toastError(R.string.toast_failure)
                return@launch
            }
            if (!cleared) {
                toastError(R.string.net_disconnect_manual)
                return@launch
            }
            _uiState.update { it.copy(addedTarget = null, locateTarget = null) }
            setupGroupTab(true)
        }
    }

    fun subscriptionAdded(id: String) {
        launchLoading {
            withContext(ioDispatcher) {
                val sub = dataSource.getSubscriptionItem(id) ?: return@withContext
                showAddition(id, "")
                if (sub.enabled && sub.url.isNotBlank()) {
                    try {
                        val result = dataSource.updateConfigViaSub(SubscriptionCache(id, sub))
                        if (result.failureCount > 0) toastError(R.string.toast_failure)
                        _uiState.update { it.copy(subscriptionRevision = it.subscriptionRevision + 1) }
                        setupGroupTab(true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        toastError(R.string.toast_failure)
                    }
                }
            }
        }
    }

    fun showExistingSubscription(id: String) {
        viewModelScope.launch(ioDispatcher) {
            val item = dataSource.getSubscriptionItem(id) ?: return@launch
            if (!id.isSubscriptionGroup()) return@launch
            toast(dataSource.getString(R.string.net_existing_sub, item.remarks.ifBlank { dataSource.getString(R.string.title_sub_setting) }))
            showAddition(id, "")
        }
    }

    fun showAddition(group: String, guid: String) {
        val target = LocateTarget(group, guid, System.nanoTime())
        dataSource.setSelectedSubscriptionId(group)
        _uiState.update { it.copy(searchQuery = "", selectedGroupId = group,
            locateTarget = target, addedTarget = target, subscriptionRevision = it.subscriptionRevision + 1) }
        setupGroupTab(true)
    }

    fun finishAddition(target: LocateTarget) {
        _uiState.update { if (it.addedTarget == target) it.copy(addedTarget = null,
            locateTarget = it.locateTarget?.takeUnless { pending -> pending == target }) else it }
    }

    private fun importBatchConfig(configText: String) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    // Always the manual bucket: a config typed or pasted by the user is
                    // not part of any subscription.
                    val oldManual = dataSource.getServerGuidList("").toHashSet()
                    val oldGroups = dataSource.getSubscriptions().mapTo(hashSetOf()) { it.guid }
                    var existing: String? = null
                    val (count, countSub) = dataSource.importBatchConfig(configText, "", true) { existing = it }
                    val newGroup = dataSource.getSubscriptions().firstOrNull { it.guid !in oldGroups }
                    val newServer = dataSource.getServerGuidList("").firstOrNull { it !in oldManual }
                    val duplicateId = existing
                    when {
                        duplicateId != null && newGroup == null && newServer == null -> showExistingSubscription(duplicateId)
                        newGroup != null -> {
                            showAddition(newGroup.guid, "")
                            if (countSub == 0) toastError(R.string.toast_failure)
                        }
                        count > 0 && newServer != null -> {
                            toast(dataSource.getString(R.string.title_import_config_count, count))
                            showAddition("", newServer)
                        }
                        count > 0 -> {
                            toast(dataSource.getString(R.string.title_import_config_count, count))
                            setupGroupTab(forceRefresh = true)
                        }

                        countSub > 0 -> {
                            _uiState.update { it.copy(subscriptionRevision = it.subscriptionRevision + 1) }
                            setupGroupTab(forceRefresh = true)
                        }
                        else -> toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to import batch config", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun importConfigViaSub() {
        val subId = uiState.value.selectedGroupId
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val result = if (!subId.isSubscriptionGroup()) {
                        dataSource.updateConfigViaSubAll()
                    } else {
                        val item = dataSource.getSubscriptionItem(subId) ?: return@withContext
                        dataSource.updateConfigViaSub(SubscriptionCache(subId, item))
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
                            toast(dataSource.getString(R.string.title_update_subscription_result, result.configCount, result.successCount, result.failureCount, result.skipCount))
                    }
                    if (result.configCount > 0) {
                        _uiState.update { it.copy(subscriptionRevision = it.subscriptionRevision + 1) }
                        setupGroupTab(forceRefresh = true)
                        refreshSelectedGuid()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Subscription update failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun exportAllAsync() {
        val query = keywordFilter
        val group = uiState.value.selectedGroupId
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val candidates = buildServersCache(dataSource.getServerGuidList(group))
                    val list = withContext(defaultDispatcher) {
                        filterProfiles(candidates, query).map { it.guid }
                    }
                    val ret = dataSource.shareNonCustomConfigsToClipboard(list)
                    if (ret > 0) {
                        toast(dataSource.getString(R.string.title_export_config_count, ret))
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Export failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    internal fun cleanGroup(id: String, invalidOnly: Boolean) {
        if (uiState.value.groups.none { it.id == id }) return
        if (invalidOnly) removeInvalidServerAsync(id) else removeDuplicateServerAsync(id)
    }

    private fun removeDuplicateServerAsync(id: String = uiState.value.selectedGroupId) {
        val visible = serverGroupState(id).value.servers
        val query = keywordFilter
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val selected = dataSource.getSelectServer()
                    val duplicates = withContext(defaultDispatcher) {
                        duplicateGuids(filterProfiles(visible, query), selected)
                    }
                    val removed = dataSource.removeCandidates(duplicates, invalidOnly = false)
                    setupGroupTab(forceRefresh = true)
                    toast(dataSource.getString(R.string.title_del_duplicate_config_count, removed))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete duplicate failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerAsync(id: String = uiState.value.selectedGroupId) {
        val visible = serverGroupState(id).value.servers
        val query = keywordFilter
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val servers = withContext(defaultDispatcher) { filterProfiles(visible, query) }
                    val count = dataSource.removeCandidates(servers.map { it.guid }, invalidOnly = true)
                    setupGroupTab(forceRefresh = true)
                    toast(dataSource.getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete invalid failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun sortByTestResultsAsync() {
        val group = uiState.value.selectedGroupId
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    sortTargets(group, dataSource.getSubsList()).forEach(dataSource::sortByTestResultsForSub)
                    cacheMutex.withLock { groupDataCache.clear() }
                    setupGroupTab(forceRefresh = true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Sort by test results failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun subscriptionIdChanged(id: String) {
        if (_uiState.value.groups.none { it.id == id }) return
        mutableServerGroupState(id)
        if (uiState.value.selectedGroupId != id) {
            dataSource.setSelectedSubscriptionId(id)
            _uiState.update { it.copy(selectedGroupId = id) }
        }
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                updateGroupUi(id, loadGroup(id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load selected group: $id", error)
            }
        }
    }

    fun reloadServerList() {
        val groupId = uiState.value.selectedGroupId
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
        }
    }

    fun reloadAllGroups(groupIds: List<String>) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(preloadDispatcher) {
            val selected = uiState.value.selectedGroupId
            val order = buildList {
                if (selected in groupIds) add(selected)
                addAll(groupIds.filter { it != selected })
            }
            order.forEachIndexed { index, groupId ->
                ensureActive()
                if (index > 0) delay(32)
                updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            }
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == keywordFilter) return
        _uiState.update { it.copy(searchQuery = keyword) }
        filterJob?.cancel()
        filterJob = viewModelScope.launch(defaultDispatcher) {
            val snapshot = cacheMutex.withLock { groupDataCache.toMap() }
            ensureActive()
            snapshot.forEach { (groupId, servers) ->
                ensureActive()
                updateGroupUi(groupId, servers)
            }
        }
    }

    fun updateSelectedGuid(guid: String): Boolean {
        if (!dataSource.setSelectServer(guid)) {
            toastError(R.string.net_selection_changed)
            setupGroupTab(forceRefresh = true)
            return false
        }
        testRequests.invalidateCurrent()
        _uiState.update { it.copy(selectedGuid = guid, startError = null, isTesting = testRequests.isTesting,
            status = when {
                testRequests.isTesting -> it.status
                it.isRunning -> MainStatus.Connected
                else -> MainStatus.Disconnected
            }) }
        return true
    }

    fun refreshSelectedGuid() {
        _uiState.update { it.copy(selectedGuid = dataSource.getSelectServer()) }
    }

    fun removeServerAndRefresh(guid: String) {
        if (guid == uiState.value.selectedGuid) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                if (dataSource.removeCandidates(listOf(guid), invalidOnly = false) == 0)
                    toastError(R.string.toast_action_not_allowed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toastError(R.string.toast_failure)
            }
            setupGroupTab(forceRefresh = true).join()
        }
    }

    fun moveServer(groupId: String, fromPosition: Int, toPosition: Int) {
        if (groupId == ALL_GROUP || keywordFilter.isNotBlank()) return
        val groupState = mutableServerGroupState(groupId).value
        val servers = groupState.servers.toMutableList()
        if (!servers.moveItem(fromPosition, toPosition)) return
        val rows = groupState.rows.toMutableList()
        rows.moveItem(fromPosition, toPosition)
        val guids = servers.map { it.guid }
        mutableServerGroupState(groupId).value = ServerGroupUiState(servers, rows)
        // A drag emits several moves; serialize writes so an older order cannot overwrite a newer one.
        val previousPersistenceJob = serverOrderPersistenceJobs[groupId]
        serverOrderPersistenceJobs[groupId] = viewModelScope.launch(ioDispatcher) {
            previousPersistenceJob?.join()
            try {
                dataSource.encodeServerList(guids, groupId)
                cacheMutex.withLock {
                    val live = groupDataCache[groupId] ?: return@withLock
                    val indexed = live.associateBy { it.guid }
                    val order = com.v2ray.ang.handler.mergeOrder(live.map { it.guid }, guids)
                    groupDataCache[groupId] = order.mapNotNull { indexed[it] }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toastError(R.string.toast_failure)
                setupGroupTab(forceRefresh = true)
            }
        }
    }

    // ---------- Testing ----------
    fun cancelAllPing() {
        val hadBulkTest = testRequests.bulk != null
        bulkTestJob?.cancel()
        bulkTestJob = null
        testRequests.cancelBulk()
        testRequests.invalidateCurrent()
        cancelPendingTestResults()
        resetTestStatus()
        if (hadBulkTest) dataSource.cancelAllPing()
    }

    private fun resetTestStatus() {
        _uiState.update {
            it.copy(
                isTesting = testRequests.isTesting,
                findingServer = testRequests.bulk?.autoConnect == true,
                status = if (testRequests.isTesting) MainStatus.Testing
                else if (it.isRunning) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    fun testAllRealPing(onlyTcp: Boolean = false) {
        runProfileTest(uiState.value.selectedGroupId, null, onlyTcp)
    }

    internal fun testProfile(groupId: String, guid: String) {
        if (guid.isNotBlank()) runProfileTest(groupId, guid, false)
    }

    internal fun testWholeGroup(groupId: String) {
        if (testRequests.isTesting) return
        runProfileTest(groupId, null, onlyTcp = false, wholeGroup = true)
    }

    private fun runProfileTest(groupId: String, target: String?, onlyTcp: Boolean, wholeGroup: Boolean = false) {
        val servers = if (target == null) filterProfiles(serverGroupState(groupId).value.servers, keywordFilter)
            else serverGroupState(groupId).value.servers.filter { it.guid == target }
        if (servers.isEmpty()) {
            toast(R.string.net_no_results)
            return
        }
        cancelAllPing()
        val serverGuids = servers.map { it.guid }
        val resetGuids = serverGuids.toHashSet()
        mutableServerGroupState(groupId).update { current ->
            current.copy(
                servers = current.servers.map { server ->
                    if (server.guid !in resetGuids || server.testDelayMillis == 0L) server
                    else server.copy(testDelayMillis = 0L)
                },
                rows = current.rows.map { row ->
                    if (row.guid !in resetGuids || row.testDelayMillis == 0L) row
                    else row.copy(testDelayMillis = 0L)
                }
            )
        }
        val request = testRequests.beginBulk(groupId)
        val message = TestServiceMessage(
            key = AppConfig.MSG_MEASURE_CONFIG_START,
            subscriptionId = testIndex(groupId),
            serverGuids = if (wholeGroup || (target == null && keywordFilter.isBlank())) emptyList() else serverGuids,
            onlyTcp = onlyTcp
        )
        _uiState.update {
            it.copy(
                isTesting = true,
                status = MainStatus.Testing
            )
        }
        bulkTestJob = viewModelScope.launch {
            withContext(ioDispatcher) {
                dataSource.clearAllTestDelayResults(if (wholeGroup) dataSource.getServerGuidList(groupId) else serverGuids)
                cacheMutex.withLock {
                    groupDataCache[groupId]?.let { cached ->
                        groupDataCache[groupId] = cached.map { server ->
                            if (server.guid !in resetGuids || server.testDelayMillis == 0L) server
                            else server.copy(testDelayMillis = 0L)
                        }
                    }
                }
            }
            dataSource.sendMsg2TestService(message, request.id)
        }
    }

    private fun cancelPendingTestResults() {
        testResultFlushJob?.cancel()
        testResultFlushJob = null
        pendingTestResults.clear()
    }

    fun testCurrentServerRealPing() {
        if (!uiState.value.isRunning || testRequests.isTesting) return
        val requestId = testRequests.beginCurrent()
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        dataSource.testCurrentServerRealPing(requestId)
        // A killed daemon cannot send a completion or cancellation broadcast.
        viewModelScope.launch {
            delay(30_000L)
            if (!testRequests.completeCurrent(requestId)) return@launch
            val timeout = ConnectionTestResult(-1L, dataSource.getString(R.string.net_ping_timeout))
            _uiState.update { it.copy(isTesting = testRequests.isTesting, status = MainStatus.ConnectionTest(timeout)) }
            dataSource.sendMsg2Service(AppConfig.MSG_REGISTER_CLIENT, "")
        }
    }

    private fun onTestsFinished(requestId: String) {
        val request = testRequests.completeBulk(requestId) ?: return
        if (request.autoConnect && !uiState.value.isRunning && !uiState.value.connecting) {
            if (request.needsRefresh) {
                startAutoPing(request)
                return
            }
            val best = request.fastest
            if (best == null) toastError(R.string.net_no_responsive_server)
            else if (updateSelectedGuid(best.guid)) connectSelected()
        }
        resetTestStatus()
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.clear() }
            reloadAllGroups(_uiState.value.groups.map { it.id })
        }
    }

    fun triggerLocateSelectedServer() {
        viewModelScope.launch(ioDispatcher) {
            val selected = dataSource.getSelectServer()
            if (selected.isNullOrBlank()) {
                toast(R.string.home_pick_config_hint)
                return@launch
            }
            val profile = dataSource.decodeServerConfig(selected)
            if (profile == null) {
                toastError(R.string.net_selection_changed)
                setupGroupTab(true)
                return@launch
            }
            val groupId = profile.subscriptionId.takeIf { it.isSubscriptionGroup() }.orEmpty()
            if (_uiState.value.groups.none { it.id == groupId }) return@launch
            updateGroupUi(groupId, loadGroup(groupId))
            if (selected != dataSource.getSelectServer() || keywordFilter.isNotBlank()) return@launch
            if (_uiState.value.selectedGroupId != groupId) {
                dataSource.setSelectedSubscriptionId(groupId)
            }
            val target = LocateTarget(groupId, selected)
            _uiState.update {
                it.copy(selectedGroupId = groupId, locateTarget = target)
            }
        }
    }

    private fun consumeLocateTarget() {
        _uiState.update { it.copy(locateTarget = null) }
    }

    // ---------- Running state ----------
    private var connectionTimeout: Job? = null

    private val modeKey = "netifay_auto_connect_fastest"
    private val autoMode by lazy { MutableStateFlow(MmkvManager.decodeSettingsBool(modeKey, false)) }
    val automatic: StateFlow<Boolean> get() = autoMode

    fun setAutomatic(enabled: Boolean) {
        if (!enabled && testRequests.bulk?.autoConnect == true) cancelAllPing()
        MmkvManager.encodeSettings(modeKey, enabled)
        autoMode.value = enabled
    }

    fun startSelectedService(fromHome: Boolean) {
        if (!fromHome || !automatic.value) {
            if (testRequests.bulk?.autoConnect == true) cancelAllPing()
            return connectSelected()
        }
        if (uiState.value.connecting || uiState.value.isRunning || testRequests.isTesting) return
        startAutoPing()
    }

    private fun startAutoPing(previous: MainTestRequests.Bulk? = null) {
        bulkTestJob?.cancel()
        val request = testRequests.beginBulk(ALL_GROUP, autoConnect = true)
        _uiState.update { it.copy(isTesting = true, findingServer = true, status = MainStatus.Testing, startError = null) }
        bulkTestJob = viewModelScope.launch {
            val targets = try {
                withContext(ioDispatcher) {
                    autoPingTargets(
                        subscriptions = dataSource.getSubscriptions(),
                        refresh = {
                            try {
                                dataSource.updateConfigViaSub(it).successCount > 0
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                LogUtil.e(AppConfig.TAG, "Automatic subscription refresh failed", error)
                                false
                            }
                        },
                        servers = dataSource::getServerGuidList,
                        retry = previous != null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Unable to prepare automatic connection", error)
                if (testRequests.completeBulk(request.id) != null) {
                    resetTestStatus()
                    toastError(R.string.toast_failure)
                }
                return@launch
            }
            if (testRequests.bulk?.id != request.id) return@launch
            request.canRefresh = targets.canRefresh
            if (targets.refreshed == false) {
                previous?.fastest?.takeIf { it.guid in targets.guids }?.let {
                    request.record(it)
                    toast(R.string.net_auto_cached_sub)
                }
                onTestsFinished(request.id)
                return@launch
            }
            if (targets.refreshed == true) {
                _uiState.update { it.copy(subscriptionRevision = it.subscriptionRevision + 1) }
                refreshSelectedGuid()
                reloadAllGroups(uiState.value.groups.map { it.id })
            }
            // Empty subscriptions get one chance to populate the global index.
            if (targets.guids.isEmpty() && request.needsRefresh) {
                onTestsFinished(request.id)
                return@launch
            }
            if (targets.guids.isEmpty()) {
                testRequests.completeBulk(request.id)
                resetTestStatus()
                toast(R.string.home_pick_config_hint)
                return@launch
            }
            dataSource.sendMsg2TestService(
                TestServiceMessage(key = AppConfig.MSG_MEASURE_CONFIG_START),
                request.id
            )
            delay(120_000L)
            if (testRequests.bulk?.id == request.id) {
                dataSource.cancelAllPing()
                cancelPendingTestResults()
                onTestsFinished(request.id)
            }
        }
    }

    private fun connectSelected() {
        if (uiState.value.connecting || uiState.value.isRunning) return
        val requested = uiState.value.selectedGuid
        beginConnection()
        viewModelScope.launch {
            assetInit.join()
            if (!uiState.value.connecting || uiState.value.isRunning) return@launch
            if (requested.isNullOrBlank() || requested != dataSource.getSelectServer() ||
                requested != uiState.value.selectedGuid) {
                endConnectionAttempt()
                toastError(R.string.net_selection_changed)
                setupGroupTab(forceRefresh = true)
                return@launch
            }
            if (!com.v2ray.ang.core.LauncherManager.startServiceFromToggle(app)) endConnectionAttempt()
        }
    }

    fun beginConnection() {
        connectionTimeout?.cancel()
        _uiState.update { it.copy(connecting = true, startError = null) }
        connectionTimeout = viewModelScope.launch {
            kotlinx.coroutines.delay(30_000L)
            _uiState.update { if (it.connecting) it.copy(connecting = false, startError = R.string.net_start_timeout) else it }
            dataSource.sendMsg2Service(AppConfig.MSG_REGISTER_CLIENT, "")
        }
    }

    fun endConnectionAttempt() {
        connectionTimeout?.cancel()
        _uiState.update { it.copy(connecting = false) }
    }

    private fun updateRunningState(running: Boolean, clearTestingText: Boolean = true, error: Int? = null) {
        if (!running && !clearTestingText && uiState.value.connecting) return
        connectionTimeout?.cancel()
        if (!running || clearTestingText) testRequests.invalidateCurrent()
        _uiState.update { state ->
            state.copy(
                isRunning = running,
                connecting = false,
                startError = if (running) null else error ?: state.startError,
                isTesting = testRequests.isTesting,
                status = if (!clearTestingText && state.isRunning == running) state.status
                else if (running) MainStatus.Connected else MainStatus.Disconnected,
                // Stale numbers on a dead tunnel are worse than none.
                traffic = if (running) state.traffic else TrafficUiState()
            )
        }
    }

    /**
     * Tells the daemon whether anyone is looking at the traffic numbers.
     *
     * Re-sent whenever the tunnel comes up, because the daemon only registers its receiver
     * while the core runs: a subscription sent while disconnected reaches nobody.
     */
    fun setTrafficSubscribed(subscribed: Boolean) {
        dataSource.sendMsg2Service(
            if (subscribed) AppConfig.MSG_TRAFFIC_SUBSCRIBE else AppConfig.MSG_TRAFFIC_UNSUBSCRIBE,
            ""
        )
    }

    /** Folds one daemon tick into the sparkline history. */
    private fun applyTrafficTick(tick: TrafficTick) {
        _uiState.update { state ->
            if (!state.isRunning) return@update state
            val up = (state.traffic.upSamples + tick.upSpeed.toFloat())
                .takeLast(TrafficUiState.HISTORY)
            val down = (state.traffic.downSamples + tick.downSpeed.toFloat())
                .takeLast(TrafficUiState.HISTORY)
            state.copy(
                traffic = TrafficUiState(
                    upSpeed = tick.upSpeed,
                    downSpeed = tick.downSpeed,
                    connectedSince = tick.connectedSince,
                    upSamples = up,
                    downSamples = down,
                )
            )
        }
    }

    override fun onCleared() {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        reloadJob?.cancel()
        filterJob?.cancel()
        cancelAllPing()
        dataSource.close()
        super.onCleared()
    }

    // ---------- Factory ----------
    class Factory(private val application: Application, private val dataSource: MainDataSource) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(application, dataSource) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    private companion object {
        const val TEST_RESULT_FLUSH_INTERVAL_MS = 500L
    }
}
