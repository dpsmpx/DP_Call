// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.*
import android.os.Process
import com.dpsmpx.dpcall.archive.LocalEvidenceSelection
import com.dpsmpx.dpcall.archive.LocalLanguageModel
import com.dpsmpx.dpcall.runtime.ModelDescriptor
import java.nio.ByteBuffer

internal object InferenceProtocol {
    const val RUN = 1
    const val CANCEL = 2
    const val RESULT = 3
    const val INVALID_MODEL = 4
    const val FAILED = 5
    const val TIMEOUT_MS = 180_000L
    private val selection = Regex("""UNKNOWN|\[[1-6]\](?: \[[1-6]\]){0,3}""")

    // Only completed DPG1 frames with a bounded ID list can leave the worker.
    fun decode(frame: ByteArray): String {
        require(frame.size in 41..(40 + LocalEvidenceSelection.MAX_OUTPUT_CHARS))
        val data = ByteBuffer.wrap(frame)
        require(data.int == 0x44504731 && data.int in 1..512 && data.int in 1..128 && data.int == 0)
        val load = data.long
        val first = data.long
        val elapsed = data.long
        require(load in 0..TIMEOUT_MS && first in 0..elapsed && elapsed <= TIMEOUT_MS - load)
        val answer = Charsets.UTF_8.newDecoder().decode(data).toString().trim()
        require(selection.matches(answer))
        return answer
    }
}

/** One request per isolated process. No file paths, archive keys or network permissions. */
class LocalInferenceService : Service() {
    private val handler = Handler(Looper.getMainLooper(), ::receive)
    private val endpoint = Messenger(handler)
    private var started = false
    private fun isolated() = Build.VERSION.SDK_INT >= 30 && Process.myUid() % 100000 in 90000..99999 &&
        Application.getProcessName() == "$packageName:local_inference"
    private fun exit() { if (isolated()) Process.killProcess(Process.myPid()) }
    override fun onBind(intent: Intent): IBinder? = if (isolated()) endpoint.binder else null
    override fun onDestroy() { exit(); super.onDestroy() }

    @Suppress("DEPRECATION")
    private fun receive(message: Message): Boolean {
        if (!isolated()) return true
        if (message.what == InferenceProtocol.CANCEL) { exit(); return true }
        val reply = message.replyTo ?: return true
        if (message.what != InferenceProtocol.RUN || started) return true
        started = true
        handler.postDelayed(::exit, InferenceProtocol.TIMEOUT_MS)
        val fd = message.data.getParcelable<ParcelFileDescriptor>("fd") ?: return true
        val prompt = message.data.getByteArray("prompt")
        val name = message.data.getString("model")
        Thread({
            var failure = InferenceProtocol.INVALID_MODEL
            try {
                fd.use {
                    val model = LocalLanguageModel.valueOf(requireNotNull(name))
                    ModelDescriptor.verify(it, model.sha256, model.bytes)
                    failure = InferenceProtocol.FAILED
                    require(prompt != null && prompt.size in 1..LocalEvidenceSelection.MAX_PROMPT_BYTES)
                    System.loadLibrary("dpcall_llm_qa")
                    val frame = requireNotNull(generate(it.fd, prompt))
                    val ids = try { InferenceProtocol.decode(frame) } finally { frame.fill(0) }
                    reply.send(Message.obtain(null, InferenceProtocol.RESULT).apply { data.putString("ids", ids) })
                }
            } catch (_: Exception) {
                runCatching { reply.send(Message.obtain(null, failure)) }
            } catch (_: LinkageError) {
                runCatching { reply.send(Message.obtain(null, InferenceProtocol.FAILED)) }
            } finally {
                prompt?.fill(0)
                handler.postDelayed(::exit, 1000)
            }
        }, "local-inference").start()
        return true
    }

    private external fun generate(fd: Int, prompt: ByteArray): ByteArray?
}
