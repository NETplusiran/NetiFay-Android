package com.v2ray.ang.handler

import com.google.gson.Gson
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ChainReference
import com.v2ray.ang.extension.isComplexType

internal class InvalidChain : IllegalArgumentException("Proxy chain member missing, ambiguous or invalid")

internal object ChainMembers {
    private const val PREFIX = "chain-json-v1:"
    private val gson = Gson()

    fun encode(names: List<String>): String = PREFIX + gson.toJson(names)

    fun decode(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val names = if (value.startsWith(PREFIX)) {
                gson.fromJson(value.removePrefix(PREFIX), Array<String>::class.java).toList()
            } else value.split(',')
            names.map { it.trim() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun reference(id: String, p: ProfileItem) =
        ChainReference(id, p.subscriptionId, p.configType, p.server, p.serverPort)

    fun memberId(ref: ChainReference, indexed: Map<String, ProfileItem>): String? {
        val original = indexed[ref.guid]
        if (original != null) return ref.guid.takeIf { original.configType == ref.type && !ref.type.isComplexType() }
        // Subscription refresh generates new IDs. Rebind only to an unambiguous endpoint in the same subscription.
        if (ref.subscription.isBlank() || ref.host.isNullOrBlank() || ref.type.isComplexType()) return null
        return indexed.entries.singleOrNull { (_, p) ->
            p.subscriptionId == ref.subscription && p.configType == ref.type &&
                p.server.equals(ref.host, ignoreCase = true) && p.serverPort == ref.port
        }?.key
    }

    fun resolveIndexed(chain: ProfileItem, indexed: Map<String, ProfileItem>): List<ProfileItem> {
        val refs = chain.chainReferences ?: return resolve(chain.proxyChainProfiles, indexed.values.toList())
        if (refs.size < 2) throw InvalidChain()
        return refs.map { indexed[memberId(it, indexed)] ?: throw InvalidChain() }
    }

    fun resolve(value: String?, candidates: List<ProfileItem>): List<ProfileItem> {
        val members = decode(value)
        if (members.size < 2) throw InvalidChain()
        // Old comma-separated data is ambiguous when a name itself contained a comma.
        if (!value.orEmpty().startsWith(PREFIX) && candidates.any {
                val name = it.remarks.trim()
                ',' in name && ",$value,".contains(",$name,")
            }) throw InvalidChain()
        val byName = candidates.groupBy { it.remarks.trim() }
        return members.map { name ->
            if (name.isBlank()) throw InvalidChain()
            byName[name]?.singleOrNull()?.takeUnless { it.configType.isComplexType() } ?: throw InvalidChain()
        }
    }
}
