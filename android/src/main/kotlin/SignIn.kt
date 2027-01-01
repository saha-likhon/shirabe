package app.bbmplay

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.bbmplay.data.Look
import kotlinx.coroutines.delay

/**
 * YouTube Music sign-in in Google's own page. Shirabe never sees the
 * password: when music.youtube.com holds a SAPISID cookie the cookie string
 * is handed back once and kept in the encrypted secret store. It is sent
 * only to music.youtube.com, never logged, backed up or shared.
 */
class SignInActivity : ComponentActivity() {
    private var done = false
    private fun finishWith(cookie: String?) {
        if (done) return; done = true
        val f = waiting; waiting = null; f?.invoke(cookie); finish()
    }
    override fun onDestroy() { if (!done) { val f = waiting; waiting = null; f?.invoke(null) }; super.onDestroy() }

    @SuppressLint("SetJavaScriptEnabled") // Google's sign-in page needs JavaScript
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val app = (application as BbmApplication).bbm
        setContent {
            val look = app.library.data.collectAsState().value.settings.look
            val dark = look == Look.Dark || look == Look.Black || (look == Look.System && isSystemInDarkTheme())
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf<String?>(null) }
                var web by remember { mutableStateOf<WebView?>(null) }
                fun check() {
                    val cookies = runCatching { CookieManager.getInstance().getCookie("https://music.youtube.com") }.getOrNull()
                    if (!cookies.isNullOrBlank() && cookies.split(';').any { it.trim().startsWith("SAPISID=") }) finishWith(cookies)
                }
                // Some flows finish without another page load here.
                LaunchedEffect(Unit) { while (true) { delay(1500); check() } }
                DisposableEffect(Unit) { onDispose { runCatching { web?.stopLoading(); web?.destroy() }; web = null } }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Person, null, Modifier.size(20.dp)) }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("YouTube Music", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Optional — the sign-in stays on this device",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { finishWith(null) }) { Icon(Icons.Rounded.Close, "Close") }
                        }
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
                        error?.let { e ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(e, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { error = null; loading = true; web?.reload() }) {
                                    Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Retry")
                                }
                            }
                        }
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    web = this
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    // A regular mobile Chrome UA; Google blocks bare WebView UAs.
                                    settings.userAgentString =
                                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                                            "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    webViewClient = object : WebViewClient() {
                                        // Only Google/YouTube pages may load here.
                                        override fun shouldOverrideUrlLoading(v: WebView?, r: WebResourceRequest?): Boolean {
                                            val host = r?.url?.host.orEmpty()
                                            return !(host.endsWith("google.com") || host.endsWith("youtube.com") ||
                                                host.endsWith("gstatic.com") || host.endsWith("googleusercontent.com"))
                                        }
                                        override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) { loading = true }
                                        override fun onPageFinished(v: WebView?, url: String?) { loading = false; check() }
                                        override fun onReceivedError(v: WebView?, r: WebResourceRequest?, e: WebResourceError?) {
                                            if (r?.isForMainFrame == true) {
                                                loading = false
                                                error = "The sign-in page didn't load. Check your connection."
                                            }
                                        }
                                    }
                                    loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                }
            }
        }
    }

    companion object {
        @Volatile var waiting: ((String?) -> Unit)? = null
        /** Forget the web view's cookies so a later sign-in starts clean and sign-out stays signed out. */
        fun clearCookies() { runCatching { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() } }
    }
}
