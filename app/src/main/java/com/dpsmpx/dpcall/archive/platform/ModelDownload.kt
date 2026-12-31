// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import java.io.FilterInputStream
import com.dpsmpx.dpcall.archive.ModelResponseException
import com.dpsmpx.dpcall.archive.ModelResponse
import com.dpsmpx.dpcall.archive.LocalLanguageModel
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import com.dpsmpx.dpcall.archive.SpeakerModelManifest

/** Only public fixed weight URLs, no cookies, credentials, conversation data or arbitrary URL input. */
internal object ModelDownload {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS).build()
    enum class Source { RUSSIAN, SPEAKER, Q4, Q8, RNNOISE }
    internal fun trusted(url: HttpUrl, source: Source): Boolean {
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        return when(source) {
            Source.RUSSIAN -> url.host == "huggingface.co" || url.host.endsWith(".huggingface.co") ||
                url.host == "cas-bridge.xethub.hf.co" || url.host.endsWith(".cdn.hf.co")
            Source.Q4, Source.Q8 -> url.host == "huggingface.co" || url.host == "cas-bridge.xethub.hf.co" ||
                url.host.endsWith(".cdn.hf.co")
            Source.RNNOISE -> url == initial(Source.RNNOISE)
            Source.SPEAKER -> url.host == "alphacephei.com"
        }
    }
    fun initial(source: Source) = (when (source) {
        Source.RUSSIAN -> VoskModelRepository.MODEL_URL
        Source.SPEAKER -> SpeakerModelManifest.SOURCE
        Source.RNNOISE -> com.dpsmpx.dpcall.webrtc.RnnoiseWeights.URL
        Source.Q4 -> LocalLanguageModel.Q4.source.replace("/blob/", "/resolve/")
        Source.Q8 -> LocalLanguageModel.Q8.source.replace("/blob/", "/resolve/")
    }).toHttpUrl()

    fun open(offset: Long, cancelled: () -> Boolean, source: Source = Source.RUSSIAN): ModelResponse {
        require(offset >= 0)
        var url = initial(source)
        repeat(6) {
            if (cancelled()) throw CancellationException("Download cancelled")
            if (!trusted(url,source)) throw ModelResponseException()
            val request = Request.Builder().url(url).header("Accept-Encoding","identity")
            if (offset > 0) request.header("Range","bytes=" + offset + "-")
            val response = client.newCall(request.get().build()).execute()
            if (response.code in listOf(301,302,303,307,308)) {
                val next = response.header("Location")?.let(url::resolve)
                response.close()
                url = next ?: throw ModelResponseException()
            } else {
                val body = response.body
                if (response.code !in listOf(200,206) || body == null ||
                    response.header("Content-Encoding")?.let { !it.equals("identity",true) } == true) {
                    response.close()
                    throw ModelResponseException(response.code)
                }
                val stream = object : FilterInputStream(body.byteStream()) {
                    private fun guard() { if (cancelled()) throw CancellationException("Download cancelled") }
                    override fun read(): Int { guard(); return super.read() }
                    override fun read(b: ByteArray, off: Int, len: Int): Int { guard(); return super.read(b,off,len) }
                    override fun close() { response.close() }
                }
                return ModelResponse(response.code,response.header("Content-Range"),body.contentLength(),stream)
            }
        }
        throw ModelResponseException()
    }
}
