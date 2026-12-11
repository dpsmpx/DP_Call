// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

/** Initial metadata-only filter; no transcript search is implied. */
object ArchiveCatalog {
    private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace('ё','е')
    fun filter(records: List<ArchiveRecording>, query: String): List<ArchiveRecording> {
        val terms = normalize(query).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return records
        return records.filter { row -> normalize(row.displayName).let { name -> terms.all { it in name } } }
    }
}
