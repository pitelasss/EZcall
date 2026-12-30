package app.ezcall.android

import kotlin.math.PI
import kotlin.math.sin

/**
 * Call progress tones for the receiving phone. Some phones expose no call audio until the other person answers, so
 * the Sender creates the ringing and end tones itself. It never plays ringing before the network reports it.
 */
internal class CallTones(val callId: String) {
    /** [pattern] alternates tone and silence in milliseconds. A tone that doesn't repeat ends in silence. */
    enum class Tone(val pattern: IntArray, val repeats: Boolean = true) {
        SILENCE(intArrayOf(0, 1_000)),
        RINGING(intArrayOf(1_000, 4_000)),
        BUSY(intArrayOf(500, 500)),
        FAILED(intArrayOf(200, 200)),
        ENDED(intArrayOf(200, 150, 200, 150, 200, 150), repeats = false)
    }

    @Volatile var tone = Tone.SILENCE
        private set
    private var playing = Tone.SILENCE
    private var position = 0L

    /** Returns false when this tone already plays. */
    fun play(next: Tone): Boolean {
        if (tone == next) return false
        tone = next
        return true
    }

    /** The next 20 ms of 16-bit mono PCM. Only one thread may call this at a time. */
    @Synchronized
    fun frame(): ByteArray {
        val wanted = tone
        if (wanted != playing) {
            playing = wanted
            position = 0
        }
        val pcm = ByteArray(AudioBridge.FRAME_BYTES)
        for (sample in 0 until AudioBridge.FRAME_SAMPLES) {
            val value = sampleAt(playing, position++)
            pcm[2 * sample] = value.toByte()
            pcm[2 * sample + 1] = (value shr 8).toByte()
        }
        return pcm
    }

    companion object {
        private const val FREQUENCY_HZ = 425
        private const val PEAK = 5_000
        private const val SAMPLES_PER_MS = AudioBridge.SAMPLE_RATE / 1_000
        private const val FADE_SAMPLES = 5 * SAMPLES_PER_MS

        internal fun sampleAt(tone: Tone, position: Long): Int {
            val cycle = tone.pattern.sum().toLong() * SAMPLES_PER_MS
            if (!tone.repeats && position >= cycle) return 0
            var offset = (position % cycle).toInt()
            tone.pattern.forEachIndexed { index, milliseconds ->
                val length = milliseconds * SAMPLES_PER_MS
                if (offset < length) {
                    if (index % 2 != 0) return 0
                    val fade = minOf(1.0, minOf(offset, length - 1 - offset) / FADE_SAMPLES.toDouble())
                    return (PEAK * fade * sin(2 * PI * FREQUENCY_HZ * offset / AudioBridge.SAMPLE_RATE)).toInt()
                }
                offset -= length
            }
            return 0
        }
    }
}
