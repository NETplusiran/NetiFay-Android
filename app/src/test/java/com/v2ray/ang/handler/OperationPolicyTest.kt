package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class OperationPolicyTest {
    private fun profile(name: String) = ProfileItem(configType = EConfigType.VLESS, remarks = name)

    @Test fun csvLegacyChainsStillResolve() {
        val profiles = listOf(profile("a"), profile("b"))
        assertEquals(profiles.reversed(), ChainMembers.resolve("b,a", profiles))
    }

    @Test fun commaNamesRoundTrip() {
        val names = listOf("Node, 1", "تهران", "node,2")
        val profiles = names.map(::profile)
        assertEquals(profiles, ChainMembers.resolve(ChainMembers.encode(names), profiles))
    }

    @Test fun missingHopIsNeverDropped() {
        assertThrows(InvalidChain::class.java) {
            ChainMembers.resolve("a,b,c", listOf(profile("a"), profile("c")))
        }
    }

    @Test fun duplicateNamesCannotChooseFirst() {
        assertThrows(InvalidChain::class.java) {
            ChainMembers.resolve("a,b", listOf(profile("a"), profile("a"), profile("b")))
        }
    }

    @Test fun ambiguousLegacyCommaFailsClosed() {
        assertThrows(InvalidChain::class.java) {
            ChainMembers.resolve("a,b,c", listOf("a","b","c","a,b").map(::profile))
        }
    }

    @Test fun invalidInputIsRejected() {
        for (encoded in listOf(null, "a", "a,", "chain-json-v1:invalid")) {
            assertThrows(InvalidChain::class.java) {
                ChainMembers.resolve(encoded, listOf(profile("a")))
            }
        }
    }

    @Test fun reorderRetainsNewAndOmitsDeleted() {
        assertEquals(listOf("b","new","a"), mergeOrder(listOf("a","new","b"), listOf("b","gone","a")))
        assertEquals(emptyList<String>(), mergeOrder(emptyList(), listOf("gone")))
    }

    @Test fun overlappingUpdatesStayBusyUntilLastCompletion() {
        val pending = PendingOperations()
        assertTrue(pending.begin())
        assertTrue(pending.begin())
        assertTrue(pending.finish())
        assertFalse(pending.finish())
    }

    @Test fun importSizeIsCheckedInBytes() {
        assertEquals("abcd", readConfigText("abcd".byteInputStream(), 4))
        assertThrows(IOException::class.java) { readConfigText("abcde".byteInputStream(), 4) }
        assertEquals("", readConfigText("".byteInputStream(), 0))
    }
}
