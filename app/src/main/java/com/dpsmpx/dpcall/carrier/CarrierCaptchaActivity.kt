package com.dpsmpx.dpcall.carrier

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.ui.components.PageTitle
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.Uri

/** VK guest login captcha only; no microphone, file access or JavaScript bridge. */
class CarrierCaptchaActivity : ComponentActivity() {
    private var web: WebView? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url")
        if (url == null || url != CarrierTransport.status.value.captchaUrl || Uri.parse(url).host != "127.0.0.1") { finish(); return }
        val challenge = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = WebViewClient()
            loadUrl(url)
        }
        web = challenge
        setContent {
            DPCallTheme {
                Scaffold(topBar = { PageTitle(stringResource(R.string.carrier_captcha)) { finish() } }) { padding ->
                    AndroidView(factory = { challenge }, modifier = Modifier.fillMaxSize().padding(padding).imePadding())
                }
            }
        }
    }
    override fun onDestroy() { web?.destroy(); web = null; super.onDestroy() }
}
