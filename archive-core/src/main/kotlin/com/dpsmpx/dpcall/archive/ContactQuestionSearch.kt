// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

data class ContactQuestionReport(val result:ArchiveQuestionReport,val peerUnavailable:Boolean)

/** Scope before transcript reads, and again before source navigation.
 * A filename filter can narrow the explicitly associated records, never expand them. */
object ContactQuestionSearch{
    fun search(scope:HistoryContactScope,system:List<SystemCallEntry>,peers:List<PeerHistoryEntry>?,
        links:List<CallRecordingAssociation>,catalog:List<ArchiveRecording>,metadataFailures:Int,
        question:String,fileQuery:String="",read:(UUID)->LocalTranscript?,guard:()->Unit={}):ContactQuestionReport{
        guard()
        require(question.length<=RussianQuestionRetriever.MAX_QUERY)
        val eligible=ContactContextSearch.records(scope,system,peers,links,catalog,guard)
        val result=ArchiveQuestionSearch.search(eligible,metadataFailures,question,fileQuery,read,guard)
        guard()
        return ContactQuestionReport(result,scope.includesPeer&&peers==null)
    }
    fun currentSource(scope:HistoryContactScope,system:List<SystemCallEntry>,peers:List<PeerHistoryEntry>?,
        links:List<CallRecordingAssociation>,catalog:List<ArchiveRecording>,hit:ArchiveQuestionMatch,
        read:(UUID)->LocalTranscript?,guard:()->Unit={}):ArchiveRecording?{
        guard()
        val record=ContactContextSearch.records(scope,system,peers,links,catalog,guard)
            .singleOrNull{it.id==hit.recordingId&&it.displayName==hit.displayName}?:return null
        guard()
        val transcript=read(record.id)?:return null
        guard()
        val valid=QuestionEvidence.matches(transcript,hit.match.evidence)
        guard()
        return record.takeIf{valid}
    }
}
