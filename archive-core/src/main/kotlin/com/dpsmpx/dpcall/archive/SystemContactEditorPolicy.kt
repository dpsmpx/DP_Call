// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** System editor receives only an explicit draft or a user-selected contact URI.
 * No inferred identity, phone-number lookup, account identifier or implicit provider write. */
object SystemContactEditorPolicy {
    data class Draft(val name: String, val number: String)
    fun draft(name: String, raw: String): Draft? {
        if (name.length > 256 || name.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
        val number = DialInput.parse(raw)?.takeIf { it.kind == DialInput.Kind.NUMBER }?.value ?: return null
        return Draft(name.trim(), number)
    }
    private fun id(value: String): Boolean =
        value.length in 1..19 && value.all { it in '0'..'9' } && (value.toLongOrNull() ?: 0L) > 0
    private fun lookup(value: String): Boolean =
        value.length in 1..2048 && value != "." && value != ".." &&
            value.none { it.isISOControl() || it == '/' || it == '\\' || it.isWhitespace() }
    fun contactUri(scheme: String?, authority: String?, segments: List<String>,
                   hasQueryOrFragment: Boolean): Boolean {
        if (scheme != "content" || authority != "com.android.contacts" || hasQueryOrFragment ||
            segments.firstOrNull() != "contacts") return false
        return when (segments.size) {
            2 -> id(segments[1])
            3 -> segments[1] == "lookup" && lookup(segments[2])
            4 -> segments[1] == "lookup" && lookup(segments[2]) && id(segments[3])
            else -> false
        }
    }
}
