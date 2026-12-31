package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellularCallListTest {
    private val first = "[Call id=TC@25, state=ACTIVE, tpac=ComponentInfo{com.android.phone/x}, 1, UserHandle{0}, cmgr=null]"

    @Test fun readsOnlyTheLiveList() {
        val calls = parse(first, "[Call id=TC@26, state=RINGING, tpac=null]")
        assertEquals(mapOf("TC@25" to "ACTIVE", "TC@26" to "RINGING"), calls)
        assertEquals(emptyMap<String, String>(), parse())
        assertEquals(mapOf("TC@25" to "ACTIVE"), parse(first, "[Call id=TC@26, state=DISCONNECTED, tpac=null]"))
    }

    @Test fun reportsAnUnreadableDump() {
        assertNull(CellularCallList.parse(sequenceOf("Permission Denial")))
        assertNull(CellularCallList.parse(sequenceOf("CallsManager: ", "  mCalls: ", "    $first")))
    }

    @Test fun survivesTheHelperConnection() {
        for (calls in listOf(null, emptyMap(), mapOf("TC@25" to "ACTIVE", "TC@26" to "RINGING")))
            assertEquals(calls, CellularCallList.decode(CellularCallList.encode(calls)))
        assertNull(CellularCallList.decode(ByteArray(0)))
    }

    @Test fun findsTheCallInProgress() {
        assertEquals("TC@25", CellularCallList.activeBehindRing(mapOf("TC@25" to "ACTIVE", "TC@26" to "RINGING")))
        assertNull(CellularCallList.activeBehindRing(mapOf("TC@25" to "ON_HOLD", "TC@26" to "ACTIVE")))
        assertNull(CellularCallList.activeBehindRing(mapOf("TC@25" to "ACTIVE")))
        assertNull(CellularCallList.activeBehindRing(mapOf("TC@24" to "ON_HOLD", "TC@25" to "ACTIVE", "TC@26" to "RINGING")))
        assertNull(CellularCallList.activeBehindRing(null))
    }

    @Test fun waitsUntilTelecomListsTheSecondCall() {
        val both = mapOf("TC@25" to "ACTIVE", "TC@26" to "RINGING")
        val reads = ArrayDeque(listOf(mapOf("TC@25" to "ACTIVE"), null, both))
        var pauses = 0
        assertEquals("TC@25", CellularCallList.awaitActiveBehindRing(8, { reads.removeFirst() }) { pauses++ })
        assertEquals(2, pauses)
        // One call alone never proves which one it is.
        assertNull(CellularCallList.awaitActiveBehindRing(3, { mapOf("TC@25" to "ACTIVE") }) { pauses++ })
        assertEquals(4, pauses)
    }

    @Test fun describesStatesWithoutIds() {
        assertEquals("ACTIVE+RINGING", CellularCallList.describe(mapOf("TC@25" to "ACTIVE", "TC@26" to "RINGING")))
        assertEquals("none", CellularCallList.describe(emptyMap()))
        assertEquals("unreadable", CellularCallList.describe(null))
    }

    @Test fun trustsOnlyTheOriginalCall() {
        assertTrue(CellularCallList.onlyOriginal(mapOf("TC@25" to "ACTIVE"), "TC@25"))
        // The second call was answered: first on hold, or replaced.
        assertFalse(CellularCallList.onlyOriginal(mapOf("TC@25" to "ON_HOLD", "TC@26" to "ACTIVE"), "TC@25"))
        assertFalse(CellularCallList.onlyOriginal(mapOf("TC@26" to "ACTIVE"), "TC@25"))
        assertFalse(CellularCallList.onlyOriginal(mapOf("TC@25" to "ACTIVE", "TC@26" to "RINGING"), "TC@25"))
        assertFalse(CellularCallList.onlyOriginal(null, "TC@25"))
        assertFalse(CellularCallList.onlyOriginal(mapOf("TC@25" to "ACTIVE"), null))
    }

    private fun parse(vararg calls: String) = CellularCallList.parse(sequenceOf("CallsManager: ", "  mCalls: ") +
        calls.asSequence().map { "    $it" } +
        sequenceOf("  mCallAudioManager:", "    All calls:", "      [Call id=TC@9, state=ACTIVE, tpac=null]"))
}
