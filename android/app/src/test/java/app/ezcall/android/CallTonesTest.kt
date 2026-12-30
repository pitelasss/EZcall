package app.ezcall.android

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallTonesTest {
    @Test fun staysSilentUntilTheNetworkReportsRinging() {
        val tones = CallTones("call")
        repeat(100) { assertEquals(0, peak(tones.frame())) }
        assertTrue(tones.play(CallTones.Tone.RINGING))
        assertFalse(tones.play(CallTones.Tone.RINGING))
        val frames = List(300) { peak(tones.frame()) > 1_000 }
        assertEquals(List(50) { true } + List(200) { false } + List(50) { true }, frames)
    }

    @Test fun eachReasonHasItsOwnRhythm() {
        assertEquals(6, bursts(CallTones.Tone.BUSY))
        assertEquals(15, bursts(CallTones.Tone.FAILED))
        assertEquals(3, bursts(CallTones.Tone.ENDED))
        assertEquals(0, bursts(CallTones.Tone.SILENCE))
    }

    @Test fun changingTheToneStartsItFromTheBeginning() {
        val tones = CallTones("call")
        tones.play(CallTones.Tone.RINGING)
        repeat(70) { tones.frame() }
        tones.play(CallTones.Tone.BUSY)
        assertTrue(peak(tones.frame()) > 1_000)
    }

    private fun bursts(tone: CallTones.Tone): Int {
        val tones = CallTones("call").apply { play(tone) }
        val loud = List(300) { peak(tones.frame()) > 1_000 }
        return loud.indices.count { loud[it] && (it == 0 || !loud[it - 1]) }
    }

    private fun peak(pcm: ByteArray) = (pcm.indices step 2).maxOf {
        abs(((pcm[it + 1].toInt() shl 8) or (pcm[it].toInt() and 0xff)).toShort().toInt())
    }
}
