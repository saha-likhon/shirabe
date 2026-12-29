package com.sahalikhon.shirabe.ui.screens

import android.annotation.SuppressLint

import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
@SuppressLint("SetJavaScriptEnabled") // Google sign-in page requires JS
@Composable
fun SignInScreen(vm: AppViewModel) {
    var saved by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    fun checkCookies() {
        if (saved) return
        val cookies = runCatching {
            CookieManager.getInstance().getCookie(MUSIC_URL)
        }.getOrNull()
        val hasSapisid = cookies?.split(';')?.any {
            it.trim().startsWith("SAPISID=")
        } == true
        if (!cookies.isNullOrBlank() && hasSapisid) {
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
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        loadError?.let { message ->
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OutlinedButton(
                onClick = {
                    loadError = null
                    loading = true
                    webView?.reload()
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Text("Retry")
            }
        }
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
                        override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: android.graphics.Bitmap?,
                        ) {
                            super.onPageStarted(view, url, favicon)
                            loading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            loading = false
                            checkCookies()
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) {
                                loading = false
                                loadError = "Could not load the sign-in " +
                                    "page (${error?.description ?: "network error"}). " +
                                    "Check your connection and retry."
                            }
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
