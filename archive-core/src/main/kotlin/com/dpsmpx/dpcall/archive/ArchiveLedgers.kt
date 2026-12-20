// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.PrivateTaskCodec
import com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/** Sidecar codecs and ledger transactions. Only called under the enclosing
 * EncryptedArchiveStore monitor; do not expose this to UI or other stores. */
internal class ArchiveLedgers(private val root:Path,private val io:EncryptedSidecar){
    private val taskContext="dp-call-archive-v1:private-tasks".toByteArray(Charsets.UTF_8)
    private val linksContext="dp-call-archive-v1:system-call-recording-links".toByteArray(Charsets.UTF_8)
    private val historyContext="dp-call-archive-v1:system-call-history".toByteArray(Charsets.UTF_8)
    private val peerHistoryContext="dp-call-archive-v1:peer-history".toByteArray(Charsets.UTF_8)

    private val notesContext="dp-call-archive-v1:private-contact-notes".toByteArray(Charsets.UTF_8)
    fun readContactNotes(guard:()->Unit):List<PrivateContactNote>{
        guard()
        val file=root.resolve("contact-notes.enc")
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>PrivateContactNotesCodec.MAX_BYTES.toLong()+1024*1024)throw IOException("Invalid contact notes file")
        return io.read(file,notesContext,PrivateContactNotesCodec.MAX_BYTES,guard){
            PrivateContactNotesCodec.read(it,guard)
        }
    }
    fun updateContactNote(key:PrivateContactNoteKey,expected:PrivateContactNote?,text:String?,guard:()->Unit):List<PrivateContactNote>{
        val current=readContactNotes(guard)
        val next=PrivateContactNotes.update(current,key,expected,text,guard)
        if(next==current)return current
        io.write(root.resolve("contact-notes.enc"),".contact-notes-",notesContext,PrivateContactNotesCodec.MAX_BYTES,guard){
            PrivateContactNotesCodec.write(next,it,guard)
        }
        return next
    }

    private val searchesContext = "dp-call-archive-v1:saved-searches".toByteArray(Charsets.UTF_8)
    private val searchesFile = root.resolve("saved-searches.enc")

    fun readSavedSearches(guard: () -> Unit): List<SavedSearch> {
        guard()
        if (Files.notExists(searchesFile, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        if (!Files.isRegularFile(searchesFile, LinkOption.NOFOLLOW_LINKS) ||
            Files.size(searchesFile) > SavedSearchCodec.MAX_BYTES + 1024L * 1024)
            throw IOException("Invalid saved searches file")
        return io.read(searchesFile, searchesContext, SavedSearchCodec.MAX_BYTES, guard) {
            SavedSearchCodec.read(it, guard)
        }
    }

    fun updateSavedSearches(add: ArchiveSearchInput?, remove: SavedSearch?, guard: () -> Unit): List<SavedSearch> {
        val next = SavedSearches.update(readSavedSearches(guard), add, remove, guard)
        io.write(searchesFile, ".saved-searches-", searchesContext, SavedSearchCodec.MAX_BYTES, guard) {
            SavedSearchCodec.write(next, it, guard)
        }
        return next
    }

    private val templatesContext="dp-call-archive-v1:analysis-templates".toByteArray(Charsets.UTF_8)
    fun readAnalysisTemplates(guard:()->Unit):List<SavedAnalysisTemplate>{
        guard()
        val file=root.resolve("analysis-templates.enc")
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>SavedAnalysisTemplatesCodec.MAX_BYTES.toLong()+1024*1024)throw IOException("Invalid analysis templates file")
        return io.read(file,templatesContext,SavedAnalysisTemplatesCodec.MAX_BYTES,guard){
            SavedAnalysisTemplatesCodec.read(it,guard)
        }
    }
    fun updateAnalysisTemplate(expected:SavedAnalysisTemplate?,draft:AnalysisTemplateDraft?,guard:()->Unit):List<SavedAnalysisTemplate>{
        val current=readAnalysisTemplates(guard)
        val next=SavedAnalysisTemplates.update(current,expected,draft,guard)
        if(next==current)return current
        io.write(root.resolve("analysis-templates.enc"),".analysis-templates-",templatesContext,SavedAnalysisTemplatesCodec.MAX_BYTES,guard){
            SavedAnalysisTemplatesCodec.write(next,it,guard)
        }
        return next
    }

    private val bookmarksContext="dp-call-archive-v1:audio-bookmarks".toByteArray(Charsets.UTF_8)
    fun readAudioBookmarks(guard:()->Unit):List<AudioBookmark>{
        guard()
        val file=root.resolve("audio-bookmarks.enc")
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>AudioBookmarkCodec.MAX_BYTES.toLong()+1024*1024)throw IOException("Invalid bookmarks file")
        return io.read(file,bookmarksContext,AudioBookmarkCodec.MAX_BYTES,guard){AudioBookmarkCodec.read(it,guard)}
    }
    fun updateAudioBookmark(record:ArchiveRecording,expected:AudioBookmark?,draft:AudioBookmarkDraft?,guard:()->Unit):List<AudioBookmark>{
        val current=readAudioBookmarks(guard)
        val next=AudioBookmarks.update(current,record,expected,draft,guard)
        if(next==current)return current
        io.write(root.resolve("audio-bookmarks.enc"),".audio-bookmarks-",bookmarksContext,AudioBookmarkCodec.MAX_BYTES,guard){
            AudioBookmarkCodec.write(next,it,guard)
        }
        return next
    }

    private val recordingLabelsContext="dp-call-archive-v1:recording-labels".toByteArray(Charsets.UTF_8)
    fun readRecordingLabels(guard:()->Unit):List<RecordingLabel>{
        guard()
        val file=root.resolve("recording-labels.enc")
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>RecordingLabelCodec.MAX_BYTES.toLong()+1024*1024)throw IOException("Invalid recording labels")
        return io.read(file,recordingLabelsContext,RecordingLabelCodec.MAX_BYTES,guard){RecordingLabelCodec.read(it,guard)}
    }
    fun updateRecordingLabel(record:ArchiveRecording,expected:RecordingLabel?,draft:RecordingLabelDraft?,guard:()->Unit):RecordingLabel?{
        val current=readRecordingLabels(guard)
        val next=RecordingLabels.update(current,record,expected,draft,guard)
        if(next!=current)io.write(root.resolve("recording-labels.enc"),".recording-labels-",recordingLabelsContext,RecordingLabelCodec.MAX_BYTES,guard){
            RecordingLabelCodec.write(next,it,guard)
        }
        return RecordingLabels.forRecord(next,record,guard)
    }

    fun readTasks(guard:()->Unit):PrivateTaskLedger{
        guard()
        val file=root.resolve("tasks.enc")
        if(Files.notExists(file))return PrivateTaskLedger()
        return io.read(file,taskContext,PrivateTaskCodec.MAX_BYTES,guard){
            PrivateTaskCodec.read(it).also{guard()}
        }
    }
    fun updateTasks(guard:()->Unit,change:(PrivateTaskLedger)->PrivateTaskLedger):PrivateTaskLedger{
        guard()
        val next=change(readTasks(guard))
        io.write(root.resolve("tasks.enc"),".tasks-",taskContext,PrivateTaskCodec.MAX_BYTES,guard){
            PrivateTaskCodec.write(next,it)
            guard()
        }
        return next
    }

    fun readPeerHistory(guard:()->Unit):List<PeerHistoryEntry>{
        guard()
        val file=root.resolve("peer-history.enc")
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>ArchivedPeerHistoryCodec.MAX_BYTES.toLong()+1024*1024)throw IOException("Invalid peer history file")
        return io.read(file,peerHistoryContext,ArchivedPeerHistoryCodec.MAX_BYTES,guard){
            ArchivedPeerHistoryCodec.read(it,guard)
        }
    }
    fun savePeerHistory(recent:List<PeerHistoryEntry>,guard:()->Unit):List<PeerHistoryEntry>{
        val old=readPeerHistory(guard)
        val next=ArchivedPeerHistory.merge(old,recent,guard)
        if(next==old)return old
        return writePeerHistory(next,guard)
    }
    fun removePeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>,guard:()->Unit):List<PeerHistoryEntry>{
        val current=readPeerHistory(guard)
        val next=PeerHistoryRetention.remove(current,expected,indices,guard)
        return writePeerHistory(next,guard)
    }
    private fun writePeerHistory(next:List<PeerHistoryEntry>,guard:()->Unit):List<PeerHistoryEntry>{
        guard()
        io.write(root.resolve("peer-history.enc"),".peer-history-",peerHistoryContext,ArchivedPeerHistoryCodec.MAX_BYTES,guard){
            ArchivedPeerHistoryCodec.write(next,it,guard)
        }
        return next
    }

    fun readSystemHistory(guard:()->Unit):List<SystemCallEntry>{
        guard()
        val file=root.resolve("system-call-history.enc")
        if(Files.notExists(file))return emptyList()
        return io.read(file,historyContext,SystemCallHistoryCodec.MAX_BYTES,guard){
            SystemCallHistoryCodec.read(it,guard)
        }
    }
    fun importSystemHistory(rows:List<SystemCallEntry>,guard:()->Unit):SystemCallHistoryMerge{
        val next=SystemCallHistory.merge(readSystemHistory(guard),rows,guard)
        if(next.added==0)return next
        io.write(root.resolve("system-call-history.enc"),".history-",historyContext,SystemCallHistoryCodec.MAX_BYTES,guard){
            SystemCallHistoryCodec.write(next.entries,it,guard)
        }
        return next
    }

    /** Null denotes missing file. Catalog/call referential integrity remains
     * checked by EncryptedArchiveStore under its original monitor. */
    fun readSystemCallLinks(guard:()->Unit):List<CallRecordingAssociation>?{
        guard()
        val file=root.resolve("system-call-links.enc")
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return null
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>CallRecordingAssociationCodec.MAX_ENCRYPTED_BYTES)
            throw IOException("Invalid call link ledger")
        return io.read(file,linksContext,CallRecordingAssociationCodec.MAX_BYTES,guard){
            CallRecordingAssociationCodec.read(it,guard)
        }
    }
    fun writeSystemCallLinks(rows:List<CallRecordingAssociation>,guard:()->Unit){
        io.write(root.resolve("system-call-links.enc"),".links-",linksContext,CallRecordingAssociationCodec.MAX_BYTES,guard){
            CallRecordingAssociationCodec.write(rows,it,guard)
            guard()
        }
    }
}
