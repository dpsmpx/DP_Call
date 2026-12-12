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
    internal fun saveTranscript(id: UUID, transcript: LocalTranscript, guard: () -> Unit) {
        guard()
        val record = readMetadata(id)
        val dir = path(id)
        val clear = BoundedBytes(TranscriptCodec.MAX_BYTES)
        var pending: Path? = null
        try {
            TranscriptCodec.write(transcript,clear)
            guard()
            val bytes = clear.toByteArray()
            try {
                val temp = Files.createTempFile(dir,".transcript-",".part")
                pending = temp
                FileOutputStream(temp.toFile()).use { out ->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,context(id,"transcript:" + record.sha256))
                    out.fd.sync()
                }
                guard()
                Files.move(temp,dir.resolve("transcript.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally { bytes.fill(0) }
        } finally { clear.wipe(); pending?.let { Files.deleteIfExists(it) } }
    }

    @Synchronized
    internal fun readTranscript(id: UUID, guard: () -> Unit): LocalTranscript? {
        guard()
        val record = readMetadata(id)
        val file = path(id).resolve("transcript.enc")
        if (Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) return null
        if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw IOException("Invalid transcript file")
        val clear = BoundedBytes(TranscriptCodec.MAX_BYTES)
        try {
            Files.newInputStream(file).use {
                AuthenticatedChunks.decrypt(it,clear,key,context(id,"transcript:" + record.sha256),TranscriptCodec.MAX_BYTES.toLong())
            }
            guard()
            val bytes = clear.toByteArray()
            return try { TranscriptCodec.read(ByteArrayInputStream(bytes)).also { guard() } }
                finally { bytes.fill(0) }
        } finally { clear.wipe() }
    }

    private val queueContext = "dp-call-archive-v1:asr-queue".toByteArray(Charsets.UTF_8)
    @Synchronized
    internal fun saveAsrQueue(queue: PendingAsrQueue, guard: () -> Unit) {
        guard()
        val clear = BoundedBytes(PendingQueueCodec.MAX_BYTES.toInt())
        var pending:Path?=null
        try{
            PendingQueueCodec.write(queue,clear)
            val bytes=clear.toByteArray()
            try{
                val temp=Files.createTempFile(root,".queue-",".part")
                pending=temp
                FileOutputStream(temp.toFile()).use{out->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,queueContext)
                    out.fd.sync()
                }
                guard()
                Files.move(temp,root.resolve("asr-queue.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            }finally{bytes.fill(0)}
        }finally{clear.wipe();pending?.let{Files.deleteIfExists(it)}}
    }
    @Synchronized
    internal fun pendingAsrQueue(guard: () -> Unit): PendingAsrQueue? {
        guard()
        val file = root.resolve("asr-queue.enc")
        if (Files.notExists(file)) return null
        val clear = BoundedBytes(PendingQueueCodec.MAX_BYTES.toInt())
        try {
            Files.newInputStream(file).use { AuthenticatedChunks.decrypt(it,clear,key,queueContext,PendingQueueCodec.MAX_BYTES) }
            guard()
            val bytes = clear.toByteArray()
            return try { PendingQueueCodec.read(ByteArrayInputStream(bytes)).also { guard() } } finally { bytes.fill(0) }
        } finally { clear.wipe() }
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

    private val taskContext = "dp-call-archive-v1:private-tasks".toByteArray(Charsets.UTF_8)
    @Synchronized
    internal fun readTasks(guard: () -> Unit): com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger {
        guard()
        val file=root.resolve("tasks.enc")
        if (Files.notExists(file)) return com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger()
        val clear=BoundedBytes(com.dpsmpx.dpcall.archive.tasks.PrivateTaskCodec.MAX_BYTES)
        try {
            Files.newInputStream(file).use { AuthenticatedChunks.decrypt(it,clear,key,taskContext,
                com.dpsmpx.dpcall.archive.tasks.PrivateTaskCodec.MAX_BYTES.toLong()) }
            guard()
            val bytes=clear.toByteArray()
            return try { com.dpsmpx.dpcall.archive.tasks.PrivateTaskCodec.read(ByteArrayInputStream(bytes)).also { guard() } }
                finally { bytes.fill(0) }
        } finally { clear.wipe() }
    }

    @Synchronized
    internal fun updateTasks(guard: () -> Unit,
        change: (com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger) -> com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger
    ): com.dpsmpx.dpcall.archive.tasks.PrivateTaskLedger {
        guard()
        val next=change(readTasks(guard))
        val clear=BoundedBytes(com.dpsmpx.dpcall.archive.tasks.PrivateTaskCodec.MAX_BYTES)
        var pending: Path?=null
        try {
            com.dpsmpx.dpcall.archive.tasks.PrivateTaskCodec.write(next,clear)
            guard()
            val bytes=clear.toByteArray()
            try {
                val temp=Files.createTempFile(root,".tasks-",".part")
                pending=temp
                FileOutputStream(temp.toFile()).use { out ->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,taskContext)
                    out.fd.sync()
                }
                guard()
                Files.move(temp,root.resolve("tasks.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally { bytes.fill(0) }
            return next
        } finally { clear.wipe(); pending?.let { Files.deleteIfExists(it) } }
    }

    private val linksContext="dp-call-archive-v1:system-call-recording-links".toByteArray(Charsets.UTF_8)
    private val historyContext="dp-call-archive-v1:system-call-history".toByteArray(Charsets.UTF_8)
    private val peerHistoryContext="dp-call-archive-v1:peer-history".toByteArray(Charsets.UTF_8)
    @Synchronized
    internal fun readPeerHistory(guard:()->Unit):List<PeerHistoryEntry>{
        guard()
        val file=root.resolve("peer-history.enc")
        if(Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)||
            Files.size(file)>ArchivedPeerHistoryCodec.MAX_BYTES.toLong()+1024*1024)throw IOException("Invalid peer history file")
        val clear=BoundedBytes(ArchivedPeerHistoryCodec.MAX_BYTES)
        try{
            Files.newInputStream(file).use{AuthenticatedChunks.decrypt(it,clear,key,peerHistoryContext,ArchivedPeerHistoryCodec.MAX_BYTES.toLong())}
            guard()
            val bytes=clear.toByteArray()
            return try{ArchivedPeerHistoryCodec.read(ByteArrayInputStream(bytes),guard)}finally{bytes.fill(0)}
        }finally{clear.wipe()}
    }
    @Synchronized
    internal fun savePeerHistory(recent:List<PeerHistoryEntry>,guard:()->Unit):List<PeerHistoryEntry>{
        val old=readPeerHistory(guard)
        val next=ArchivedPeerHistory.merge(old,recent,guard)
        if(next==old)return old
        return writePeerHistory(next,guard)
    }
    @Synchronized
    internal fun removePeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>,guard:()->Unit):List<PeerHistoryEntry>{
        val current=readPeerHistory(guard)
        val next=PeerHistoryRetention.remove(current,expected,indices,guard)
        return writePeerHistory(next,guard)
    }
    private fun writePeerHistory(next:List<PeerHistoryEntry>,guard:()->Unit):List<PeerHistoryEntry>{
        guard()
        val clear=BoundedBytes(ArchivedPeerHistoryCodec.MAX_BYTES)
        var pending:Path?=null
        try{
            ArchivedPeerHistoryCodec.write(next,clear,guard)
            val bytes=clear.toByteArray()
            try{
                val temp=Files.createTempFile(root,".peer-history-",".part");pending=temp
                FileOutputStream(temp.toFile()).use{out->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,peerHistoryContext);out.fd.sync()
                }
                guard()
                Files.move(temp,root.resolve("peer-history.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            }finally{bytes.fill(0)}
            return next
        }finally{clear.wipe();pending?.let{Files.deleteIfExists(it)}}
    }
    @Synchronized
    internal fun readSystemHistory(guard:()->Unit):List<SystemCallEntry>{
        guard()
        val file=root.resolve("system-call-history.enc")
        if(Files.notExists(file))return emptyList()
        val clear=BoundedBytes(SystemCallHistoryCodec.MAX_BYTES)
        try{
            Files.newInputStream(file).use{AuthenticatedChunks.decrypt(it,clear,key,historyContext,SystemCallHistoryCodec.MAX_BYTES.toLong())}
            guard()
            val bytes=clear.toByteArray()
            return try{SystemCallHistoryCodec.read(ByteArrayInputStream(bytes),guard)}finally{bytes.fill(0)}
        }finally{clear.wipe()}
    }
    @Synchronized
    internal fun systemCallLinks(guard:()->Unit):List<CallRecordingAssociation>{
        guard()
        val file=root.resolve("system-call-links.enc")
        if(Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))return emptyList()
        if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
            Files.size(file)>CallRecordingAssociationCodec.MAX_ENCRYPTED_BYTES)
            throw IOException("Invalid call link ledger")
        val clear=BoundedBytes(CallRecordingAssociationCodec.MAX_BYTES)
        try{
            Files.newInputStream(file).use{AuthenticatedChunks.decrypt(it,clear,key,linksContext,CallRecordingAssociationCodec.MAX_BYTES.toLong())}
            guard()
            val bytes=clear.toByteArray()
            val links=try{CallRecordingAssociationCodec.read(ByteArrayInputStream(bytes),guard)}finally{bytes.fill(0)}
            val calls=readSystemHistory(guard).mapTo(HashSet()){SystemCallHistory.key(it)}
            ensureIndex()
            if(links.any{it.callKey !in calls || it.recordingId !in catalog!!})
                throw IOException("Dangling call recording link")
            guard()
            return links
        }finally{clear.wipe()}
    }
    @Synchronized
    internal fun linkSystemCallRecording(callKey:SystemCallKey,recordingId:UUID,linkedAtMs:Long,guard:()->Unit):List<CallRecordingAssociation>{
        guard()
        val calls=readSystemHistory(guard)
        ensureIndex()
        require(catalog!![recordingId]?.p2pOrigin==null){"P2P provenance cannot be linked to system history"}
        val next=CallRecordingAssociations.add(systemCallLinks(guard),calls,catalog!!.keys,callKey,recordingId,linkedAtMs,guard)
        writeSystemCallLinks(next,guard)
        return next
    }
    @Synchronized
    internal fun unlinkSystemCallRecording(callKey:SystemCallKey,recordingId:UUID,guard:()->Unit):List<CallRecordingAssociation>{
        guard()
        val next=CallRecordingAssociations.remove(systemCallLinks(guard),callKey,recordingId)
        writeSystemCallLinks(next,guard)
        return next
    }
    private fun writeSystemCallLinks(rows:List<CallRecordingAssociation>,guard:()->Unit){
        val clear=BoundedBytes(CallRecordingAssociationCodec.MAX_BYTES)
        var pending:Path?=null
        try{
            CallRecordingAssociationCodec.write(rows,clear,guard)
            guard()
            val bytes=clear.toByteArray()
            try{
                val temp=Files.createTempFile(root,".links-",".part");pending=temp
                FileOutputStream(temp.toFile()).use{out->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,linksContext);out.fd.sync()
                }
                guard()
                Files.move(temp,root.resolve("system-call-links.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            }finally{bytes.fill(0)}
        }finally{clear.wipe();pending?.let{Files.deleteIfExists(it)}}
    }

    @Synchronized
    internal fun importSystemHistory(rows:List<SystemCallEntry>,guard:()->Unit):SystemCallHistoryMerge{
        val next=SystemCallHistory.merge(readSystemHistory(guard),rows,guard)
        if(next.added==0)return next
        val clear=BoundedBytes(SystemCallHistoryCodec.MAX_BYTES)
        var pending:Path?=null
        try{
            SystemCallHistoryCodec.write(next.entries,clear,guard)
            val bytes=clear.toByteArray()
            try{
                val temp=Files.createTempFile(root,".history-",".part");pending=temp
                FileOutputStream(temp.toFile()).use{out->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,historyContext);out.fd.sync()
                }
                guard()
                Files.move(temp,root.resolve("system-call-history.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            }finally{bytes.fill(0)}
            return next
        }finally{clear.wipe();pending?.let{Files.deleteIfExists(it)}}
    }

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
