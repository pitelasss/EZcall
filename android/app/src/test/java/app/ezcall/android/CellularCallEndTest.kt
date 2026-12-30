package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Test

class CellularCallEndTest {
    private fun cause(code: String, telephony: String = "36/-1", ims: String = "null") =
        "10:00:00.000 - SET_DISCONNECTED (disconnected set explicitly> DisconnectCause [ Code: ($code) Label: () " +
            "Description: () Reason: (200, $code) Tone: (27)  TelephonyCause: $telephony ImsReasonInfo: $ims]):CSW.sDc@Ab"

    @Test fun readsTheReasonFromTheTelecomRecord() {
        assertEquals(CellularCallEnd.LOCAL, CellularCallEnd.classify(
            cause("LOCAL", "3/-1", "ImsReasonInfo :: {501 : CODE_USER_TERMINATED, 200, null}")))
        assertEquals(CellularCallEnd.ENDED, CellularCallEnd.classify(
            cause("REMOTE", "2/-1", "ImsReasonInfo :: {510 : CODE_USER_TERMINATED_BY_REMOTE, 210, null}")))
        assertEquals(CellularCallEnd.BUSY, CellularCallEnd.classify(cause("BUSY", "4/17")))
        assertEquals(CellularCallEnd.BUSY, CellularCallEnd.classify(
            cause("REMOTE", "2/-1", "ImsReasonInfo :: {338 : CODE_SIP_BUSY, 486, Busy Here}")))
        assertEquals(CellularCallEnd.DECLINED, CellularCallEnd.classify(
            cause("REMOTE", "2/-1", "ImsReasonInfo :: {361 : CODE_SIP_USER_REJECTED, 603, Decline}")))
        assertEquals(CellularCallEnd.DECLINED, CellularCallEnd.classify(cause("REMOTE", "2/21")))
        assertEquals(CellularCallEnd.FAILED, CellularCallEnd.classify(cause("ERROR")))
    }

    @Test fun earlierCallsNeverExplainThisOne() {
        val old = cause("BUSY", "4/17")
        val registry = listOf("mCallDisconnectCause=4", "mCallPreciseDisconnectCause=17")
        val before = CellularCallEnd.Records(listOf(old), registry)
        assertEquals(CellularCallEnd.UNKNOWN, before.endedSince(before))
        assertEquals(CellularCallEnd.ENDED, before.copy(telecom = listOf(old, cause("REMOTE", "2/-1"))).endedSince(before))
        assertEquals(CellularCallEnd.LOCAL, before.copy(registry = listOf("mCallDisconnectCause=3", registry[1])).endedSince(before))
        val idle = CellularCallEnd.Records(registry = listOf("mCallDisconnectCause=-1", "mCallPreciseDisconnectCause=-1"))
        assertEquals(CellularCallEnd.BUSY, idle.copy(registry = registry).endedSince(idle))
    }

    @Test fun aLocalHangUpNeedsNoTone() {
        assertEquals(null, CellularCallEnd.LOCAL.tone)
        assertEquals(CellularCallEnd.UNKNOWN, CellularCallEnd.of(null))
        CellularCallEnd.entries.forEach { assertEquals(it, CellularCallEnd.of(it.wire)) }
    }
}
