package dev.karim.termuxchat.ui

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
 * The Harness tab only hands the link to the phone's browser. Nothing is shown inside the app and nothing is kept:
 * the box is cleared when you tap Open, and only host and port are shown back (the link carries a login token).
 */
class HarnessHolder {
    var status by mutableStateOf("")

    /** Opens the link in Chrome, or in any browser if Chrome is missing. Returns true when a browser took it. */
    fun open(ctx: Context, t: HarnessGuard.Target): Boolean {
        val base = Intent(Intent.ACTION_VIEW, Uri.parse(t.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(Intent(base).setPackage("com.android.chrome"))
            status = "Sent to Chrome: " + t.label
            true
        } catch (e: ActivityNotFoundException) {
            try {
                ctx.startActivity(base)
                status = "Sent to your browser: " + t.label
                true
            } catch (e2: Exception) {
                status = "No browser could open it."
                false
            }
        } catch (e: Exception) {
            status = "Could not open the browser."
            false
        }
    }
}

@Composable
fun HarnessScreen(h: HarnessHolder) {
    val ctx = LocalContext.current
    var field by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("DeepSeek Harness", style = Mono.copy(color = C.accent, fontSize = 16.sp))
        Text(
            "Start the Harness server in Termux (Termux tab, Quick commands). Copy the link it prints and paste it here. It must start with http://127.0.0.1 and it opens in your phone's browser.",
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
        Text("The link is hidden while you type, and the app does not save it. The box is cleared when you tap Open.", style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
        Text("Open", style = Mono.copy(color = if (field.isNotBlank()) C.accent else C.dim, fontSize = 14.sp),
            modifier = Modifier.clickable(enabled = field.isNotBlank()) {
                val t = HarnessGuard.parse(field)
                if (t == null) note = "That is not a link to this phone. It must look like http://127.0.0.1:8080/..."
                else { field = ""; note = ""; h.open(ctx, t) }
            }.padding(vertical = 8.dp))
        if (note.isNotBlank()) Text(note, style = Mono.copy(color = C.bad, fontSize = 12.sp))
        if (h.status.isNotBlank() && note.isBlank()) Text(h.status, style = Mono.copy(color = C.accent, fontSize = 12.sp))
    }
}
