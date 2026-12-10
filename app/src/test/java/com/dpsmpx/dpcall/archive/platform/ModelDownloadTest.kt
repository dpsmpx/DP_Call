// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ModelDownloadTest {
    private fun allowed(value:String,source:ModelDownload.Source)=ModelDownload.trusted(value.toHttpUrl(),source)
    @Test fun speakerAcceptsOnlyOfficialHttpsHost() {
        val s=ModelDownload.Source.SPEAKER
        assertTrue(allowed("https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip",s))
        for(url in listOf("http://alphacephei.com/model","https://alphacephei.com:444/model",
            "https://user:pass@alphacephei.com/model","https://alphacephei.com.evil.example/model",
            "https://huggingface.co/model","https://github.com/model")) assertFalse(allowed(url,s))
    }
    @Test fun russianRedirectAllowlistRemainsIsolated() {
        val s=ModelDownload.Source.RUSSIAN
        for(url in listOf("https://huggingface.co/model","https://cdn-lfs.huggingface.co/model",
            "https://cas-bridge.xethub.hf.co/model")) assertTrue(allowed(url,s))
        for(url in listOf("https://alphacephei.com/model","https://evilhuggingface.co/model",
            "https://huggingface.co.evil.example/model","http://huggingface.co/model")) assertFalse(allowed(url,s))
    }
}
