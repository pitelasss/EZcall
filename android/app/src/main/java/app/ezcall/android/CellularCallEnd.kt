package app.ezcall.android

import java.util.concurrent.TimeUnit

/** Why an outgoing call ended before the other person answered. */
internal enum class CellularCallEnd(val wire: Int, val tone: CallTones.Tone?, val message: String?) {
    UNKNOWN(0, CallTones.Tone.ENDED, "The call ended before it was answered."),
    LOCAL(1, null, null),
    BUSY(2, CallTones.Tone.BUSY, "The line is busy."),
    DECLINED(3, CallTones.Tone.ENDED, "The call was declined."),
    FAILED(4, CallTones.Tone.FAILED, "The call could not be connected."),
    ENDED(5, CallTones.Tone.ENDED, "The call ended before it was answered.");

    /** Records from the system dumps. Records already present when the call started belong to earlier calls. */
    internal data class Records(val telecom: List<String> = emptyList(), val registry: List<String> = emptyList()) {
        fun endedSince(before: Records): CellularCallEnd {
            val known = before.telecom.toSet()
            telecom.lastOrNull { it !in known }?.let(::classify)?.takeIf { it != UNKNOWN }?.let { return it }
            // The registry keeps the last cause without a time, so only a changed value describes this call.
            val changed = if (registry.size != before.registry.size) emptyList()
                else registry.filterIndexed { index, line -> line != before.registry[index] }
            val causes = changed.map(::classifyRegistry).filter { it != UNKNOWN }
            return causes.firstOrNull { it != ENDED } ?: causes.firstOrNull() ?: UNKNOWN
        }
    }

    companion object {
        private val code = Regex("Code: \\(([A-Z_]+)\\)")
        private val telephony = Regex("TelephonyCause: (-?\\d+)/(-?\\d+)")
        private val ims = Regex("ImsReasonInfo :: \\{(-?\\d+) : [^,}]*, *(-?\\d+)")
        private val registryFields = listOf("mCallDisconnectCause=", "mCallPreciseDisconnectCause=", "mImsCallDisconnectCause=")

        fun of(wire: Int?) = entries.firstOrNull { it.wire == wire } ?: UNKNOWN

        fun read() = Records(
            dump("telecom") { lines -> lines.filter { "SET_DISCONNECTED" in it && "DisconnectCause [" in it }.toList() },
            dump("telephony.registry") { lines -> lines.filter { line -> registryFields.any(line::startsWith) }.toList() })

        private fun dump(service: String, read: (Sequence<String>) -> List<String>): List<String> = runCatching {
            val process = ProcessBuilder("/system/bin/dumpsys", "-t", "1", service).redirectErrorStream(true).start()
            try {
                process.inputStream.bufferedReader().useLines { lines -> read(lines.map(String::trim)) }
                    .also { process.waitFor(1, TimeUnit.SECONDS) }
            } finally {
                process.destroy()
            }
        }.getOrDefault(emptyList())

        internal fun classify(record: String): CellularCallEnd {
            val telecom = code.find(record)?.groupValues?.get(1)
            if (telecom == "LOCAL" || telecom == "CANCELED") return LOCAL
            if (telecom == "BUSY") return BUSY
            ims.find(record)?.let { fromIms(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
                ?.takeIf { it != UNKNOWN && it != ENDED }?.let { return it }
            telephony.find(record)?.let { match ->
                val precise = fromPrecise(match.groupValues[2].toInt())
                (if (precise != UNKNOWN) precise else fromCause(match.groupValues[1].toInt()))
                    .takeIf { it != UNKNOWN && it != ENDED }?.let { return it }
            }
            return when (telecom) {
                "REJECTED" -> DECLINED
                "ERROR", "RESTRICTED" -> FAILED
                "REMOTE", "MISSED" -> ENDED
                else -> UNKNOWN
            }
        }

        private fun classifyRegistry(line: String): CellularCallEnd {
            val value = line.substringAfter('=').toIntOrNull()
            return when {
                line.startsWith("mCallDisconnectCause=") -> value?.let(::fromCause)
                line.startsWith("mCallPreciseDisconnectCause=") -> value?.let(::fromPrecise)
                else -> ims.find(line)?.let { fromIms(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            } ?: UNKNOWN
        }

        // android.telephony.DisconnectCause
        private fun fromCause(cause: Int) = when (cause) {
            2 -> ENDED
            3, 44 -> LOCAL
            4 -> BUSY
            16 -> DECLINED
            5, in 7..15, in 17..25, 36, 43 -> FAILED
            else -> UNKNOWN
        }

        // android.telephony.PreciseDisconnectCause follows the 3GPP cause numbers.
        private fun fromPrecise(cause: Int) = when (cause) {
            16, 18, 19, 31 -> ENDED
            17 -> BUSY
            21 -> DECLINED
            1, 3, 6, 8, 22, 25, in 27..29, in 34..127 -> FAILED
            else -> UNKNOWN
        }

        // android.telephony.ims.ImsReasonInfo. The extra code can carry the SIP response.
        private fun fromIms(reason: Int, extra: Int) = when {
            reason == 501 || reason == 339 -> LOCAL
            reason == 338 || extra == 486 || extra == 600 -> BUSY
            reason == 361 || extra == 603 -> DECLINED
            reason == 502 || reason == 510 -> ENDED
            reason in 321..362 -> FAILED
            else -> UNKNOWN
        }
    }
}
