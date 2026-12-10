// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** In-memory policy only; Android platform must obtain real system authentication.
 * A successful authentication callback is required to start a session. Clock is monotonic. */
class ArchiveSessionPolicy(
    private val elapsedMs: () -> Long,
    val idleTimeoutMs: Long = 15 * 60 * 1000L
) {
    init { require(idleTimeoutMs > 0) }
    private var lastActivity: Long? = null

    @Synchronized
    fun authenticated() { lastActivity = elapsedMs() }

    @Synchronized
    fun revoke() { lastActivity = null }

    @Synchronized
    fun isAuthorized(): Boolean {
        val last = lastActivity ?: return false
        val now = elapsedMs()
        if (now < last || now - last >= idleTimeoutMs) { revoke(); return false }
        return true
    }

    @Synchronized
    fun touch(): Boolean {
        if (!isAuthorized()) return false
        lastActivity = elapsedMs()
        return true
    }
}
