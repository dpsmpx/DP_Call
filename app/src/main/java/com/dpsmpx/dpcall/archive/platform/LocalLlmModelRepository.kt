// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.Context
import com.dpsmpx.dpcall.archive.GgufHeader
import com.dpsmpx.dpcall.archive.LocalLanguageModel
import com.dpsmpx.dpcall.archive.LocalModelShelf
import com.dpsmpx.dpcall.archive.ModelFileInfo
import java.io.InputStream

/** Public pinned model bytes only, independent of encrypted archive and ASR. No runtime or download. */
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
    fun remove(model:LocalLanguageModel):Map<LocalLanguageModel,ModelFileInfo> = synchronized(LOCK){
        val current=shelf
        current.remove(model)
        LocalLanguageModel.entries.associateWith{current.inspect(it)}
    }
    companion object{private val LOCK=Any()}
}
