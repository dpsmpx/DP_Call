// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

enum class RecordingPresence { UNKNOWN, INACTIVE, ACTIVE, PAUSED }

/** One instance per live authenticated channel/call. No inference about external recorders.
 * A fresh, explicit report is required; silence and unsupported versions are UNKNOWN.
 * Consent messages are a separate future protocol, not implicit in this state. */
class RecordingPresenceTracker(
    private val elapsedMs: () -> Long,
    private val ttlMs: Long = 8_000L
) {
    init { require(ttlMs > 0) }
    private var last: RecordingPresence = RecordingPresence.UNKNOWN
    private var receivedAt: Long? = null

    fun receive(message: String): Boolean {
        val decoded = when (message) {
            PREFIX + "inactive" -> RecordingPresence.INACTIVE
            PREFIX + "active" -> RecordingPresence.ACTIVE
            PREFIX + "paused" -> RecordingPresence.PAUSED
            else -> return false
        }
        last = decoded
        receivedAt = elapsedMs()
        return true
    }

    fun current(): RecordingPresence {
        val at = receivedAt ?: return RecordingPresence.UNKNOWN
        val now = elapsedMs()
        if (now < at || now - at >= ttlMs) reset()
        return last
    }

    fun reset() {
        last = RecordingPresence.UNKNOWN
        receivedAt = null
    }

    companion object {
        const val PREFIX = "rec:v1:"
        fun encode(state: RecordingPresence): String? = when (state) {
            RecordingPresence.INACTIVE -> PREFIX + "inactive"
            RecordingPresence.ACTIVE -> PREFIX + "active"
            RecordingPresence.PAUSED -> PREFIX + "paused"
            RecordingPresence.UNKNOWN -> null
        }
    }
}
