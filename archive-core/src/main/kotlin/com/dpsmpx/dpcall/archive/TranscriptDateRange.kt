// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.time.LocalDate
import java.time.ZoneId

/** Inclusive calendar dates. Resolve against the device zone when running the query,
 * so saved searches retain the dates the user selected even after travelling. */
data class TranscriptDateRange(val from: LocalDate? = null, val through: LocalDate? = null) {
    init {
        require(from == null || from.year in 1..9999)
        require(through == null || through.year in 1..9999)
        require(from == null || through == null || from <= through)
    }

    val active: Boolean get() = from != null || through != null

    internal fun windowMs(zone: ZoneId): LongRange? {
        if (!active) return null
        val first = from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
        // Calendar days may be shorter or longer than 24 hours, or even skipped.
        val last = through?.let { it.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1 }
            ?: Long.MAX_VALUE
        return first..last
    }
}
