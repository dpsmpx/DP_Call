// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.file.Path
import java.io.IOException
import javax.crypto.SecretKey

object ArchiveRestoreValidation{
    fun validate(directory:Path,key:SecretKey,guard:()->Unit={}){
        guard()
        val store=EncryptedArchiveStore(directory,key)
        val report=store.diagnoseAsr(true,guard){_,_->}
        if(report.metadataFailures>0||report.audioFailures>0||report.transcriptFailures>0||
            report.intentFailures>0||report.queueState==ArchiveAsrDiagnostic.QueueState.UNAVAILABLE)
            throw IOException("Restored archive integrity check failed")
        store.readTasks(guard)
        store.readSystemHistory(guard)
        store.readPeerHistory(guard)
        store.readContactNotes(guard)
        store.readSavedSearches(guard)
        store.readAnalysisTemplates(guard)
        store.readAudioBookmarks(guard)
        store.readRecordingLabels(guard)
        store.systemCallLinks(guard)
        store.pendingRecordings().validateCompleted(guard)
        guard()
    }
}
