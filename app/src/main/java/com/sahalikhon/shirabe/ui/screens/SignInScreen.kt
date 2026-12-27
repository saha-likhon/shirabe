package com.sahalikhon.shirabe.ui.screens

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sahalikhon.shirabe.ui.AppViewModel
import kotlinx.coroutines.delay

private const val MUSIC_URL = "https://music.youtube.com"
private const val SIGN_IN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube" +
        "&continue=https%3A%2F%2Fmusic.youtube.com%2F"

/**
 * In-app Google sign-in. The WebView loads Google's sign-in page continuing
 * to YouTube Music; once the music.youtube.com cookies contain SAPISID the
 * cookie string is saved on-device via the ViewModel and we navigate back.
 * Cookies never leave the device.
 */
@Composable
fun SignInScreen(vm: AppViewModel) {
    var saved by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun checkCookies() {
        if (saved) return
        val cookies = runCatching {
            CookieManager.getInstance().getCookie(MUSIC_URL)
        }.getOrNull()
        if (!cookies.isNullOrBlank() && cookies.contains("SAPISID")) {
            saved = true
            vm.saveCookie(cookies)
        }
    }

    // Poll as a backstop: some sign-in flows finish without a page load here.
    LaunchedEffect(Unit) {
        while (!saved) {
            delay(1500)
            checkCookies()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webView?.stopLoading()
                webView?.destroy()
            }
            webView = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Sign in", vm)
        Text(
            "Sign in with your Google account to use your own YouTube Music " +
                "library. Your cookies stay on this device only — they are never " +
                "uploaded anywhere. Sign out any time from Settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    webView = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // A regular mobile Chrome UA; Google blocks bare WebView UAs.
                    settings.userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            checkCookies()
                        }
                    }
                    loadUrl(SIGN_IN_URL)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}
