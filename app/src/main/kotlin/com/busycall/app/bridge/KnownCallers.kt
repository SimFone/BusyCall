package com.busycall.app.bridge

/** One call from the log, as [KnownCallers] needs it. */
data class PastCall(val peerUri: String, val outgoing: Boolean, val startMillis: Long?, val stopMillis: Long)

/**
 * Callers who ring although they aren't in contacts: numbers you've called, and numbers you
 * talked to lately. The ideas are SpamBlocker's "Dialed" and "Answered" (github.com/aj3423/SpamBlocker).
 * Pure and unit-tested; the call log feeds it, so deleting a call forgets it.
 */
object KnownCallers {

    /** A shorter answered call may be a robocall you hung up on. */
    const val TALKED_MS = 15_000L
    const val TALKED_WITHIN_MS = 7 * 24 * 3_600_000L

    fun knows(key: String, log: List<PastCall>, now: Long): Boolean =
        key.isNotEmpty() && log.any { counts(it, now) && CallFilter.keyOf(it.peerUri) == key }

    private fun counts(call: PastCall, now: Long): Boolean {
        if (call.outgoing) return true
        val start = call.startMillis ?: return false
        return call.stopMillis - start >= TALKED_MS && now - call.stopMillis <= TALKED_WITHIN_MS
    }
}
