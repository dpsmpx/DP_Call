// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

/** Main-thread, process-local replay bookkeeping. Preserve legacy independent retention rules. */
internal class CallSignalHistory {
    private val finished = LinkedHashSet<String>()
    private val rejected = HashSet<String>()
    private val handled = HashSet<Int>()

    fun wasFinished(id: String): Boolean = id in finished
    fun wasRejected(id: String): Boolean = id in rejected
    fun wasHandled(key: Int): Boolean = key in handled

    fun finish(id: String) {
        finished.add(id)
        if (finished.size > 200) finished.iterator().let { it.next(); it.remove() }
    }

    fun reject(id: String) {
        // Preserve the existing clear-before-insert threshold (not an LRU).
        if (rejected.size > 200) rejected.clear()
        rejected.add(id)
    }

    fun markHandled(key: Int) { handled.add(key) }
}

/** Same UTF-16 hash as filterNot(Char::isWhitespace).hashCode(), without a temporary string. */
internal fun manualSignalKey(text: String): Int {
    var hash = 0
    for (ch in text) if (!ch.isWhitespace()) hash = 31 * hash + ch.code
    return hash
}
