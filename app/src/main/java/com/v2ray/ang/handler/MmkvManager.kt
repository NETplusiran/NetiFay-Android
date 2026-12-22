package com.v2ray.ang.handler

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.tencent.mmkv.MMKV
import com.tencent.mmkv.MMKVHandler
import com.tencent.mmkv.MMKVLogLevel
import com.tencent.mmkv.MMKVRecoverStrategic
import com.v2ray.ang.AppConfig.DEFAULT_SUBSCRIPTION_ID
import com.v2ray.ang.AppConfig.PREF_IS_BOOTED
import com.v2ray.ang.AppConfig.PREF_ROUTING_RULESET
import com.v2ray.ang.AppConfig.TAG
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

internal class ProfileStorageException(message: String) : IllegalStateException(message)

object MmkvManager {

    //region private

    private const val ID_MAIN = "MAIN"
    private const val ID_PROFILE_FULL_CONFIG = "PROFILE_FULL_CONFIG"
    private const val ID_SERVER_RAW = "SERVER_RAW"
    private const val ID_SERVER_AFF = "SERVER_AFF"
    private const val ID_SUB = "SUB"
    private const val ID_ASSET = "ASSET"
    private const val ID_SETTING = "SETTING"
    private const val KEY_SELECTED_SERVER = "SELECTED_SERVER"
    private const val KEY_ANG_CONFIGS = "ANG_CONFIGS"
    private const val KEY_SUB_SERVER_PREFIX = "SUB_SERVERS_"
    private const val KEY_SUB_IDS = "SUB_IDS"
    private const val KEY_WEBDAV_CONFIG = "WEBDAV_CONFIG"

    private val recoveryHandler = object : MMKVHandler {
        override fun onMMKVCRCCheckFail(mmapID: String) =
            recoverFromStorageError(mmapID, "CRC check")

        override fun onMMKVFileLengthError(mmapID: String) =
            recoverFromStorageError(mmapID, "file length check")

        override fun wantLogRedirecting(): Boolean = false

        override fun mmkvLog(
            level: MMKVLogLevel,
            file: String,
            line: Int,
            function: String,
            message: String
        ) = Unit
    }

    private val mainStorage by lazy { MMKV.mmkvWithID(ID_MAIN, MMKV.MULTI_PROCESS_MODE) }
    private val profileFullStorage by lazy { MMKV.mmkvWithID(ID_PROFILE_FULL_CONFIG, MMKV.MULTI_PROCESS_MODE) }
    private val serverRawStorage by lazy { MMKV.mmkvWithID(ID_SERVER_RAW, MMKV.MULTI_PROCESS_MODE) }
    private val serverAffStorage by lazy { MMKV.mmkvWithID(ID_SERVER_AFF, MMKV.MULTI_PROCESS_MODE) }
    private val subStorage by lazy { MMKV.mmkvWithID(ID_SUB, MMKV.MULTI_PROCESS_MODE) }
    private val assetStorage by lazy { MMKV.mmkvWithID(ID_ASSET, MMKV.MULTI_PROCESS_MODE) }
    private val settingsStorage by lazy { MMKV.mmkvWithID(ID_SETTING, MMKV.MULTI_PROCESS_MODE) }

    private inline fun <T> withProfileIndexLock(block: () -> T): T {
        // Subscription commits call profile writers while holding the same process/file lock.
        if (Thread.holdsLock(mainStorage)) return block()
        return synchronized(mainStorage) {
            mainStorage.lock()
            try {
                block()
            } finally {
                mainStorage.unlock()
            }
        }
    }

    private fun removeProfilePayloads(guids: Collection<String>) {
        if (guids.isEmpty()) return
        val keys = guids.toTypedArray()
        profileFullStorage.removeValuesForKeys(keys)
        serverAffStorage.removeValuesForKeys(keys)
        serverRawStorage.removeValuesForKeys(keys)
    }

    private fun requireStorageWrite(success: Boolean, message: String) {
        if (!success) throw ProfileStorageException(message)
    }

    private fun persistServerList(serverList: List<String>, subscriptionId: String): Boolean {
        return mainStorage.encode(serverListKey(subscriptionId), JsonUtil.toJson(serverList))
    }

    private fun serverListKey(subscriptionId: String): String {
        return "$KEY_SUB_SERVER_PREFIX${getSubscriptionId(subscriptionId)}"
    }

    /**
     * Returns every server referenced outside the target group, or null if the raw indexes
     * cannot provide a complete view.
     */
    private fun decodeServersReferencedByOtherGroups(subscriptionId: String): Set<String>? {
        val targetKey = serverListKey(subscriptionId)
        val keys = mainStorage.allKeys() ?: return null
        if (targetKey !in keys) return null

        val referencedServers = mutableSetOf<String>()
        for (key in keys) {
            if (!key.startsWith(KEY_SUB_SERVER_PREFIX) || key == targetKey) continue

            val json = mainStorage.decodeString(key)
            if (json.isNullOrBlank()) return null
            val serverIds = JsonUtil.fromJsonSafe(json, Array<String>::class.java) ?: return null
            referencedServers.addAll(serverIds)
        }
        return referencedServers
    }

    //endregion

    /**
     * Initializes MMKV with best-effort recovery so a damaged store is not silently discarded.
     */
    fun initialize(context: Context) {
        val logLevel = if (BuildConfig.DEBUG) {
            MMKVLogLevel.LevelDebug
        } else {
            MMKVLogLevel.LevelInfo
        }
        MMKV.initialize(
            context,
            context.filesDir.resolve("mmkv").absolutePath,
            null,
            logLevel,
            recoveryHandler
        )
    }

    private fun recoverFromStorageError(mmapID: String, error: String): MMKVRecoverStrategic {
        Log.e(TAG, "MMKV $error failed for $mmapID; attempting data recovery")
        return MMKVRecoverStrategic.OnErrorRecover
    }

    //region Server

    /**
     * Reads the legacy server list from KEY_ANG_CONFIGS for migration.
     * This method is for migration purposes only.
     *
     * @return The JSON string of legacy server list, or null if not exists.
     */
    fun readLegacyServerList(): String? {
        return mainStorage.decodeString(KEY_ANG_CONFIGS)
    }


    /**
     * Gets the selected server GUID.
     *
     * @return The selected server GUID.
     */
    fun getSelectServer(): String? {
        return mainStorage.decodeString(KEY_SELECTED_SERVER)
    }

    /**
     * Sets the selected server GUID.
     *
     * @param guid The server GUID.
     */
    internal fun selectIndexedServer(guid: String): Boolean = withProfileIndexLock {
        val profile = decodeServerConfig(guid) ?: return@withProfileIndexLock false
        val owner = getSubscriptionId(profile.subscriptionId)
        if (guid !in decodeServerList(owner) && guid !in decodeAllServerList()) return@withProfileIndexLock false
        mainStorage.encode(KEY_SELECTED_SERVER, guid)
    }

    fun setSelectServer(guid: String) {
        withProfileIndexLock {
            mainStorage.encode(KEY_SELECTED_SERVER, guid)
        }
    }

    /** Hold the index lock from the initial read through publication, including across processes. */
    internal fun sortServerIndex(id: String) {
        withProfileIndexLock {
            val current = decodeServerList(id)
            if (current.size < 2) return@withProfileIndexLock
            val sorted = orderByDelay(current) { decodeServerAffiliationInfo(it)?.testDelayMillis }
            if (sorted != current) requireStorageWrite(persistServerList(sorted, id), "Failed to sort profiles")
        }
    }

    internal fun reorderProfiles(groupId: String, requested: List<String>) {
        withProfileIndexLock {
            val current = decodeServerList(groupId)
            val merged = mergeOrder(current, requested)
            if (merged != current) requireStorageWrite(persistServerList(merged, groupId), "Failed to reorder servers")
        }
    }

    fun encodeServerList(serverList: MutableList<String>, subscriptionId: String) {
        withProfileIndexLock {
            persistServerList(serverList, subscriptionId)
        }
    }


    /**
     * Decodes the server list for a given subscription.
     * If subscriptionId is empty, returns ungrouped servers.
     * Otherwise, returns servers from the specified subscription's serverList.
     *
     * @param subscriptionId The subscription ID.
     * @return The list of server GUIDs.
     */
    fun decodeServerList(subscriptionId: String): MutableList<String> {
        val json = mainStorage.decodeString(serverListKey(subscriptionId))
        return if (json.isNullOrBlank()) {
            mutableListOf()
        } else {
            JsonUtil.fromJsonSafe(json, Array<String>::class.java)?.distinct()?.toMutableList() ?: mutableListOf()
        }
    }

    /**
     * Decodes all server list (merged from all subscriptions including default subscription).
     * Use this when you need the complete server list.
     *
     * @return The list of all server GUIDs.
     */
    fun decodeAllServerList(): MutableList<String> {
        val allServers = mutableListOf<String>()
        val subsList = decodeSubsList()

        // If DEFAULT_SUBSCRIPTION_ID is not in the subscriptions list, add its servers
        if (!subsList.contains(DEFAULT_SUBSCRIPTION_ID)) {
            allServers.addAll(decodeServerList(DEFAULT_SUBSCRIPTION_ID))
        }

        // Add servers from all subscriptions
        subsList.forEach { guid ->
            allServers.addAll(decodeServerList(guid))
        }

        return allServers.distinct().toMutableList()
    }


    /**
     * Decodes the server configuration.
     *
     * @param guid The server GUID.
     * @return The server configuration.
     */
    fun decodeServerConfig(guid: String): ProfileItem? {
        if (guid.isBlank()) {
            return null
        }
        val json = profileFullStorage.decodeString(guid)
        if (json.isNullOrBlank()) {
            return null
        }
        return JsonUtil.fromJsonSafe(json, ProfileItem::class.java)
    }


    // Freeze unambiguous legacy names before edits. Never guess which duplicate was intended.
    private fun protectChains(removed: Set<String> = emptySet(), incoming: Map<String, ProfileItem> = emptyMap()) {
        val indexed = SettingsManager.indexedProfiles()
        val pending = mutableMapOf<String, ProfileItem>()
        for ((key, chain) in indexed) {
            if (key in removed || chain.configType != com.v2ray.ang.enums.EConfigType.PROXYCHAIN) continue
            val refs = chain.chainReferences ?: try {
                ChainMembers.resolve(chain.proxyChainProfiles, indexed.values.toList()).map { member ->
                    ChainMembers.reference(indexed.entries.first { it.value === member }.key, member)
                }
            } catch (_: InvalidChain) {
                continue // Already ambiguous: the editor requires explicit member selection.
            }
            val bound = refs.map { ref ->
                val old = ChainMembers.memberId(ref, indexed) ?: return@map ref
                if (old !in removed) return@map ref
                val id = ProfileReplacement.findSelectedReplacement(incoming, old, indexed[old])
                requireStorageWrite(id != null, "Subscription would orphan a chain member")
                // Keep the old reference valid until the replacement index has committed.
                val stable = ChainMembers.reference(old, indexed.getValue(old))
                requireStorageWrite(ChainMembers.memberId(stable, incoming) == id,
                    "Ambiguous subscription chain replacement")
                stable
            }
            if (bound != chain.chainReferences) {
                pending[key] = chain.copy(chainReferences = bound)
            }
        }
        pending.forEach { (key, chain) ->
            requireStorageWrite(profileFullStorage.encode(key, JsonUtil.toJson(chain)), "Failed to preserve chain references")
        }
    }

    private fun canRemoveGroup(removable: List<String>): Boolean = try {
        protectChains(removable.toSet())
        true
    } catch (_: ProfileStorageException) {
        false
    }

    // Editing a server must not publish its GUID into a different group.
    internal fun saveFromEditor(guid: String, config: ProfileItem, raw: String? = null): String? = try {
        withProfileIndexLock {
            val key = guid.ifBlank { Utils.getUuid() }
            if (guid.isNotBlank()) {
                val stored = decodeServerConfig(guid) ?: return@withProfileIndexLock null
                val owner = resolveEditorGroup(guid, stored.subscriptionId, config.subscriptionId, ::decodeSubsList, ::decodeServerList)
                if (guid !in decodeServerList(owner)) return@withProfileIndexLock null
                config.subscriptionId = owner
            }
            protectChains()
            val oldRaw = if (raw != null) serverRawStorage.decodeString(key) else null
            if (raw != null && !serverRawStorage.encode(key, raw)) return@withProfileIndexLock null
            try {
                encodeServerConfig(key, config)
            } catch (failure: ProfileStorageException) {
                if (raw != null && guid.isNotBlank()) {
                    if (oldRaw == null) serverRawStorage.remove(key) else serverRawStorage.encode(key, oldRaw)
                }
                throw failure
            }
        }
    } catch (failure: ProfileStorageException) {
        Log.e(TAG, "Editor save failed", failure)
        null
    }

    internal fun resolveEditorGroup(
        guid: String,
        stored: String,
        edited: String,
        subscriptions: () -> List<String>,
        servers: (String) -> List<String>
    ): String {
        val candidates = sequence {
            yield(stored)
            yield(edited)
            yieldAll(subscriptions())

        }
        return candidates.filter { it.isNotBlank() && it != DEFAULT_SUBSCRIPTION_ID }
            .distinct().firstOrNull { guid in servers(it) }
            ?: if (guid in servers("")) "" else stored.ifBlank { edited }
    }

    /**
     * Encodes the server configuration.
     *
     * @param guid The server GUID.
     * @param config The server configuration.
     * @return The server GUID.
     */
    fun encodeServerConfig(guid: String, config: ProfileItem): String {
        val key = guid.ifBlank { Utils.getUuid() }
        withProfileIndexLock {
            requireStorageWrite(
                profileFullStorage.encode(key, JsonUtil.toJson(config)),
                "Failed to save profile payload",
            )

            // Use default subscription for servers without subscription
            val subId = getSubscriptionId(config.subscriptionId)
            val serverList = decodeServerList(subId)

            if (!serverList.contains(key)) {
                serverList.add(0, key)
                requireStorageWrite(
                    persistServerList(serverList, subId),
                    "Failed to publish profile index",
                )
                if (getSelectServer() == null) {
                    requireStorageWrite(
                        mainStorage.encode(KEY_SELECTED_SERVER, key),
                        "Failed to update selected profile",
                    )
                }
            }
        }

        return key
    }

    /**
     * Saves a profile batch before publishing its group index and removing replaced payloads.
     *
     * @param profiles Generated GUIDs and parsed profiles, in insertion order.
     * @param rawConfigs Optional raw configuration payloads keyed by profile GUID.
     * @param subscriptionId The destination subscription ID.
     * @param append Whether to append to the existing group index.
     */
    internal fun saveServerProfiles(
        profiles: Map<String, ProfileItem>,
        rawConfigs: Map<String, String>,
        subscriptionId: String,
        append: Boolean,
    ) {
        if (profiles.isEmpty()) return

        withProfileIndexLock {
            val replacedServers = if (append) {
                emptyList()
            } else {
                decodeServerList(subscriptionId).toList()
            }
            protectChains(replacedServers.toSet(), profiles)
            val previousSelection = getSelectServer()
            val selectedProfile = if (!append &&
                previousSelection != null &&
                previousSelection in replacedServers
            ) {
                decodeServerConfig(previousSelection)
            } else {
                null
            }
            val replacementSelection = if (previousSelection == "") null else ProfileReplacement.findSelectedReplacement(
                profiles = profiles,
                currentSelection = previousSelection,
                selectedProfile = selectedProfile,
            )

            profiles.forEach { (guid, profile) ->
                requireStorageWrite(
                    profileFullStorage.encode(guid, JsonUtil.toJson(profile)),
                    "Failed to save profile payload",
                )
                rawConfigs[guid]?.let { raw ->
                    requireStorageWrite(
                        serverRawStorage.encode(guid, raw),
                        "Failed to save raw profile payload",
                    )
                }
            }

            val serverList = if (append) {
                decodeServerList(subscriptionId)
            } else {
                mutableListOf()
            }
            val indexedServers = serverList.toHashSet()
            profiles.keys.forEach { guid ->
                if (indexedServers.add(guid)) {
                    serverList.add(0, guid)
                }
            }
            requireStorageWrite(
                persistServerList(serverList, subscriptionId),
                "Failed to publish profile index",
            )
            replacementSelection?.let { guid ->
                requireStorageWrite(
                    mainStorage.encode(KEY_SELECTED_SERVER, guid),
                    "Failed to update selected profile",
                )
            }
            if (replacedServers.isEmpty()) return@withProfileIndexLock

            if (selectedProfile != null && replacementSelection == null) {
                // Empty means explicit reselection is required, even if another group updates next.
                requireStorageWrite(mainStorage.encode(KEY_SELECTED_SERVER, ""), "Failed to clear stale selection")
            }
            val protectedServer = replacementSelection ?: previousSelection?.takeUnless { it in replacedServers }
            val referencedByOtherGroups = decodeServersReferencedByOtherGroups(subscriptionId)
            val removablePayloads = ProfileReplacement.findRemovablePayloads(
                replacedServers = replacedServers,
                replacementServers = profiles.keys,
                protectedServer = protectedServer,
                serversReferencedByOtherGroups = referencedByOtherGroups,
            )
            removeProfilePayloads(removablePayloads)
        }
    }

    /**
     * Removes the server configuration.
     *
     * @param guid The server GUID.
     */
    fun removeServer(guid: String) {
        removeCandidates(listOf(guid), invalidOnly = false)
    }

    internal fun removeCandidates(ids: List<String>, invalidOnly: Boolean): Int = withProfileIndexLock {
        val groups = deletionGroups(ids, invalidOnly,
            delay = { decodeServerAffiliationInfo(it)?.testDelayMillis },
            owner = { id -> decodeServerConfig(id)?.let { getSubscriptionId(it.subscriptionId) } })
        groups.entries.sumOf { (group, candidates) -> removeServers(candidates, group) }
    }

    /**
     * Removes the server configurations via subscription ID.
     *
     * @param subscriptionId The subscription ID.
     */
    internal fun clearManualProfiles(protectSelection: Boolean): Boolean = withProfileIndexLock {
        val ids = decodeServerList(DEFAULT_SUBSCRIPTION_ID)
        val selected = getSelectServer()
        if (ids.isEmpty()) return@withProfileIndexLock true
        val removable = checkNotNull(exclusiveProfiles(ids, decodeServersReferencedByOtherGroups(DEFAULT_SUBSCRIPTION_ID)))
        if (!canRemoveGroup(removable)) return@withProfileIndexLock false
        val clearsSelection = selected != null && selected in removable
        if (protectSelection && clearsSelection) return@withProfileIndexLock false
        requireStorageWrite(persistServerList(emptyList(), DEFAULT_SUBSCRIPTION_ID), "Failed to clear manual profiles")
        if (clearsSelection) mainStorage.remove(KEY_SELECTED_SERVER)
        removeProfilePayloads(removable)
        true
    }

    /**
     * Removes multiple server configurations from a subscription.
     *
     * @param guids The list of server GUIDs.
     * @param subscriptionId The subscription ID.
     */
    fun removeServers(guids: List<String>, subscriptionId: String): Int =
        withProfileIndexLock {
            val serverList = decodeServerList(subscriptionId)
            val candidates = removableProfiles(guids, serverList, getSelectServer())
            if (candidates.isEmpty()) return@withProfileIndexLock 0
            val indexed = SettingsManager.indexedProfiles()
            val protected = indexed.values.flatMap { chain ->
                if (chain.configType != com.v2ray.ang.enums.EConfigType.PROXYCHAIN) emptyList()
                else chain.chainReferences?.mapNotNull { ChainMembers.memberId(it, indexed) }
                    ?: ChainMembers.decode(chain.proxyChainProfiles).mapNotNull { name ->
                        indexed.entries.singleOrNull { it.value.remarks.trim() == name }?.key
                    }
            }.toSet()
            val removable = candidates - protected
            if (removable.isEmpty()) return@withProfileIndexLock 0
            val payloads = exclusiveProfiles(removable.toList(), decodeServersReferencedByOtherGroups(subscriptionId))
                ?: return@withProfileIndexLock 0
            serverList.removeAll(removable)
            requireStorageWrite(persistServerList(serverList, subscriptionId), "Failed to remove profiles")
            removeProfilePayloads(payloads)
            removable.size
        }

    /**
     * Decodes the server affiliation information.
     *
     * @param guid The server GUID.
     * @return The server affiliation information.
     */
    fun decodeServerAffiliationInfo(guid: String): ServerAffiliationInfo? {
        if (guid.isBlank()) {
            return null
        }
        val json = serverAffStorage.decodeString(guid)
        if (json.isNullOrBlank()) {
            return null
        }
        return JsonUtil.fromJsonSafe(json, ServerAffiliationInfo::class.java)
    }

    /**
     * Encodes the server test delay in milliseconds.
     *
     * @param guid The server GUID.
     * @param testResult The test delay in milliseconds.
     */
    fun encodeServerTestDelayMillis(guid: String, testResult: Long) {
        if (guid.isBlank()) {
            return
        }
        val aff = decodeServerAffiliationInfo(guid) ?: ServerAffiliationInfo()
        aff.testDelayMillis = testResult
        serverAffStorage.encode(guid, JsonUtil.toJson(aff))
    }

    /**
     * Clears all test delay results.
     *
     * @param keys The list of server GUIDs.
     */
    fun clearAllTestDelayResults(keys: List<String>?) {
        keys?.forEach { key ->
            decodeServerAffiliationInfo(key)?.let { aff ->
                aff.testDelayMillis = 0
                serverAffStorage.encode(key, JsonUtil.toJson(aff))
            }
        }
    }

    /**
     * Removes all server configurations.
     *
     * @return The number of server configurations removed.
     */
    fun removeAllServer(): Int = withProfileIndexLock {
        val count = profileFullStorage.allKeys()?.count() ?: 0
        val keys = mainStorage.allKeys().orEmpty().filter { it.startsWith(KEY_SUB_SERVER_PREFIX) }
        mainStorage.removeValuesForKeys((keys + KEY_SELECTED_SERVER).toTypedArray())
        profileFullStorage.clearAll()
        serverAffStorage.clearAll()
        serverRawStorage.clearAll()
        count
    }

    /**
     * Removes invalid server configurations.
     *
     * @param guid The server GUID.
     * @return The number of server configurations removed.
     */
    fun removeInvalidServer(guid: String): Int = withProfileIndexLock {
        val candidates = if (guid.isEmpty()) decodeAllServerList() else listOf(guid)
        removeCandidates(candidates, invalidOnly = true)
    }

    /**
     * Encodes the raw server configuration.
     *
     * @param guid The server GUID.
     * @param config The raw server configuration.
     */
    fun encodeServerRaw(guid: String, config: String) {
        serverRawStorage.encode(guid, config)
    }

    /**
     * Decodes the raw server configuration.
     *
     * @param guid The server GUID.
     * @return The raw server configuration.
     */
    fun decodeServerRaw(guid: String): String? {
        return serverRawStorage.decodeString(guid)
    }

    /**
     * Removes profile payloads that are provably absent from their raw SUB_SERVERS_* index.
     *
     * SUB_IDS and SUB are intentionally ignored: either store can be missing after MMKV
     * recovery while the group indexes still identify live profiles. If any group index or
     * profile payload needed for a decision is unreadable, that data is preserved.
     *
     * @return The number of profile payloads removed, or null if cleanup could not run safely.
     */
    internal fun removeOrphanedServerProfiles(): Int? = synchronized(mainStorage) {
        mainStorage.lock()
        try {
            val indexedServersBySubscription = mainStorage.allKeys().orEmpty()
                .asSequence()
                .filter { key -> key.startsWith(KEY_SUB_SERVER_PREFIX) }
                .associate { key ->
                    val subscriptionId = key.removePrefix(KEY_SUB_SERVER_PREFIX)
                    val json = mainStorage.decodeString(key)
                    val serverIds = if (json.isNullOrBlank()) {
                        null
                    } else {
                        JsonUtil.fromJsonSafe(json, Array<String>::class.java)?.toSet()
                    }
                    subscriptionId to serverIds
                }

            val profiles = profileFullStorage.allKeys().orEmpty().map { guid ->
                StoredProfileReference(
                    guid = guid,
                    subscriptionId = decodeServerConfig(guid)?.subscriptionId,
                )
            }
            val orphans = OrphanProfileCleaner.findOrphans(
                profiles = profiles,
                indexedServersBySubscription = indexedServersBySubscription,
                selectedServer = getSelectServer(),
            ) ?: return@synchronized null

            if (orphans.isNotEmpty()) {
                val keys = orphans.toTypedArray()
                profileFullStorage.removeValuesForKeys(keys)
                serverAffStorage.removeValuesForKeys(keys)
                serverRawStorage.removeValuesForKeys(keys)
            }
            orphans.size
        } finally {
            mainStorage.unlock()
        }
    }

    //endregion

    //region Subscriptions

    private fun getSubscriptionId(subscriptionId: String?): String {
        return subscriptionId?.ifEmpty { DEFAULT_SUBSCRIPTION_ID } ?: DEFAULT_SUBSCRIPTION_ID
    }

    /**
     * Initializes the subscription list.
     */
    private fun initSubsList() {
        if (decodeSubsList().isNotEmpty()) return
        withProfileIndexLock {
            if (decodeSubsList().isNotEmpty()) return@withProfileIndexLock
            val recovered = subStorage.allKeys()?.toMutableList().orEmpty()
            if (recovered.isNotEmpty()) encodeSubsList(recovered.toMutableList())
        }
    }

    /**
     * Decodes the subscriptions.
     *
     * @return The list of subscriptions.
     */
    fun decodeSubscriptions(): List<SubscriptionCache> {
        initSubsList()

        val subscriptions = mutableListOf<SubscriptionCache>()
        decodeSubsList().forEach { key ->
            val json = subStorage.decodeString(key)
            if (!json.isNullOrBlank()) {
                val item = JsonUtil.fromJsonSafe(json, SubscriptionItem::class.java) ?: SubscriptionItem()
                subscriptions.add(SubscriptionCache(key, item))
            }
        }
        return subscriptions
    }

    /**
     * Removes the subscription.
     *
     * @param subid The subscription ID.
     */
    fun removeSubscription(subid: String): Boolean = withProfileIndexLock {
        if (subid.isBlank() || subid == DEFAULT_SUBSCRIPTION_ID) return@withProfileIndexLock false
        val subsList = decodeSubsList()
        if (!subsList.remove(subid)) return@withProfileIndexLock false
        val raw = mainStorage.decodeString(serverListKey(subid))
        val ids = if (raw == null) emptyList() else
            JsonUtil.fromJsonSafe(raw, Array<String>::class.java)?.toList() ?: return@withProfileIndexLock false
        val removable = exclusiveProfiles(ids, decodeServersReferencedByOtherGroups(subid))
            ?: return@withProfileIndexLock false
        if (!canRemoveGroup(removable)) return@withProfileIndexLock false
        if (!mainStorage.encode(KEY_SUB_IDS, JsonUtil.toJson(subsList))) return@withProfileIndexLock false
        mainStorage.remove(serverListKey(subid))
        subStorage.remove(subid)
        val selected = getSelectServer()
        if (selected != null && selected in removable) mainStorage.remove(KEY_SELECTED_SERVER)
        removeProfilePayloads(removable)
        true
    }

    /** Recheck the request snapshot before replacing any existing profiles. */
    internal fun commitSubscriptionUpdate(id: String, expected: SubscriptionItem,
        usage: com.v2ray.ang.dto.entities.SubscriptionUsage?, title: String?, save: () -> Int): Int =
        withProfileIndexLock {
            commitIfCurrent(decodeSubscription(id), expected, save) { updated ->
                encodeSubscription(id, updated.copy(usage = usage, remarks = title ?: updated.remarks,
                    autoTitle = updated.autoTitle || updated.remarks == "import sub"))
            }
        }

    internal fun editSubscription(id: String, edit: (SubscriptionItem) -> SubscriptionItem?): Boolean =
        withProfileIndexLock {
            val current = decodeSubscription(id) ?: return@withProfileIndexLock false
            val result = edit(current) ?: return@withProfileIndexLock false
            requireStorageWrite(subStorage.encode(id, JsonUtil.toJson(result)), "Failed to edit subscription")
            true
        }


    internal fun addSubscriptionOnce(id: String, item: SubscriptionItem): String? = withProfileIndexLock {
        val existing = decodeSubscriptions().firstOrNull {
            sameSubscriptionUrl(it.subscription.url, item.url)
        }
        if (existing == null) encodeSubscription(id, item)
        existing?.guid
    }

    fun encodeSubscription(guid: String, subItem: SubscriptionItem): Unit = withProfileIndexLock {
        val key = guid.ifBlank { Utils.getUuid() }
        subStorage.encode(key, JsonUtil.toJson(subItem))

        val subsList = decodeSubsList()
        if (!subsList.contains(key)) {
            subsList.add(key)
            encodeSubsList(subsList)
        }
    }

    /**
     * Decodes the subscription.
     *
     * @param subscriptionId The subscription ID.
     * @return The subscription item.
     */
    fun decodeSubscription(subscriptionId: String): SubscriptionItem? {
        val json = subStorage.decodeString(subscriptionId) ?: return null
        return JsonUtil.fromJsonSafe(json, SubscriptionItem::class.java)
    }

    internal fun reorderSubscriptions(requested: List<String>) = withProfileIndexLock {
        val latest = decodeSubsList()
        val merged = mergeOrder(latest, requested)
        if (merged != latest) encodeSubsList(merged.toMutableList())
    }

    /**
     * Encodes the subscription list.
     *
     * @param subsList The list of subscription IDs.
     */
    fun encodeSubsList(subsList: MutableList<String>) {
        mainStorage.encode(KEY_SUB_IDS, JsonUtil.toJson(subsList))
    }

    /**
     * Decodes the subscription list.
     *
     * @return The list of subscription IDs.
     */
    fun decodeSubsList(): MutableList<String> {
        val json = mainStorage.decodeString(KEY_SUB_IDS)
        return if (json.isNullOrBlank()) {
            mutableListOf()
        } else {
            // Keep the first occurrence so a damaged index cannot produce duplicate Compose keys.
            JsonUtil.fromJsonSafe(json, Array<String>::class.java)?.distinct()?.toMutableList() ?: mutableListOf()
        }
    }

    //endregion

    //region Asset

    /**
     * Decodes the asset URLs.
     *
     * @return The list of asset URLs.
     */
    fun decodeAssetUrls(): List<AssetUrlCache> {
        val assetUrlItems = mutableListOf<AssetUrlCache>()
        assetStorage.allKeys()?.forEach { key ->
            val json = assetStorage.decodeString(key)
            if (!json.isNullOrBlank()) {
                val item = JsonUtil.fromJsonSafe(json, AssetUrlItem::class.java) ?: AssetUrlItem()
                assetUrlItems.add(AssetUrlCache(key, item))
            }
        }
        return assetUrlItems.sortedBy { it.assetUrl.addedTime }
    }

    /**
     * Removes the asset URL.
     *
     * @param assetid The asset ID.
     */
    fun removeAssetUrl(assetid: String) {
        assetStorage.remove(assetid)
    }

    /**
     * Encodes the asset.
     *
     * @param assetid The asset ID.
     * @param assetItem The asset item.
     */
    fun encodeAsset(assetid: String, assetItem: AssetUrlItem): Boolean {
        val key = assetid.ifBlank { Utils.getUuid() }
        return assetStorage.encode(key, JsonUtil.toJson(assetItem))
    }

    /**
     * Decodes the asset.
     *
     * @param assetid The asset ID.
     * @return The asset item.
     */
    fun decodeAsset(assetid: String): AssetUrlItem? {
        val json = assetStorage.decodeString(assetid) ?: return null
        return JsonUtil.fromJsonSafe(json, AssetUrlItem::class.java)
    }

    //endregion

    //region Routing

    /**
     * Decodes the routing rulesets.
     *
     * @return The list of routing rulesets.
     */
    fun decodeRoutingRulesets(): MutableList<RulesetItem>? {
        val ruleset = settingsStorage.decodeString(PREF_ROUTING_RULESET)
        if (ruleset.isNullOrEmpty()) return null
        return JsonUtil.fromJsonSafe(ruleset, Array<RulesetItem>::class.java)?.toMutableList() ?: mutableListOf()
    }

    /**
     * Encodes the routing rulesets.
     *
     * @param rulesetList The list of routing rulesets.
     */
    fun encodeRoutingRulesets(rulesetList: MutableList<RulesetItem>?, notify: Boolean = true) {
        val value = rulesetList?.let { JsonUtil.toJson(it) }.orEmpty()
        if (encodeSettings(PREF_ROUTING_RULESET, value) && notify) SettingsChangeManager.routingChanged()
    }

    //endregion

    //region settings
    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: String?): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Int): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Long): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Float): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    internal data class AppScope(val enabled: Boolean, val bypass: Boolean, val packages: Set<String>)

    private inline fun <T> withScopeLock(block: () -> T): T = synchronized(settingsStorage) {
        settingsStorage.lock()
        try { block() } finally { settingsStorage.unlock() }
    }

    private fun readScope() = AppScope(
        decodeSettingsBool(com.v2ray.ang.AppConfig.PREF_PER_APP_PROXY, false),
        decodeSettingsBool(com.v2ray.ang.AppConfig.PREF_BYPASS_APPS, false),
        decodeSettingsStringSet(com.v2ray.ang.AppConfig.PREF_PER_APP_PROXY_SET).orEmpty().toSet()
    )

    internal fun appScope() = withScopeLock { readScope() }

    internal fun importAppScope(next: AppScope): Boolean = withScopeLock {
        val old = readScope()
        fun write(value: AppScope): Boolean {
            val packages = encodeSettings(com.v2ray.ang.AppConfig.PREF_PER_APP_PROXY_SET, value.packages.toMutableSet())
            val mode = encodeSettings(com.v2ray.ang.AppConfig.PREF_BYPASS_APPS, value.bypass)
            val enabled = encodeSettings(com.v2ray.ang.AppConfig.PREF_PER_APP_PROXY, value.enabled)
            return packages && mode && enabled && readScope() == value
        }
        applyVerifiedScope(old, next, ::write) { Log.e(TAG, "Cannot restore previous per-app settings") }
    }

    fun encodeSettings(key: String, value: Boolean): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: MutableSet<String>): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Decodes the settings string.
     *
     * @param key The settings key.
     * @return The settings value.
     */
    fun decodeSettingsString(key: String): String? {
        return settingsStorage.decodeString(key)
    }

    /**
     * Decodes the settings string.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsString(key: String, defaultValue: String?): String? {
        return settingsStorage.decodeString(key, defaultValue)
    }

    /**
     * Decodes the settings integer.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsInt(key: String, defaultValue: Int): Int {
        return settingsStorage.decodeInt(key, defaultValue)
    }

    /**
     * Decodes the settings long.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsLong(key: String, defaultValue: Long): Long {
        return settingsStorage.decodeLong(key, defaultValue)
    }

    /**
     * Decodes the settings float.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsFloat(key: String, defaultValue: Float): Float {
        return settingsStorage.decodeFloat(key, defaultValue)
    }

    /**
     * Decodes the settings boolean.
     *
     * @param key The settings key.
     * @return The settings value.
     */
    fun decodeSettingsBool(key: String): Boolean {
        return settingsStorage.decodeBool(key, false)
    }

    /**
     * Decodes the settings boolean.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsBool(key: String, defaultValue: Boolean): Boolean {
        return settingsStorage.decodeBool(key, defaultValue)
    }

    /**
     * Decodes the settings string set.
     *
     * @param key The settings key.
     * @return The settings value.
     */
    fun decodeSettingsStringSet(key: String): MutableSet<String>? {
        return settingsStorage.decodeStringSet(key)
    }


    /**
     * Encodes the start on boot setting.
     *
     * @param startOnBoot Whether to start on boot.
     */
    fun encodeStartOnBoot(startOnBoot: Boolean) {
        encodeSettings(PREF_IS_BOOTED, startOnBoot)
    }

    /**
     * Decodes the start on boot setting.
     *
     * @return Whether to start on boot.
     */
    fun decodeStartOnBoot(): Boolean {
        return decodeSettingsBool(PREF_IS_BOOTED, false)
    }

    //endregion

    internal fun restoreWithRollback(source: java.io.File, expected: Long): Boolean = withProfileIndexLock {
        val account = decodeWebDavConfig()
        val snapshot = java.io.File(source.parentFile, "rollback_${System.nanoTime()}")
        if (!snapshot.mkdir()) return@withProfileIndexLock false
        var retain = false
        try {
            listOf(mainStorage, profileFullStorage, serverRawStorage, serverAffStorage,
                subStorage, assetStorage, settingsStorage).forEach { it.sync() }
            val count = MMKV.backupAllToDirectory(snapshot.absolutePath).toLong()
            if (count <= 0 || completeBackup(snapshot) != count) return@withProfileIndexLock false
            // Preserve the local account in the private rollback copy, never in the exported archive.
            val committed = runCatching {
                MMKV.restoreAllFromDirectory(source.absolutePath).toLong() == expected &&
                    (account == null || encodeWebDavConfig(account))
            }.getOrDefault(false)
            if (!committed) {
                retain = !runCatching {
                    MMKV.restoreAllFromDirectory(snapshot.absolutePath).toLong() == count
                }.getOrDefault(false)
                if (retain) Log.e(TAG, "Restore rollback failed, preserved ${snapshot.name}")
            }
            committed
        } finally {
            if (!retain) snapshot.deleteRecursively()
        }
    }

    // Rebuild MAIN in a fresh file. Removing a key in place can leave old values in MMKV pages.
    internal fun exportBackup(directory: java.io.File): Boolean = withProfileIndexLock {
        val path = directory.absolutePath
        // Materialize the stores so an empty store also replaces stale data on restore.
        val stores = listOf(mainStorage, profileFullStorage, serverRawStorage, serverAffStorage,
            subStorage, assetStorage, settingsStorage)
        stores.forEach { it.sync() }
        val count = MMKV.backupAllToDirectory(path)
        val required = listOf(ID_MAIN, ID_PROFILE_FULL_CONFIG, ID_SERVER_RAW, ID_SERVER_AFF, ID_SUB, ID_ASSET, ID_SETTING)
        if (required.any { !java.io.File(directory, it).isFile } || backupStoreCount(directory) != count.toLong()) return@withProfileIndexLock false
        for (name in listOf(ID_MAIN, "$ID_MAIN.crc")) {
            if (!java.io.File(directory, name).delete()) return@withProfileIndexLock false
        }
        val clean = MMKV.mmkvWithID(ID_MAIN, MMKV.SINGLE_PROCESS_MODE, null, path)
        try {
            for (key in mainStorage.allKeys().orEmpty()) {
                if (key == KEY_WEBDAV_CONFIG) continue
                val value = mainStorage.decodeString(key) ?: return@withProfileIndexLock false
                if (!clean.encode(key, value)) return@withProfileIndexLock false
            }
            clean.sync()
            writeBackupInventory(directory) && backupStoreCount(directory) == count.toLong()
        } finally {
            clean.close()
        }
    }

    //region WebDAV

    /**
     * Encodes the WebDAV config as JSON into storage.
     */
    fun encodeWebDavConfig(config: WebDavConfig): Boolean {
        return mainStorage.encode(KEY_WEBDAV_CONFIG, JsonUtil.toJson(config))
    }

    /**
     * Decodes the WebDAV config from storage.
     */
    fun decodeWebDavConfig(): WebDavConfig? {
        val json = mainStorage.decodeString(KEY_WEBDAV_CONFIG) ?: return null
        return JsonUtil.fromJsonSafe(json, WebDavConfig::class.java)
    }

    //endregion

    //region Compose helpers for Settings

    /**
     * MMKV-backed String state, auto-persists and notifies on change.
     */
    @Composable
    fun rememberMmkvString(
        key: String,
        default: String = ""
    ): MutableState<String> {
        val state = remember(key) {
            mutableStateOf(decodeSettingsString(key, default) ?: default)
        }

        LaunchedEffect(key) {
            snapshotFlow { state.value }
                .drop(1)
                .distinctUntilChanged()
                .collectLatest { value ->
                    encodeSettings(key, value)
                    SettingsChangeManager.notifySettingChanged(key)
                }
        }
        return state
    }

    /**
     * MMKV-backed Boolean state, auto-persists and notifies on change.
     */
    @Composable
    fun rememberMmkvBool(
        key: String,
        default: Boolean = false
    ): MutableState<Boolean> {
        val state = remember(key) {
            mutableStateOf(decodeSettingsBool(key, default))
        }

        LaunchedEffect(key) {
            snapshotFlow { state.value }
                .drop(1)
                .distinctUntilChanged()
                .collectLatest { value ->
                    encodeSettings(key, value)
                    SettingsChangeManager.notifySettingChanged(key)
                }
        }
        return state
    }

    //endregion
}
