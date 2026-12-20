package com.v2ray.ang.handler

import com.google.gson.Gson
import com.v2ray.ang.dto.entities.ProfileItem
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
