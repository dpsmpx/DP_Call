// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Only public fixed weight URLs, no cookies, credentials, conversation data or arbitrary URL input. */
internal object ModelDownload {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS).build()
    fun open(cancelled: () -> Boolean): InputStream {
        var url = VoskModelRepository.MODEL_URL.toHttpUrl()
        repeat(6) {
            if (cancelled()) throw CancellationException("Download cancelled")
            if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
                !(url.host == "huggingface.co" || url.host == "cdn-lfs.huggingface.co" ||
                  url.host.endsWith(".huggingface.co") || url.host == "cas-bridge.xethub.hf.co"))
                throw IOException("Untrusted model redirect")
            val response = client.newCall(Request.Builder().url(url).header("Accept-Encoding","identity").get().build()).execute()
            if (response.code in listOf(301,302,303,307,308)) {
                val next = response.header("Location")?.let(url::resolve)
                response.close()
                url = next ?: throw IOException("Invalid model redirect")
            } else {
                val body = response.body
                if (response.code != 200 || body == null || (body.contentLength() >= 0 && body.contentLength() != VoskModelRepository.SMALL_RU.bytes)) {
                    response.close()
                    throw IOException("Unexpected model response")
                }
                return object : FilterInputStream(body.byteStream()) {
                    private fun guard() { if (cancelled()) throw CancellationException("Download cancelled") }
                    override fun read(): Int { guard(); return super.read() }
                    override fun read(b: ByteArray, off: Int, len: Int): Int { guard(); return super.read(b,off,len) }
                    override fun close() { response.close() }
                }
            }
        }
        throw IOException("Too many model redirects")
    }
}
