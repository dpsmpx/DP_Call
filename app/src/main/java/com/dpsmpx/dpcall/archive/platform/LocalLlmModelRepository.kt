// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.Context
import android.os.ParcelFileDescriptor
import com.dpsmpx.dpcall.archive.ModelTransport
import com.dpsmpx.dpcall.archive.ModelFileState
import com.dpsmpx.dpcall.archive.GgufHeader
import com.dpsmpx.dpcall.archive.LocalLanguageModel
import com.dpsmpx.dpcall.archive.LocalModelShelf
import com.dpsmpx.dpcall.archive.ModelFileInfo
import java.io.InputStream

/** Public pinned model bytes only, independent of encrypted archive and ASR. */
internal class LocalLlmModelRepository(context:Context){
    private val root=context.applicationContext.noBackupFilesDir.resolve("local-llm-models-v1").toPath()
    private val shelf get()=LocalModelShelf(root,64L*1024*1024)
    fun inspect(verify:LocalLanguageModel?=null,cancelled:()->Boolean={false}):Map<LocalLanguageModel,ModelFileInfo> =
        synchronized(LOCK){
            val current=shelf
            LocalLanguageModel.entries.associateWith{current.inspect(it,it==verify,cancelled)}
        }
    fun install(model:LocalLanguageModel,open:()->InputStream,cancelled:()->Boolean,progress:(Long)->Unit)=
        synchronized(LOCK){
            val current=shelf
            current.discardInterruptedInstalls()
            current.install(model,{GgufHeader.checked(open(),cancelled)},cancelled,progress)
            LocalLanguageModel.entries.associateWith{current.inspect(it,it==model,cancelled)}
        }
    fun partial() = synchronized(LOCK) {
        val current = shelf
        LocalLanguageModel.entries.associateWith { current.partialBytes(it) }
    }

    fun download(model: LocalLanguageModel, cancelled: () -> Boolean, progress: (Long) -> Unit) =
        synchronized(LOCK) {
            val current = shelf
            val source = when (model) {
                LocalLanguageModel.Q4 -> ModelDownload.Source.Q4
                LocalLanguageModel.Q8 -> ModelDownload.Source.Q8
            }
            current.download(model, ModelTransport { ModelDownload.open(it, cancelled, source) }, cancelled, progress)
            LocalLanguageModel.entries.associateWith {
                if (it == model) ModelFileInfo(ModelFileState.VERIFIED, model.bytes) else current.inspect(it)
            }
        }

    // Publication is atomic. The isolated worker checks the exact opened descriptor again.
    fun openDescriptor(model: LocalLanguageModel): ParcelFileDescriptor {
        if (shelf.inspect(model).state != ModelFileState.PRESENT_UNVERIFIED)
            throw InferenceFailure(InferenceProblem.MODEL)
        return ParcelFileDescriptor.open(root.resolve(model.sha256 + ".weights").toFile(), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    fun remove(model:LocalLanguageModel):Map<LocalLanguageModel,ModelFileInfo> = synchronized(LOCK){
        val current=shelf
        current.remove(model)
        LocalLanguageModel.entries.associateWith{current.inspect(it)}
    }
    companion object{private val LOCK=Any()}
}
