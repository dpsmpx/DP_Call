// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.Context
import com.dpsmpx.dpcall.archive.AsrModel
import com.dpsmpx.dpcall.archive.LocalModelShelf
import com.dpsmpx.dpcall.archive.ModelZip
import com.dpsmpx.dpcall.archive.PcmSignalQuality
import com.dpsmpx.dpcall.archive.AsrPerformance
import android.os.SystemClock
import com.dpsmpx.dpcall.archive.SpeakerModelManifest
import org.vosk.SpeakerModel
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.vosk.Model
import org.vosk.LibVosk

/** No remote inference. The public model ZIP is imported via SAF on explicit request. */
internal class VoskModelRepository(context: Context) {
    private val root = context.applicationContext.noBackupFilesDir.resolve("asr-models")
    private val assets=context.applicationContext.assets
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
    fun remove(): Boolean = synchronized(LOCK) { shelf.remove(SMALL_RU) }

    fun speakerVerified(cancelled:()->Boolean={false}):Boolean=synchronized(LOCK){speakerSpec()?.let{shelf.verified(it,cancelled)} ?: false}
    fun installSpeaker(open:()->InputStream,cancelled:()->Boolean,progress:(Long)->Unit)=synchronized(LOCK){
        shelf.discardInterruptedInstalls()
        shelf.install(requireNotNull(speakerSpec()),open,cancelled,progress)
    }
    fun removeSpeaker():Boolean=synchronized(LOCK){speakerSpec()?.let{shelf.remove(it)} ?: false}
    fun speakerPartialBytes():Long=synchronized(LOCK){speakerSpec()?.let{shelf.partialBytes(it)} ?: 0L}
    fun discardSpeakerPartial():Boolean=synchronized(LOCK){speakerSpec()?.let{shelf.discardPartial(it)} ?: false}
    fun downloadSpeaker(cancelled:()->Boolean,progress:(Long)->Unit)=synchronized(LOCK){
        val spec=requireNotNull(speakerSpec()){"Speaker manifest unavailable"}
        shelf.download(spec,com.dpsmpx.dpcall.archive.ModelTransport { offset ->
            ModelDownload.open(offset,cancelled,ModelDownload.Source.SPEAKER)
        },cancelled,progress)
    }

    /** Serialize use/install/remove. Extract from freshly verified ZIP, not a mutable cached model tree.
     * Model files are public weights, not decrypted conversations. Delete temporary tree after use. */
    fun <T> withEngine(cancelled: () -> Boolean, diarize:Boolean=false,normalize:Boolean=false,onQuality:((PcmSignalQuality)->Unit)?=null,onPerformance:((AsrPerformance)->Unit)?=null,onModelReady:((Long)->Unit)?=null, action: (VoskAsrEngine) -> T): T = synchronized(LOCK) {
        if (cancelled()) throw CancellationException("ASR cancelled")
        val setupStarted=if(onModelReady!=null)SystemClock.elapsedRealtimeNanos() else 0L
        fun ready(){onModelReady?.invoke((SystemClock.elapsedRealtimeNanos()-setupStarted).coerceAtLeast(0L))}
        val scratch = root.resolve("unpacked")
        if (!scratch.isDirectory && !scratch.mkdirs()) error("Model directory unavailable")
        scratch.listFiles()?.filter { it.name.startsWith("model-") }?.forEach { it.deleteRecursively() }
        val temp = Files.createTempDirectory(scratch.toPath(),"model-").toFile()
        try {
            val path = shelf.openVerified(SMALL_RU,cancelled).use { ModelZip.unpack(it,temp.toPath(),SMALL_RU.id,cancelled) }
            if (cancelled()) throw CancellationException("ASR cancelled")
            LibVosk.vosk_set_log_level(-1)
            Model(path.toString()).use { model ->
                if(!diarize){
                    ready()
                    VoskAsrEngine(SMALL_RU,model,normalize=normalize,onQuality=onQuality,onPerformance=onPerformance).use(action)
                }
                else {
                    val spec=requireNotNull(speakerSpec()){ "Speaker model manifest unavailable" }
                    val speakerDir=temp.resolve("speaker").toPath()
                    val speakerPath=shelf.openVerified(spec,cancelled).use{ModelZip.unpackSpeaker(it,speakerDir,cancelled)}
                    if(cancelled())throw CancellationException("ASR cancelled")
                    SpeakerModel(speakerPath.toString()).use{speaker ->
                        ready()
                        VoskAsrEngine(SMALL_RU,model,speaker,spec.sha256,normalize,onQuality,onPerformance).use(action)
                    }
                }
            }
        } finally { temp.deleteRecursively() }
    }

    companion object {
        private val LOCK = Any()
        val SMALL_RU = AsrModel("vosk-model-small-ru-0.22","0.22","vosk-android:0.3.75","Apache-2.0",
            "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4",46_236_750)
        const val MODEL_URL = "https://huggingface.co/localstack/vosk-models/resolve/134b459/vosk-model-small-ru-0.22.zip"
    }
}
