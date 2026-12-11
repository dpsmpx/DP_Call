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
    init { Files.createDirectories(root) }

    private fun ensureIndex() {
        if (catalog != null) return
        val rows = loadCatalog()
        byDigest = rows.associateBy { it.sha256 }.toMutableMap()
        catalog = rows.associateBy { it.id }.toMutableMap()
    }

    internal fun pendingRecordings()=PendingRecordings(root.resolve(".p2p-recordings"),key)
    internal fun storageUsage(guard:()->Unit)=ArchiveStorageScanner.scan(root,guard)

    private fun context(id: UUID, purpose: String) = ("dp-call-archive-v1:" + id + ":" + purpose).toByteArray(Charsets.UTF_8)
    private fun path(id: UUID) = root.resolve(id.toString())

    @Synchronized
    override fun import(source: AudioSource): ImportResult = importChecked(source) {}

    @Synchronized
    internal fun importChecked(source: AudioSource, guard: () -> Unit): ImportResult {
        guard()
        ImportPolicy.rejection(source.displayName)?.let { return ImportResult.Rejected(it) }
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
            ensureIndex()
            byDigest!![digest.sha256]?.takeIf { it.byteCount == digest.size }?.let {
                return ImportResult.Duplicate(it)
            }
            val record = ArchiveRecording(id, source.displayName, digest.size, digest.sha256, clock(), source.modifiedAtMs)
            val metadata = ByteArrayOutputStream().also { bytes ->
                DataOutputStream(bytes).use { out ->
                    out.writeInt(1)
                    out.writeUTF(record.displayName)
                    out.writeLong(record.byteCount)
                    out.writeUTF(record.sha256)
                    out.writeLong(record.importedAtMs)
                    out.writeBoolean(record.sourceModifiedAtMs != null)
                    record.sourceModifiedAtMs?.let(out::writeLong)
                }
            }.toByteArray()
            try {
                FileOutputStream(staging.resolve("meta.enc").toFile()).use { out ->
                    AuthenticatedChunks.encrypt(ByteArrayInputStream(metadata), out, key, context(id, "metadata"))
                    out.fd.sync()
                }
            } finally { metadata.fill(0) }
            // No non-atomic fallback: failed commit leaves no visible partial record.
            guard()
            Files.move(staging, path(id), StandardCopyOption.ATOMIC_MOVE)
            catalog!![id] = record
            byDigest!![record.sha256] = record
            return ImportResult.Added(record)
        } finally {
            if (Files.exists(staging)) {
                Files.deleteIfExists(staging.resolve("audio.enc"))
                Files.deleteIfExists(staging.resolve("meta.enc"))
                Files.deleteIfExists(staging)
            }
        }
    }

    @Synchronized
    override fun list(): List<ArchiveRecording> {
        ensureIndex()
        return catalog!!.values.sortedWith(compareByDescending<ArchiveRecording> { it.importedAtMs }.thenBy { it.id })
    }

    private fun loadCatalog(): List<ArchiveRecording> = Files.newDirectoryStream(root).use { dirs ->
        dirs.mapNotNull { dir ->
            val id = runCatching { UUID.fromString(dir.fileName.toString()) }.getOrNull()
                ?: return@mapNotNull null
            if (id.toString() != dir.fileName.toString()) return@mapNotNull null
            readMetadata(id)
        }.sortedByDescending { it.importedAtMs }
    }

    private fun readMetadata(id: UUID): ArchiveRecording {
        val bytes = ByteArrayOutputStream()
        Files.newInputStream(path(id).resolve("meta.enc")).use {
            AuthenticatedChunks.decrypt(it, bytes, key, context(id, "metadata"), 8192)
        }
        val clear = bytes.toByteArray()
        try {
            return DataInputStream(ByteArrayInputStream(clear)).use { data ->
                if (data.readInt() != 1) throw IOException("Unsupported metadata version")
                val name = data.readUTF()
                val count = data.readLong()
                val hash = data.readUTF()
                val imported = data.readLong()
                val modified = if (data.readBoolean()) data.readLong() else null
                if (ImportPolicy.rejection(name) != null || count <= 0 ||
                    !hash.matches(Regex("[0-9a-f]{64}")) || data.read() != -1)
                    throw IOException("Invalid metadata")
                ArchiveRecording(id, name, count, hash, imported, modified)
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
        if (Files.notExists(file)) return null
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
        val clear = ByteArrayOutputStream()
        PendingQueueCodec.write(queue,clear)
        val bytes = clear.toByteArray()
        val pending = Files.createTempFile(root,".queue-",".part")
        try {
            FileOutputStream(pending.toFile()).use { out ->
                AuthenticatedChunks.encrypt(ByteArrayInputStream(bytes),out,key,queueContext)
                out.fd.sync()
            }
            guard()
            Files.move(pending,root.resolve("asr-queue.enc"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { bytes.fill(0); Files.deleteIfExists(pending) }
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
    internal fun clearAsrQueue(guard: () -> Unit) { guard(); Files.deleteIfExists(root.resolve("asr-queue.enc")) }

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
                // Unexpected content is not recursively deleted.
                Files.deleteIfExists(dir)
                count++
            }
        }
        return count
    }
}
