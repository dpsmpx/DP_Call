// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.Context
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.RnnoiseWeights
import com.dpsmpx.dpcall.archive.AsrModel
import com.dpsmpx.dpcall.archive.LocalModelShelf
import com.dpsmpx.dpcall.archive.ModelZip
import com.dpsmpx.dpcall.archive.VerifiedModelCache
import com.dpsmpx.dpcall.archive.PcmSignalQuality
import com.dpsmpx.dpcall.archive.AsrPerformance
import android.os.SystemClock
import com.dpsmpx.dpcall.archive.SpeakerModelManifest
import org.vosk.SpeakerModel
import java.io.InputStream
import java.util.concurrent.CancellationException
import org.vosk.Model
import org.vosk.LibVosk

/** No remote inference. The public model ZIP is imported via SAF on explicit request. */
internal class VoskModelRepository(context: Context) {
    private val privateDir = context.applicationContext.noBackupFilesDir
    private val root = privateDir.resolve("asr-models")
    private val assets=context.applicationContext.assets
    private val cacheRoot=context.applicationContext.cacheDir.resolve("asr-unpacked-v1").toPath()
    private fun cache():VerifiedModelCache{
        val existing=unpackedCache
        if(existing!=null&&existing.root==cacheRoot)return existing
        return VerifiedModelCache(cacheRoot).also{unpackedCache=it}
    }
    fun clearUnpackedCache()=synchronized(LOCK){cache().clear()}
    fun unpackedBytes():Long=synchronized(LOCK){cache().bytes()}
    fun speakerSpec():AsrModel? = try {
        assets.open(SpeakerModelManifest.ASSET).use { input ->
            val bytes=input.readBytes()
            require(bytes.size<=128)
            SpeakerModelManifest.parse(bytes.toString(Charsets.UTF_8))
        }
    } catch(_:java.io.FileNotFoundException){null}
    private val shelf get() = LocalModelShelf(root.resolve("weights").toPath())
    fun verified(cancelled: () -> Boolean = { false }): Boolean = synchronized(LOCK) { shelf.verified(SMALL_RU,cancelled) }
    fun install(open: () -> InputStream, cancelled: () -> Boolean, progress: (Long) -> Unit) = synchronized(LOCK) {
        shelf.discardInterruptedInstalls()
        shelf.install(SMALL_RU,open,cancelled,progress)
    }
    fun partialBytes(): Long = synchronized(LOCK) { shelf.partialBytes(SMALL_RU) }
    fun discardPartial(): Boolean = synchronized(LOCK) { shelf.discardPartial(SMALL_RU) }
    fun download(cancelled: () -> Boolean, progress: (Long) -> Unit) = synchronized(LOCK) {
        shelf.download(SMALL_RU,com.dpsmpx.dpcall.archive.ModelTransport { offset -> ModelDownload.open(offset,cancelled) },cancelled,progress)
    }
    fun remove(): Boolean = synchronized(LOCK) { cache().evict(VerifiedModelCache.Slot.SPEECH);shelf.remove(SMALL_RU) }

    fun speakerVerified(cancelled:()->Boolean={false}):Boolean=synchronized(LOCK){speakerSpec()?.let{shelf.verified(it,cancelled)} ?: false}
    fun installSpeaker(open:()->InputStream,cancelled:()->Boolean,progress:(Long)->Unit)=synchronized(LOCK){
        shelf.discardInterruptedInstalls()
        shelf.install(requireNotNull(speakerSpec()),open,cancelled,progress)
    }
    fun removeSpeaker():Boolean=synchronized(LOCK){cache().evict(VerifiedModelCache.Slot.SPEAKER);speakerSpec()?.let{shelf.remove(it)} ?: false}
    fun speakerPartialBytes():Long=synchronized(LOCK){speakerSpec()?.let{shelf.partialBytes(it)} ?: 0L}
    fun discardSpeakerPartial():Boolean=synchronized(LOCK){speakerSpec()?.let{shelf.discardPartial(it)} ?: false}
    fun downloadSpeaker(cancelled:()->Boolean,progress:(Long)->Unit)=synchronized(LOCK){
        val spec=requireNotNull(speakerSpec()){"Speaker manifest unavailable"}
        shelf.download(spec,com.dpsmpx.dpcall.archive.ModelTransport { offset ->
            ModelDownload.open(offset,cancelled,ModelDownload.Source.SPEAKER)
        },cancelled,progress)
    }

    /** Serialize use/install/remove. Always verify ZIP, reuse extracted public weights only
     * against process-local hashes from trusted extraction. Never retain a native model. */
    fun <T> withEngine(
        cancelled: () -> Boolean, diarize: Boolean = false, normalize: Boolean = false,
        onQuality: ((PcmSignalQuality) -> Unit)? = null, onPerformance: ((AsrPerformance) -> Unit)? = null,
        onModelReady: ((Long) -> Unit)? = null, noise: NoiseLevel = NoiseLevel.OFF,
        action: (VoskAsrEngine) -> T
    ): T = synchronized(LOCK) {
        if (cancelled()) throw CancellationException("ASR cancelled")
        val setupStarted=if(onModelReady!=null)SystemClock.elapsedRealtimeNanos() else 0L
        fun ready(){onModelReady?.invoke((SystemClock.elapsedRealtimeNanos()-setupStarted).coerceAtLeast(0L))}
        // Remove only legacy scratch directories created by the previous implementation.
        root.resolve("unpacked").listFiles()?.filter{it.name.startsWith("model-")}?.forEach{it.deleteRecursively()}
        val cached=cache()
        val weights = if (noise == NoiseLevel.OFF) null else RnnoiseWeights(privateDir)
        val path=cached.prepare(VerifiedModelCache.Slot.SPEECH,SMALL_RU,cancelled,
            {shelf.openVerified(SMALL_RU,cancelled)}){input,destination->
            ModelZip.unpack(input,destination,SMALL_RU.id,cancelled)
        }
        try {
            if (cancelled()) throw CancellationException("ASR cancelled")
            LibVosk.vosk_set_log_level(-1)
            Model(path.toString()).use { model ->
                if(!diarize){
                    ready()
                    VoskAsrEngine(SMALL_RU, model, normalize = normalize, onQuality = onQuality,
                        onPerformance = onPerformance, noise = noise, weights = weights).use(action)
                }
                else {
                    val spec=requireNotNull(speakerSpec()){ "Speaker model manifest unavailable" }
                    val speakerPath=cached.prepare(VerifiedModelCache.Slot.SPEAKER,spec,cancelled,
                        {shelf.openVerified(spec,cancelled)}){input,destination->
                        ModelZip.unpackSpeaker(input,destination,cancelled)
                    }
                    if(cancelled())throw CancellationException("ASR cancelled")
                    SpeakerModel(speakerPath.toString()).use{speaker ->
                        ready()
                        VoskAsrEngine(SMALL_RU,model,speaker,spec.sha256,normalize,onQuality,onPerformance,noise,weights).use(action)
                    }
                }
            }
        } catch(e:LinkageError){
            // A native load/runtime failure must not retain an untrusted cache hit.
            runCatching{cached.clear()}
            throw e
        }
    }

    companion object {
        private val LOCK = Any()
        private var unpackedCache:VerifiedModelCache?=null
        val SMALL_RU = AsrModel("vosk-model-small-ru-0.22","0.22","vosk-android:0.3.75","Apache-2.0",
            "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4",46_236_750)
        const val MODEL_URL = "https://huggingface.co/localstack/vosk-models/resolve/134b459/vosk-model-small-ru-0.22.zip"
    }
}
