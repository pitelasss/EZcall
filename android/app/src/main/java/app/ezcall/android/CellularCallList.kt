package app.ezcall.android

import java.util.concurrent.TimeUnit

/** Calls that Telecom holds right now, by its own call ID. Without the Phone role this is the only way to tell two calls apart. */
internal object CellularCallList {
    private const val ACTIVE = "ACTIVE"
    private const val RINGING = "RINGING"
    private val ended = setOf("DISCONNECTED", "DISCONNECTING", "ABORTED")
    private val entry = Regex("Call id=([^,\\]\\s]+), state=([A-Z_]+)")

    /** Returns null when the list can't be read. */
    fun read(): Map<String, String>? = runCatching {
        val process = ProcessBuilder("/system/bin/dumpsys", "-t", "1", "telecom").redirectErrorStream(true).start()
        try {
            process.inputStream.bufferedReader().useLines(::parse)
        } finally {
            process.destroy()
            process.waitFor(1, TimeUnit.SECONDS)
        }
    }.getOrNull()

    // Only the live list counts. Later sections repeat calls and keep old ones.
    internal fun parse(lines: Sequence<String>): Map<String, String>? {
        val calls = linkedMapOf<String, String>()
        var listing = false
        for (line in lines.map(String::trim)) {
            if (!listing) {
                listing = line == "mCalls:"
                continue
            }
            if (line == "mCallAudioManager:") return calls
            val (id, state) = entry.find(line)?.destructured ?: continue
            if (state !in ended) calls[id] = state
        }
        return null
    }

    fun encode(calls: Map<String, String>?): ByteArray =
        (calls?.entries?.joinToString("\n", prefix = "ok\n") { "${it.key}=${it.value}" } ?: "").toByteArray()

    fun decode(payload: ByteArray): Map<String, String>? {
        val lines = String(payload, Charsets.UTF_8).lines()
        if (lines.first() != "ok") return null
        return lines.drop(1).filter { '=' in it }.associate { it.substringBeforeLast('=') to it.substringAfterLast('=') }
    }

    /** The call in progress while exactly one other call rings. */
    fun activeBehindRing(calls: Map<String, String>?): String? {
        if (calls == null || calls.size != 2 || calls.values.count { it == RINGING } != 1) return null
        return calls.entries.singleOrNull { it.value == ACTIVE }?.key
    }

    /**
     * Phone reports a second ring before Telecom lists that call, so one early read misses it.
     * Reads again until both calls show up.
     */
    fun awaitActiveBehindRing(attempts: Int, read: () -> Map<String, String>?, pause: () -> Unit): String? {
        for (attempt in 0 until attempts) {
            if (attempt > 0) pause()
            activeBehindRing(read())?.let { return it }
        }
        return null
    }

    /** Call states without IDs, for the log. */
    fun describe(calls: Map<String, String>?) = calls?.values?.joinToString("+")?.ifEmpty { "none" } ?: "unreadable"

    /** True when the other call is gone and the original one was never put on hold or replaced. */
    fun onlyOriginal(calls: Map<String, String>?, original: String?) =
        original != null && calls?.size == 1 && calls[original] == ACTIVE
}
