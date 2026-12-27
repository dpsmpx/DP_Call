// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.app.ActivityManager
import android.content.*
import android.os.*
import com.dpsmpx.dpcall.BuildConfig
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.*
import java.io.IOException

internal enum class InferenceProblem { UNSUPPORTED, MEMORY, MODEL, TIMEOUT, FAILED }
internal class InferenceFailure(val problem: InferenceProblem) : IOException()

internal object LocalInference {
    fun supported() = !BuildConfig.EXPERIMENTAL_LLM && Build.VERSION.SDK_INT >= 30 &&
        android.os.Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS

    fun enoughMemory(context: Context, model: LocalLanguageModel): Boolean {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info) ?: return false
        return !info.lowMemory && info.availMem >= model.bytes + 768L * 1024 * 1024
    }

    suspend fun select(context: Context, model: LocalLanguageModel, request: EvidenceSelectionRequest,
                       permitted: () -> Boolean): String = withContext(Dispatchers.Main.immediate) {
        if (!supported()) throw InferenceFailure(InferenceProblem.UNSUPPORTED)
        if (!enoughMemory(context, model)) throw InferenceFailure(InferenceProblem.MEMORY)
        val result = CompletableDeferred<String>()
        val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
            when (message.what) {
                InferenceProtocol.RESULT -> message.data.getString("ids")?.let { result.complete(it) }
                    ?: result.completeExceptionally(IOException())
                InferenceProtocol.INVALID_MODEL -> result.completeExceptionally(InferenceFailure(InferenceProblem.MODEL))
                else -> result.completeExceptionally(IOException())
            }
            true
        })
        var remote: Messenger? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (!result.isActive || remote != null) return
                val endpoint = Messenger(binder)
                remote = endpoint
                launch {
                    try {
                        // Open and close inside the IO block, including cancellation during dispatch.
                        withContext(Dispatchers.IO) {
                            LocalLlmModelRepository(context).openDescriptor(model).use { descriptor ->
                                ensureActive()
                                if (!permitted()) throw CancellationException()
                                val prompt = request.promptBytes()
                                try {
                                    endpoint.send(Message.obtain(null, InferenceProtocol.RUN).apply {
                                        replyTo = receiver
                                        data.putParcelable("fd", descriptor)
                                        data.putString("model", model.name)
                                        data.putByteArray("prompt", prompt)
                                    })
                                } finally { prompt.fill(0) }
                            }
                        }
                    } catch (e: Exception) { result.completeExceptionally(e) }
                }
            }
            override fun onServiceDisconnected(name: ComponentName) { result.completeExceptionally(IOException()) }
            override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
        }
        try {
            if (!permitted()) throw CancellationException()
            if (!context.bindService(Intent(context, LocalInferenceService::class.java), connection,
                    Context.BIND_AUTO_CREATE)) throw IOException()
            withTimeoutOrNull(InferenceProtocol.TIMEOUT_MS) {
                while (!result.isCompleted) {
                    if (!permitted()) throw CancellationException()
                    delay(200)
                }
                result.await()
            } ?: throw InferenceFailure(InferenceProblem.TIMEOUT)
        } finally {
            result.cancel()
            runCatching { remote?.send(Message.obtain(null, InferenceProtocol.CANCEL)) }
            runCatching { context.unbindService(connection) }
        }
    }
}
