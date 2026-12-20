// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException

data class ContactContextExcerpt(val recordingId:UUID,val displayName:String,val note:ConversationNote)
data class ContactContextReport(val excerpts:List<ContactContextExcerpt>,val eligibleRecords:Int,
    val visitedRecords:Int,val searchedRecords:Int,val missingTranscripts:Int,val transcriptFailures:Int,
    val metadataFailures:Int,val peerUnavailable:Boolean,val limited:Boolean)

/** Only current explicit system links and authenticated P2P journal ownership.
 * Never infer a contact from filenames, timestamps, transcript words or names. */
object ContactContextSearch{
    const val MAX_RECORDS=8
    private val caps=linkedMapOf(NoteKind.KEYWORD to 2,NoteKind.SUMMARY to 2,NoteKind.DECISION to 1,
        NoteKind.PROMISE to 1,NoteKind.REQUEST to 1,NoteKind.QUESTION to 1,NoteKind.OPEN_QUESTION to 1,
        NoteKind.PERSON to 1,NoteKind.ORGANIZATION to 1)
    val MAX_EXCERPTS_PER_RECORD=caps.values.sum()

    fun records(scope:HistoryContactScope,system:List<SystemCallEntry>,peers:List<PeerHistoryEntry>?,
        links:List<CallRecordingAssociation>,catalog:List<ArchiveRecording>,guard:()->Unit={}):List<ArchiveRecording>{
        guard()
        require(system.size<=SystemCallHistory.MAX_ENTRIES&&links.size<=CallRecordingAssociations.MAX_LINKS)
        val uniqueRecords=catalog.groupBy{it.id}.values.mapNotNull{it.singleOrNull()}
        val byId=uniqueRecords.associateBy{it.id}
        val calls=system.groupBy(SystemCallHistory::key).values.mapNotNull{it.singleOrNull()}
            .filter(scope::matchesSystem).associateBy(SystemCallHistory::key)
        val timestamps=HashMap<UUID,Long>()
        for(link in links.groupBy{it.recordingId}.values.mapNotNull{it.singleOrNull()}){
            guard()
            val call=calls[link.callKey]?:continue
            val record=byId[link.recordingId]?:continue
            if(record.p2pOrigin==null)timestamps[record.id]=call.startedAtMs
        }
        if(scope.includesPeer&&peers!=null){
            require(peers.size<=ArchivedPeerHistory.MAX_VIEW)
            // Ownership must be checked across ALL peers before applying the contact scope.
            val index=PeerRecordingIndex(peers,catalog)
            for(peer in peers){
                guard()
                if(!scope.matchesPeer(peer))continue
                for(record in index.recordings(peer)){
                    if(byId[record.id]!=record)continue
                    timestamps[record.id]=maxOf(timestamps[record.id]?:0L,peer.startedAtMs)
                }
            }
        }
        guard()
        return timestamps.keys.map{byId.getValue(it)}
            .sortedWith(compareByDescending<ArchiveRecording>{timestamps.getValue(it.id)}.thenBy{it.id})
    }

    fun search(scope:HistoryContactScope,system:List<SystemCallEntry>,peers:List<PeerHistoryEntry>?,
        links:List<CallRecordingAssociation>,catalog:List<ArchiveRecording>,metadataFailures:Int,
        read:(UUID)->LocalTranscript?,guard:()->Unit={}):ContactContextReport{
        require(metadataFailures>=0)
        val eligible=records(scope,system,peers,links,catalog,guard)
        val excerpts=ArrayList<ContactContextExcerpt>()
        var visited=0;var searched=0;var missing=0;var failed=0
        var limited=eligible.size>MAX_RECORDS
        for(record in eligible.take(MAX_RECORDS)){
            guard();visited++
            val transcript=try{read(record.id)}
            catch(e:CancellationException){throw e}
            catch(e:SecurityException){throw e}
            catch(_:Exception){guard();failed++;continue}
            guard()
            if(transcript==null){missing++;continue}
            val report=RussianConversationNotes.analyze(record.id,transcript,guard)
            searched++
            limited=limited||report.limited||report.skippedLong>0
            for((kind,cap) in caps){
                val selected=report.notes.filter{it.kind==kind}
                if(selected.size>cap)limited=true
                for(note in selected.take(cap)){
                    guard()
                    require(QuestionEvidence.matches(transcript,note.evidence)){"Source changed"}
                    excerpts.add(ContactContextExcerpt(record.id,record.displayName,note))
                }
            }
        }
        guard()
        return ContactContextReport(excerpts.toList(),eligible.size,visited,searched,missing,failed,
            metadataFailures,scope.includesPeer&&peers==null,limited)
    }
}
