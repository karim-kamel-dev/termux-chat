package dev.karim.termuxchat.ui

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Rules for what the Harness page may open. Pure, so it is unit tested.
 * Only plain http to this phone (127.0.0.1 or localhost) is accepted, and only that is shown back: host and port, never the path or the query,
 * because the Harness link carries a login token.
 */
object HarnessGuard {
    data class Target(val url: String, val label: String)

    fun parse(raw: String): Target? {
        val s = raw.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        val u = try { java.net.URI(s) } catch (e: Exception) { return null }
        if (u.scheme != "http") return null
        if (u.userInfo != null) return null
        val host = u.host ?: return null
        if (host != "127.0.0.1" && host != "localhost") return null
        val port = if (u.port == -1) 80 else u.port
        if (port !in 1..65535) return null
        return Target(s, "$host:$port")
    }

    /** True for a navigation the page may follow: this phone only, plain http, or the blank page used when closing. */
    fun allowedNavigation(url: String): Boolean {
        if (url == "about:blank") return true
        return parse(url) != null
    }
}

/**
 * Keeps the one WebView alive while the user switches tabs, so the Harness connection is not dropped. Nothing here is persisted:
 * the link is held only inside the WebView and is cleared by close().
 */
class HarnessHolder {
    var web: WebView? = null
    var label by mutableStateOf<String?>(null)
    var status by mutableStateOf("")
    var diag by mutableStateOf("")
    var engine by mutableStateOf("")

    /** Short note about a page problem, safe to show on screen: no query strings, no tokens, capped length. */
    private fun report(note: String) {
        val clean = note
            .replace(Regex("(?i)token=[^&\\s\"']+"), "token=...")
            .replace(Regex("\\?[^\\s\"']*"), "")
            .take(180)
        if (diag.length < 500) diag = (if (diag.isEmpty()) "" else "$diag\n") + clean
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun open(ctx: Context, t: HarnessGuard.Target) {
        close()
        val w = WebView(ctx)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        w.settings.setSupportMultipleWindows(false)
        w.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        w.setBackgroundColor(0xFF000000.toInt())
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(w, false)
        engine = try {
            val ua = WebSettings.getDefaultUserAgent(ctx)
            "WebView " + (Regex("Chrome/([0-9.]+)").find(ua)?.groupValues?.get(1) ?: ua.take(40))
        } catch (e: Exception) { "WebView version unknown" }
        w.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR || m.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                    report("page " + m.messageLevel().name.lowercase() + ": " + m.message() + " (line " + m.lineNumber() + ")")
                }
                return true
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !HarnessGuard.allowedNavigation(request.url.toString())

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { status = "Loading..." }
            override fun onPageFinished(view: WebView, url: String?) { if (status == "Loading...") status = "Loaded" }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) status = "Could not reach the page (code " + error.errorCode + ")"
                else report("failed to load " + (request.url.path ?: "?") + " (code " + error.errorCode + ")")
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame) status = "The server answered " + errorResponse.statusCode
                else report("server answered " + errorResponse.statusCode + " for " + (request.url.path ?: "?"))
            }
        }
        web = w
        label = t.label
        status = "Loading..."
        diag = ""
        w.loadUrl(t.url)
    }

    fun reload() { web?.reload() }

    /** Forget the page, its history, cache and cookies, then free the WebView. */
    fun close() {
        val w = web
        if (w != null) {
            w.stopLoading()
            w.loadUrl("about:blank")
            w.clearHistory()
            w.clearCache(true)
            (w.parent as? ViewGroup)?.removeView(w)
            w.destroy()
        }
        CookieManager.getInstance().removeAllCookies(null)
        web = null
        label = null
        status = ""
        diag = ""
        engine = ""
    }
}

@Composable
fun HarnessScreen(h: HarnessHolder) {
    val ctx = LocalContext.current
    var field by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val w = h.web
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (w == null) {
            Text("DeepSeek Harness", style = Mono.copy(color = C.accent, fontSize = 16.sp))
            Text(
                "Start the Harness server in Termux yourself. Copy the link it prints and paste it here. It must start with http://127.0.0.1 and it only opens on this phone.",
                style = Mono.copy(color = C.dim, fontSize = 12.sp, lineHeight = 16.sp),
            )
            Row(Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (field.isEmpty()) Text("paste link here", style = Mono.copy(color = C.dim, fontSize = 13.sp))
                    BasicTextField(
                        value = field,
                        onValueChange = { field = it; note = "" },
                        singleLine = true,
                        textStyle = Mono.copy(fontSize = 13.sp),
                        cursorBrush = SolidColor(C.accent),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrect = false),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    )
                }
                Text("Paste", style = Mono.copy(color = C.accent, fontSize = 13.sp), modifier = Modifier.clickable {
                    val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val t = cb.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                    if (t.isNotBlank()) { field = t.trim(); note = "" } else note = "The clipboard is empty."
                }.padding(8.dp))
            }
            Text("The link is hidden while you type, the app does not save it, and the box is cleared when you tap Open. The page itself keeps it in its own history until you tap Close.", style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
            Text("Open", style = Mono.copy(color = if (field.isNotBlank()) C.accent else C.dim, fontSize = 14.sp),
                modifier = Modifier.clickable(enabled = field.isNotBlank()) {
                    val t = HarnessGuard.parse(field)
                    if (t == null) note = "That is not a link to this phone. It must look like http://127.0.0.1:8080/..."
                    else { field = ""; note = ""; h.open(ctx, t) }
                }.padding(vertical = 8.dp))
            if (note.isNotBlank()) Text(note, style = Mono.copy(color = C.bad, fontSize = 12.sp))
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("\u25CF " + (h.label ?: "") + "  " + h.status, style = Mono.copy(color = C.accent, fontSize = 11.sp), modifier = Modifier.weight(1f))
                Text("Reload", style = Mono.copy(color = C.accent, fontSize = 12.sp), modifier = Modifier.clickable { h.reload() }.padding(8.dp))
                Text("Close", style = Mono.copy(color = C.bad, fontSize = 12.sp), modifier = Modifier.clickable { h.close() }.padding(8.dp))
            }
            if (h.engine.isNotBlank()) Text(h.engine, style = Mono.copy(color = C.dim, fontSize = 10.sp))
            if (h.diag.isNotBlank()) Text(h.diag, style = Mono.copy(color = C.bad, fontSize = 10.sp, lineHeight = 13.sp))
            BackHandler(enabled = w.canGoBack()) { w.goBack() }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { (w.parent as? ViewGroup)?.removeView(w); w },
                )
            }
        }
    }
}
