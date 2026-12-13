// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Independently pinned full-file digest and immutable Git revision.
 * Entries must be reviewed in source control; never accept arbitrary remote manifests or URLs. */
object ScreeningDatasetCatalog {
    data class Entry(val revision: String, val filename: String, val sha256: String, val bytes: Int,
                     val source: String, val license: String, val version: String) {
        init {
            require(revision.matches(Regex("[0-9a-f]{40}")))
            require(filename.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}\\.txt")))
            require(sha256.matches(Regex("[0-9a-f]{64}")))
            require(bytes in 1..ScreeningDataset.MAX_BYTES)
            require(listOf(source, license, version).all { it.isNotBlank() && it.length <= 512 })
        }
        val url: String get() = "https://raw.githubusercontent.com/dpsmpx/DP_Call/$revision/datasets/screening/$filename"
    }

    // Intentionally empty: no reviewed redistribution-safe and sufficiently reliable
    // phone-number dataset is currently approved. See docs/SCREENING_DATASET_SOURCES.md.
    val approved: List<Entry> = emptyList()

    fun verify(entry: Entry, bytes: ByteArray): ScreeningDataset.Snapshot {
        require(bytes.size == entry.bytes)
        require(ScreeningDataset.sha256(bytes) == entry.sha256)
        val snapshot = ScreeningDataset.parse(bytes)
        require(snapshot.metadata.source == entry.source &&
            snapshot.metadata.license == entry.license && snapshot.metadata.version == entry.version)
        return snapshot
    }
}
