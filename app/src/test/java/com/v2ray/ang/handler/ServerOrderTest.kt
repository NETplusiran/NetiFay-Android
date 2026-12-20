package com.v2ray.ang.handler

import org.junit.Assert.*
import org.junit.Test

class ServerOrderTest {
    @Test fun onlyFailedTestsRemainEligible() {
        val delays = mapOf("a" to -1L, "b" to 0L, "c" to 50L)
        val ids = listOf("a", "a", "", "b", "c", "missing")
        assertEquals(mapOf("manual" to listOf("a")), deletionGroups(ids, true, delays::get) { "manual" })
    }

    @Test fun separateOwnersAndSkipDeletedProfiles() {
        val owners = mapOf("a" to "", "b" to "sub", "c" to "")
        val groups = deletionGroups(listOf("a","b","gone","c"), false, { error("unexpected") }, owners::get)
        assertEquals(mapOf("" to listOf("a","c"), "sub" to listOf("b")), groups)
    }

    @Test fun selectionChangedWhileWaitingForDeletion() {
        val planned = deletionGroups(listOf("a","b","a"), false, { null }, { "sub" })
        assertEquals(setOf("a"), removableProfiles(planned.getValue("sub"), listOf("a","b","new"), "b"))
    }

    @Test fun delayedDragCannotRestoreDeletedServers() {
        assertEquals(emptyList<String>(), mergeOrder(emptyList(), listOf("b", "a")))
        assertEquals(listOf("b", "a"), mergeOrder(listOf("a", "b"), listOf("b", "removed", "a")))
    }

    @Test fun concurrentImportKeepsItsPosition() {
        assertEquals(listOf("b", "new", "a"), mergeOrder(listOf("a", "new", "b"), listOf("b", "a")))
    }

    @Test fun duplicateKeysDoNotExhaustIterator() {
        assertEquals(listOf("b", "a"), mergeOrder(listOf("a", "a", "b"), listOf("b", "a")))
    }

    @Test fun sharedProfilesSurviveGroupDeletion() {
        assertEquals(listOf("a"), exclusiveProfiles(listOf("a", "b", "a"), setOf("b")))
    }

    @Test fun unknownOwnershipPreventsDeletion() {
        assertNull(exclusiveProfiles(listOf("a"), null))
        assertEquals(emptyList<String>(), exclusiveProfiles(emptyList(), null))
    }
}
