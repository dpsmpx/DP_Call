// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.crypto.SecretKey

/** Single-process MVP store. Caller supplies a private root, a dedicated AES key and
 * the platform authorization boundary. Do not expose this class directly to UI/IPC.
 * Metadata and payload are independently authenticated, and published together by
 * atomic directory rename. No original file is modified. */
class EncryptedArchiveStore(
    private val root: Path,
    private val key: SecretKey,
    private val clock: () -> Long = System::currentTimeMillis
) : ArchiveStore {
    // In-memory index lives only for an authorized store instance. Disk remains the source of truth.
    private var catalog: MutableMap<UUID, ArchiveRecording>? = null
    private var byDigest: MutableMap<String, ArchiveRecording>? = null
    private val knownSizes=HashSet<Long>()
    private var sortedCatalog:List<ArchiveRecording>?=null
    private val sidecar=EncryptedSidecar(key)
    private val ledgers=ArchiveLedgers(root,sidecar)
    init { Files.createDirectories(root) }

    private fun ensureIndex(guard:()->Unit={}) {
        if (catalog != null) return
        val rows = loadCatalog(guard)
        val digests=HashMap<String,ArchiveRecording>()
        val records=LinkedHashMap<UUID,ArchiveRecording>()
        val sizes=HashSet<Long>()
        for(row in rows){
            guard()
            digests[row.sha256]=row
            records[row.id]=row
            sizes.add(row.byteCount)
        }
        guard()
        byDigest=digests
        catalog=records
        knownSizes.addAll(sizes)
    }

    internal fun pendingRecordings()=PendingRecordings(root.resolve(".p2p-recordings"),key)
    internal fun storageUsage(guard:()->Unit)=ArchiveStorageScanner.scan(root,guard)

    private fun context(id: UUID, purpose: String) = ("dp-call-archive-v1:" + id + ":" + purpose).toByteArray(Charsets.UTF_8)
    private fun path(id: UUID) = root.resolve(id.toString())

    @Synchronized
    override fun import(source: AudioSource): ImportResult = importChecked(source) {}

    @Synchronized
    internal fun importChecked(source: AudioSource, guard: () -> Unit): ImportResult =
        importCheckedWithAsr(source,null,guard)

    @Synchronized
    internal fun importCheckedWithAsr(source:AudioSource,modelHash:String?,guard:()->Unit,origin:P2pRecordingOrigin?=null):ImportResult{
        guard()
        ImportPolicy.rejection(source.displayName)?.let { return ImportResult.Rejected(it) }
        require(modelHash==null||modelHash.matches(Regex("[0-9a-f]{64}")))
        ensureIndex(guard)
        // Size is an optimization hint ONLY. A duplicate requires full content SHA-256 and length.
        if(source.sizeHint in knownSizes){
            val digest=source.open().use{AuthenticatedChunks.hash(it,guard)}
            guard()
            byDigest!![digest.sha256]?.takeIf{it.byteCount==digest.size}?.let{return ImportResult.Duplicate(it)}
            if(digest.size==0L)return ImportResult.Rejected(ImportResult.Reason.EMPTY)
        }
        val id = UUID.randomUUID()
        val staging = Files.createTempDirectory(root, ".stage-")
        try {
            val digest = source.open().use { input ->
                FileOutputStream(staging.resolve("audio.enc").toFile()).use { output ->
                    AuthenticatedChunks.encrypt(input, output, key, context(id, "audio")).also { output.fd.sync() }
                }
            }
            if (digest.size == 0L) return ImportResult.Rejected(ImportResult.Reason.EMPTY)
            guard()
            ensureIndex(guard)
            byDigest!![digest.sha256]?.takeIf { it.byteCount == digest.size }?.let {
                return ImportResult.Duplicate(it)
            }
            val record = ArchiveRecording(id, source.displayName, digest.size, digest.sha256, clock(), source.modifiedAtMs,origin)
            val metadata = ByteArrayOutputStream().also { bytes ->
                DataOutputStream(bytes).use { out ->
                    out.writeInt(if(origin==null)1 else 2)
                    out.writeUTF(record.displayName)
                    out.writeLong(record.byteCount)
                    out.writeUTF(record.sha256)
                    out.writeLong(record.importedAtMs)
                    out.writeBoolean(record.sourceModifiedAtMs != null)
                    record.sourceModifiedAtMs?.let(out::writeLong)
                    if(origin!=null){out.writeLong(origin.journalId.mostSignificantBits);out.writeLong(origin.journalId.leastSignificantBits);out.writeUTF(origin.direction.name)}
                }
            }.toByteArray()
            try {
                FileOutputStream(staging.resolve("meta.enc").toFile()).use { out ->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(metadata), out, key, context(id, "metadata"))
                    out.fd.sync()
                }
            } finally { metadata.fill(0) }
            // Publish the encrypted ASR intent together with the audio and metadata.
            if(modelHash!=null){
                val bytes=modelHash.toByteArray(Charsets.US_ASCII)
                try{
                    FileOutputStream(staging.resolve("asr-intent.enc").toFile()).use{out->
                        AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,context(id,"asr-intent:"+record.sha256))
                        out.fd.sync()
                    }
                }finally{bytes.fill(0)}
            }
            // No non-atomic fallback: failed commit leaves no visible partial record.
            guard()
            Files.move(staging, path(id), StandardCopyOption.ATOMIC_MOVE)
            catalog!![id] = record
            sortedCatalog=null
            byDigest!![record.sha256] = record
            knownSizes.add(record.byteCount)
            return ImportResult.Added(record)
        } finally {
            if (Files.exists(staging)) {
                Files.deleteIfExists(staging.resolve("audio.enc"))
                Files.deleteIfExists(staging.resolve("meta.enc"))
                Files.deleteIfExists(staging.resolve("asr-intent.enc"))
                Files.deleteIfExists(staging)
            }
        }
    }

    @Synchronized
    override fun list(): List<ArchiveRecording> = listGuarded{}

    @Synchronized
    internal fun listGuarded(guard:()->Unit):List<ArchiveRecording>{
        guard()
        ensureIndex(guard)
        val snapshot=sortedCatalog?:java.util.Collections.unmodifiableList(
            catalog!!.values.sortedWith(compareByDescending<ArchiveRecording>{it.importedAtMs}.thenBy{it.id})
        ).also{sortedCatalog=it}
        guard()
        return snapshot
    }

    /** Read-only fallback: never publish an incomplete dedup index. */
    @Synchronized
    internal fun inspectCatalog(guard:()->Unit):CatalogInspection{
        guard()
        try{return CatalogInspection(listGuarded(guard),0)}
        catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){guard()}
        val valid=ArrayList<ArchiveRecording>()
        var failures=0
        Files.newDirectoryStream(root).use{dirs->
            for(dir in dirs){
                guard()
                val name=dir.fileName.toString()
                val id=runCatching{UUID.fromString(name)}.getOrNull()?:continue
                if(id.toString()!=name)continue
                try{valid.add(readMetadata(id))}
                catch(e:java.util.concurrent.CancellationException){throw e}
                catch(e:SecurityException){throw e}
                catch(_:Exception){guard();failures++}
            }
        }
        guard()
        if(failures>0&&valid.isEmpty())throw IOException("No authenticated catalog records")
        return CatalogInspection(java.util.Collections.unmodifiableList(
            valid.sortedWith(compareByDescending<ArchiveRecording>{it.importedAtMs}.thenBy{it.id})
        ),failures)
    }

    private fun loadCatalog(guard:()->Unit): List<ArchiveRecording> = Files.newDirectoryStream(root).use { dirs ->
        dirs.mapNotNull { dir ->
            guard()
            val id = runCatching { UUID.fromString(dir.fileName.toString()) }.getOrNull()
                ?: return@mapNotNull null
            if (id.toString() != dir.fileName.toString()) return@mapNotNull null
            readMetadata(id)
        }
    }

    private fun readMetadata(id: UUID): ArchiveRecording {
        val bytes = ByteArrayOutputStream()
        Files.newInputStream(path(id).resolve("meta.enc")).use {
            AuthenticatedChunks.decrypt(it, bytes, key, context(id, "metadata"), 8192)
        }
        val clear = bytes.toByteArray()
        try {
            return DataInputStream(ByteArrayInputStream(clear)).use { data ->
                val version=data.readInt()
                if(version !in 1..2)throw IOException("Unsupported metadata version")
                val name = data.readUTF()
                val count = data.readLong()
                val hash = data.readUTF()
                val imported = data.readLong()
                val modified = if (data.readBoolean()) data.readLong() else null
                val origin=if(version==2){
                    val journal=UUID(data.readLong(),data.readLong())
                    val direction=try{PcmDirection.valueOf(data.readUTF())}catch(_:IllegalArgumentException){throw IOException("Invalid PCM origin")}
                    P2pRecordingOrigin(journal,direction)
                }else null
                if (ImportPolicy.rejection(name) != null || count <= 0 ||
                    !hash.matches(Regex("[0-9a-f]{64}")) || data.read() != -1)
                    throw IOException("Invalid metadata")
                ArchiveRecording(id, name, count, hash, imported, modified,origin)
            }
        } finally { clear.fill(0) }
    }

    @Synchronized
    internal fun openAudio(id: UUID, guard: () -> Unit): SeekableAudio {
        guard()
        val record = readMetadata(id)
        return ChunkAudioReader(path(id).resolve("audio.enc"), key, context(id, "audio"), record.byteCount, guard)
    }

    /** Transcript is bound to the recording id and authenticated audio hash. */
    @Synchronized
    internal fun saveTranscript(id: UUID, transcript: LocalTranscript, guard: () -> Unit) =
        saveVersions(id, TranscriptVersions(transcript), guard)

    @Synchronized
    internal fun saveVersions(id: UUID, versions: TranscriptVersions, guard: () -> Unit) {
        guard()
        val record=readMetadata(id)
        sidecar.write(path(id).resolve("transcript.enc"),".transcript-",context(id,"transcript:"+record.sha256),
            TranscriptCodec.MAX_BYTES,guard){
            TranscriptCodec.writeVersions(versions, it, guard)
            guard()
        }
    }

    @Synchronized
    internal fun readTranscript(id: UUID, guard: () -> Unit): LocalTranscript? =
        readVersions(id, guard)?.active

    @Synchronized
    internal fun readVersions(id: UUID, guard: () -> Unit): TranscriptVersions? {
        guard()
        val record=readMetadata(id)
        val file=path(id).resolve("transcript.enc")
        if(Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))return null
        if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw IOException("Invalid transcript file")
        return sidecar.read(file,context(id,"transcript:"+record.sha256),TranscriptCodec.MAX_BYTES,guard){
            TranscriptCodec.readVersions(it, guard).also{guard()}
        }
    }

    private val queueContext="dp-call-archive-v1:asr-queue".toByteArray(Charsets.UTF_8)
    @Synchronized
    internal fun saveAsrQueue(queue:PendingAsrQueue,guard:()->Unit){
        guard()
        sidecar.write(root.resolve("asr-queue.enc"),".queue-",queueContext,PendingQueueCodec.MAX_BYTES.toInt(),guard){
            PendingQueueCodec.write(queue,it)
        }
    }
    @Synchronized
    internal fun pendingAsrQueue(guard:()->Unit):PendingAsrQueue?{
        guard()
        val file=root.resolve("asr-queue.enc")
        if(Files.notExists(file))return null
        return sidecar.read(file,queueContext,PendingQueueCodec.MAX_BYTES.toInt(),guard){
            PendingQueueCodec.read(it).also{guard()}
        }
    }
    @Synchronized
    internal fun clearAsrQueue(guard: () -> Unit) {
        guard()
        // A crash between queue commit and marker cleanup must not resurrect cleared work.
        pendingAsrQueue(guard)?.ids?.forEach{id->
            guard()
            Files.deleteIfExists(path(id).resolve("asr-intent.enc"))
        }
        guard()
        Files.deleteIfExists(root.resolve("asr-queue.enc"))
    }

    /** Recover only explicit durable import intents, never infer consent from existing audio.
     * Save queue before deleting markers: interruption is replay-safe. */
    @Synchronized
    internal fun recoverImportAsr(policy:AutoAsrPolicy,hash:String,guard:()->Unit):AutoAsrPolicy.Decision{
        guard()
        val current=pendingAsrQueue(guard)
        if(policy.mode==AutoAsrPolicy.Mode.MANUAL)return AutoAsrPolicy.Decision(current)
        require(hash.matches(Regex("[0-9a-f]{64}")))
        ensureIndex(guard)
        val enrolled=current?.takeIf{it.modelHash==hash}?.ids.orEmpty().toHashSet()
        val accepted=ArrayList<UUID>()
        val already=ArrayList<UUID>()
        val capacity=if(current==null)PendingAsrQueue.MAX_RECORDS
            else if(current.automatic&&current.modelHash==hash)PendingAsrQueue.MAX_RECORDS-current.ids.size else 0
        var deferred=false
        for(record in listGuarded(guard)){
            guard()
            val actual=readImportIntent(record,guard)?:continue
            if(actual!=hash){deferred=true;continue}
            if(record.id in enrolled){already.add(record.id);continue}
            if(accepted.size<capacity)accepted.add(record.id) else deferred=true
        }
        val decision=AutoAsrPolicy.enqueue(policy,current,hash,accepted)
        val next=decision.queue
        if(next!=null&&next!=current)saveAsrQueue(next,guard)
        for(id in already+accepted){guard();Files.deleteIfExists(path(id).resolve("asr-intent.enc"))}
        return AutoAsrPolicy.Decision(next,deferred||decision.deferred)
    }

    private fun readImportIntent(record:ArchiveRecording,guard:()->Unit):String?{
        guard()
        val marker=path(record.id).resolve("asr-intent.enc")
        if(Files.notExists(marker,java.nio.file.LinkOption.NOFOLLOW_LINKS))return null
        if(!Files.isRegularFile(marker,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw IOException("Invalid ASR intent file")
        val clear=BoundedBytes(64)
        val actual=try{
            Files.newInputStream(marker).use{
                AuthenticatedChunks.decrypt(it,clear,key,context(record.id,"asr-intent:"+record.sha256),64)
            }
            guard()
            val bytes=clear.toByteArray()
            try{String(bytes,Charsets.US_ASCII)}finally{bytes.fill(0)}
        }finally{clear.wipe()}
        if(!actual.matches(Regex("[0-9a-f]{64}")))throw IOException("Invalid ASR import intent")
        return actual
    }

    /** Read-only diagnostic of committed records. Full audio pass is explicit and bounded in memory. */
    @Synchronized
    internal fun diagnoseAsr(fullAudio:Boolean,guard:()->Unit,progress:(Int,Int)->Unit):ArchiveAsrDiagnostic{
        guard()
        val inspection=inspectCatalog(guard)
        val rows=inspection.records
        var audioOk=0;var audioFailed=0;var transcripts=0;var transcriptFailed=0
        var intents=0;var intentFailed=0
        fun probe(action:()->Unit):Boolean{
            guard()
            return try{action();guard();true}
            catch(e:java.util.concurrent.CancellationException){throw e}
            catch(e:SecurityException){throw e}
            catch(_:Exception){guard();false}
        }
        val sink=object:OutputStream(){
            override fun write(b:Int){guard()}
            override fun write(b:ByteArray,off:Int,len:Int){guard()}
        }
        for((i,record) in rows.withIndex()){
            guard()
            if(fullAudio){
                if(probe{copyVerified(record.id,sink)})audioOk++ else audioFailed++
            }
            if(!probe{if(readTranscript(record.id,guard)!=null)transcripts++})transcriptFailed++
            if(!probe{if(readImportIntent(record,guard)!=null)intents++})intentFailed++
            if((i+1)%32==0||i+1==rows.size)progress(i+1,rows.size)
        }
        var queueState=ArchiveAsrDiagnostic.QueueState.ABSENT
        if(!probe{if(pendingAsrQueue(guard)!=null)queueState=ArchiveAsrDiagnostic.QueueState.VALID})
            queueState=ArchiveAsrDiagnostic.QueueState.UNAVAILABLE
        guard()
        return ArchiveAsrDiagnostic(rows.size,audioOk,audioFailed,transcripts,transcriptFailed,intents,intentFailed,queueState,fullAudio,inspection.metadataFailures)
    }

    /** Explicitly preserve an unreadable active queue as a separate encrypted file.
     * Valid queues are never moved. No audio, transcript or intent is changed. */
    @Synchronized
    internal fun quarantineUnavailableQueue(guard:()->Unit):Boolean{
        guard()
        val file=root.resolve("asr-queue.enc")
        if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))return false
        try{
            pendingAsrQueue(guard)
            return false
        }catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){guard()}
        val destination=root.resolve("asr-queue-quarantine-"+UUID.randomUUID()+".enc")
        guard()
        Files.move(file,destination,StandardCopyOption.ATOMIC_MOVE)
        return true
    }

    @Synchronized
    internal fun readTasks(guard:()->Unit)=ledgers.readTasks(guard)

    @Synchronized
    internal fun updateTasks(guard:()->Unit,
        change:(com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger)->com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger
    )=ledgers.updateTasks(guard,change)

    @Synchronized
    internal fun readRecordingLabels(guard:()->Unit)=ledgers.readRecordingLabels(guard)

    @Synchronized
    internal fun updateRecordingLabel(record:ArchiveRecording,expected:RecordingLabel?,draft:RecordingLabelDraft?,guard:()->Unit):RecordingLabel?{
        require(inspectCatalog(guard).records.singleOrNull{it.id==record.id}==record)
        return ledgers.updateRecordingLabel(record,expected,draft,guard)
    }

    @Synchronized
    internal fun readAudioBookmarks(guard:()->Unit)=ledgers.readAudioBookmarks(guard)

    @Synchronized
    internal fun updateAudioBookmark(record:ArchiveRecording,expected:AudioBookmark?,draft:AudioBookmarkDraft?,guard:()->Unit):List<AudioBookmark>{
        require(inspectCatalog(guard).records.singleOrNull{it.id==record.id}==record)
        return ledgers.updateAudioBookmark(record,expected,draft,guard)
    }

    @Synchronized
    internal fun readSavedSearches(guard: () -> Unit) = ledgers.readSavedSearches(guard)

    @Synchronized
    internal fun updateSavedSearches(add: ArchiveSearchInput?, remove: SavedSearch?, guard: () -> Unit) =
        ledgers.updateSavedSearches(add, remove, guard)

    @Synchronized
    internal fun readAnalysisTemplates(guard:()->Unit)=ledgers.readAnalysisTemplates(guard)

    @Synchronized
    internal fun updateAnalysisTemplate(expected:SavedAnalysisTemplate?,draft:AnalysisTemplateDraft?,guard:()->Unit)=
        ledgers.updateAnalysisTemplate(expected,draft,guard)

    @Synchronized
    internal fun readContactNotes(guard:()->Unit)=ledgers.readContactNotes(guard)

    @Synchronized
    internal fun updateContactNote(key:PrivateContactNoteKey,expected:PrivateContactNote?,text:String?,guard:()->Unit)=
        ledgers.updateContactNote(key,expected,text,guard)

    @Synchronized
    internal fun readPeerHistory(guard:()->Unit)=ledgers.readPeerHistory(guard)

    @Synchronized
    internal fun savePeerHistory(recent:List<PeerHistoryEntry>,guard:()->Unit)=ledgers.savePeerHistory(recent,guard)

    @Synchronized
    internal fun removePeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>,guard:()->Unit)=
        ledgers.removePeerHistory(expected,indices,guard)

    @Synchronized
    internal fun readSystemHistory(guard:()->Unit)=ledgers.readSystemHistory(guard)

    @Synchronized
    internal fun systemCallLinks(guard:()->Unit):List<CallRecordingAssociation>{
        val links=ledgers.readSystemCallLinks(guard)?:return emptyList()
        val calls=readSystemHistory(guard).mapTo(HashSet()){SystemCallHistory.key(it)}
        ensureIndex()
        if(links.any{it.callKey !in calls || it.recordingId !in catalog!!})
            throw IOException("Dangling call recording link")
        guard()
        return links
    }
    @Synchronized
    internal fun linkSystemCallRecording(callKey:SystemCallKey,recordingId:UUID,linkedAtMs:Long,guard:()->Unit):List<CallRecordingAssociation>{
        guard()
        val calls=readSystemHistory(guard)
        ensureIndex()
        require(catalog!![recordingId]?.p2pOrigin==null){"P2P provenance cannot be linked to system history"}
        val next=CallRecordingAssociations.add(systemCallLinks(guard),calls,catalog!!.keys,callKey,recordingId,linkedAtMs,guard)
        ledgers.writeSystemCallLinks(next,guard)
        return next
    }
    @Synchronized
    internal fun unlinkSystemCallRecording(callKey:SystemCallKey,recordingId:UUID,guard:()->Unit):List<CallRecordingAssociation>{
        guard()
        val next=CallRecordingAssociations.remove(systemCallLinks(guard),callKey,recordingId)
        ledgers.writeSystemCallLinks(next,guard)
        return next
    }

    @Synchronized
    internal fun importSystemHistory(rows:List<SystemCallEntry>,guard:()->Unit)=ledgers.importSystemHistory(rows,guard)

    /** Exclusive authenticated snapshot; caller holds platform writer mutex and excludes calls. */
    @Synchronized
    internal fun exportBackup(output:OutputStream,password:CharArray,guard:()->Unit,
                              progress:(Long)->Unit):ArchiveBackupReport{
        guard()
        return ArchiveBackup.write(root,key,output,password,guard,progress)
    }

    /** Only for a trusted private staging destination. On any failure caller MUST discard it.
     * Playback/export adapters must enforce user authorization before calling this method. */
    @Synchronized
    fun copyVerified(id: UUID, destination: OutputStream): ArchiveRecording {
        val record = readMetadata(id)
        val digest = Files.newInputStream(path(id).resolve("audio.enc")).use {
            AuthenticatedChunks.decrypt(it, destination, key, context(id, "audio"), record.byteCount)
        }
        if (digest.size != record.byteCount || digest.sha256 != record.sha256)
            throw IOException("Archive audio integrity mismatch")
        return record
    }

    /** Call only during exclusive startup, before any imports; never touches originals. */
    @Synchronized
    fun discardInterruptedImports(): Int {
        var count = 0
        Files.newDirectoryStream(root,".links-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".recording-labels-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".audio-bookmarks-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".saved-searches-*.part").use { files ->
            for (file in files) if (Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".analysis-templates-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".contact-notes-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".peer-history-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".history-*.part").use { files ->
            for(file in files)if(Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".tasks-*.part").use { files ->
            for (file in files) if (Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root,".queue-*.part").use { files ->
            for (file in files) if (Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file)
        }
        Files.newDirectoryStream(root, ".stage-*").use { dirs ->
            for (dir in dirs) {
                if (!Files.isDirectory(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue
                Files.deleteIfExists(dir.resolve("audio.enc"))
                Files.deleteIfExists(dir.resolve("meta.enc"))
                Files.deleteIfExists(dir.resolve("asr-intent.enc"))
                // Unexpected content is not recursively deleted.
                Files.deleteIfExists(dir)
                count++
            }
        }
        return count
    }
}
