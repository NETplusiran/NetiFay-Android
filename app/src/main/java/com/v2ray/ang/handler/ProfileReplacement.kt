package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.ProfileItem

internal object ProfileReplacement {

    /**
     * Finds the profile that should become selected after publishing a replacement batch.
     * The first profile becomes selected when the store has no current selection.
     */
    fun findSelectedReplacement(
        profiles: Map<String, ProfileItem>,
        currentSelection: String?,
        selectedProfile: ProfileItem?,
    ): String? {
        if (profiles.isEmpty()) return null
        if (currentSelection.isNullOrBlank()) return profiles.keys.first()
        if (selectedProfile == null) return null

        // A label alone is not an endpoint. Never silently switch countries or protocols.
        if (selectedProfile.server.isNullOrBlank()) return null
        val endpoints = profiles.entries.filter { (_, candidate) ->
            candidate.configType == selectedProfile.configType &&
                isSameText(candidate.server, selectedProfile.server) &&
                candidate.serverPort.orEmpty().trim() == selectedProfile.serverPort.orEmpty().trim()
        }
        val matching = endpoints.filter { (_, p) ->
            // Ignore display metadata only. Transport, credentials and TLS must still agree.
            p.copy(remarks = selectedProfile.remarks, addedTime = selectedProfile.addedTime,
                description = selectedProfile.description, server = selectedProfile.server,
                serverPort = selectedProfile.serverPort) == selectedProfile
        }
        return matching.singleOrNull { isSameText(it.value.remarks, selectedProfile.remarks) }?.key
            ?: matching.singleOrNull()?.key

    }

    /**
     * Finds replaced payloads that are safe to remove.
     *
     * A null cross-group reference set means that at least one raw group index could not
     * be read. In that case deletion fails closed.
     */
    fun findRemovablePayloads(
        replacedServers: Collection<String>,
        replacementServers: Set<String>,
        protectedServer: String?,
        serversReferencedByOtherGroups: Set<String>?,
    ): Set<String> {
        if (serversReferencedByOtherGroups == null) return emptySet()

        return replacedServers.filterTo(linkedSetOf()) { guid ->
            guid != protectedServer &&
                    guid !in replacementServers &&
                    guid !in serversReferencedByOtherGroups
        }
    }

    private fun isSameText(left: String?, right: String?): Boolean {
        if (left.isNullOrBlank() || right.isNullOrBlank()) return false
        return left.trim().equals(right.trim(), ignoreCase = true)
    }
}
