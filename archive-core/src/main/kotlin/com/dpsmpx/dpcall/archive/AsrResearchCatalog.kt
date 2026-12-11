// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Informational only: server models have no verified Android install manifest. */
object AsrResearchCatalog {
    data class Candidate(val id: String, val approximateSize: String, val license: String)
    val entries = listOf(
        Candidate("vosk-model-ru-0.42","1.8 GB","Apache-2.0"),
        Candidate("vosk-model-ru-0.22","1.5 GB","Apache-2.0"),
        Candidate("vosk-model-ru-0.10","2.5 GB","Apache-2.0")
    )
}
