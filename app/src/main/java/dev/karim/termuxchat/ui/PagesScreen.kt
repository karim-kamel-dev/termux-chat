package dev.karim.termuxchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.karim.termuxchat.core.LinuxDesk
import dev.karim.termuxchat.core.RunRequest
import dev.karim.termuxchat.core.Ai
import dev.karim.termuxchat.core.Linux

enum class Page(val label: String) { TERMUX("Termux"), AI("AI"), LINUX("Linux"), HARNESS("Harness") }

/** Four plain pages. Pages organise the app; each one says where its commands actually run. */
@Composable
fun Root(chat: ChatState, ai: AiState, onRequestPermission: () -> Unit, initial: Page = Page.TERMUX) {
    var page by rememberSaveable { mutableStateOf(initial) }
    val harness = remember { HarnessHolder() }
    Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Page.values().filter { it != Page.LINUX }.forEach { p ->
                val sel = p == page
                Text(
                    p.label,
                    style = Mono.copy(color = if (sel) C.accent else C.dim, fontSize = 15.sp),
                    modifier = Modifier.clickable { page = p }.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (page) {
                Page.TERMUX -> {
                    var showTasks by rememberSaveable { mutableStateOf(false) }
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Box(Modifier.weight(1f)) { ProcessStrip(chat) }
                            Text("Tasks", style = Mono.copy(color = C.accent, fontSize = 12.sp),
                                modifier = Modifier.clickable { showTasks = !showTasks; if (showTasks) chat.listTasks() }.padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                        QuickCommands(chat, ai) { showTasks = true; chat.listTasks() }
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            if (showTasks) TasksPanel(chat) { showTasks = false } else ChatScreen(chat, onRequestPermission)
                        }
                    }
                }
                Page.AI -> AiScreen(ai, chat)
                Page.LINUX -> LinuxScreen(ai, chat)
                Page.HARNESS -> HarnessScreen(harness)
            }
        }
    }
}

/**
 * The Termux process box: the newest running command (or the newest finished one) from the Termux tab, shown above the chat.
 * Collapsed it is two tiny translucent lines; tap to make it white and larger. While open and running it refreshes every 4 s
 * (the same read-only poll the Termux tab uses), open or collapsed, only while this page is showing and the command runs.
 */
@Composable
private fun ProcessStrip(chat: ChatState) {
    val outs = chat.items.filterIsInstance<Item.Output>()
    val o = outs.lastOrNull { it.running } ?: outs.lastOrNull() ?: return
    val idx = chat.items.indexOfFirst { it.id == o.id }
    val cmd = (chat.items.getOrNull(idx - 1) as? Item.Command)?.text.orEmpty()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(o.id, o.running) {
        if (o.running) {
            // Live: while this page is on screen and the command is running, ask Termux for its tail every 4 s (one request in flight at a time).
            while (true) { chat.poll(o.id); kotlinx.coroutines.delay(4000) }
        }
    }
    val body = (o.live ?: o.text).ifBlank { if (o.running) "waiting for output..." else "(no output)" }
    val lines = body.lines().filter { it.isNotBlank() }
    val state = Transcript.stateLabel(o.running, o.exitCode, o.startedAt, System.currentTimeMillis(), o.liveAge)
    val label = "termux  \u00B7  " + state + "  \u00B7  " + cmd.take(60).replace('\n', ' ') + (if (open) "  \u00B7  tap to close" else "")
    val tone = if (open) Color.White else Color.White.copy(alpha = 0.35f)
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 3.dp)) {
        Text(label, style = Mono.copy(color = tone, fontSize = if (open) 11.sp else 9.sp, lineHeight = if (open) 14.sp else 11.sp), maxLines = 1)
        if (open) {
            val sc = androidx.compose.foundation.rememberScrollState()
            LaunchedEffect(body) { sc.scrollTo(sc.maxValue) }
            Box(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(sc).padding(top = 3.dp)) {
                Text(lines.takeLast(80).joinToString("\n"), style = Mono.copy(color = tone, fontSize = 12.sp, lineHeight = 16.sp))
            }
        } else {
            Text(lines.takeLast(2).joinToString("\n"), style = Mono.copy(color = tone, fontSize = 9.sp, lineHeight = 11.sp), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** What really runs in Termux right now, with one explicit Stop per process. Stopping needs a second tap on the same row. */
@Composable
private fun TasksPanel(chat: ChatState, onClose: () -> Unit) {
    var confirm by remember { mutableStateOf<Long?>(null) }
    val list = chat.tasks
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tasks in Termux", style = Mono.copy(color = C.accent, fontSize = 15.sp))
        Text("This is what Termux says is running right now. The lines in the chat history may be older than this.", style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 14.sp))
        if (chat.tasksNote.isNotBlank()) Text(chat.tasksNote, style = Mono.copy(color = C.text, fontSize = 12.sp))
        list?.forEach { p ->
            Column(Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text((if (p.cmd.contains("llama-server")) "model server  \u00B7  " else "") + "process " + p.pid, style = Mono.copy(color = C.accent, fontSize = 12.sp))
                Text(p.cmd.take(160), style = Mono.copy(color = C.text, fontSize = 11.sp, lineHeight = 14.sp))
                if (confirm == p.pid) {
                    val again = chat.stopAsked.contains(p.pid)
                    Text(
                        if (again) "It was asked to stop and is still here. Force stop ends it immediately; anything unsaved in it is lost."
                        else "Stop this process? Anything unsaved in it is lost.",
                        style = Mono.copy(color = C.text, fontSize = 11.sp, lineHeight = 14.sp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton(if (again) "Yes, force stop" else "Yes, stop", !chat.tasksBusy) { chat.stopTask(p, again); confirm = null }
                        SmallButton("Cancel") { confirm = null }
                    }
                } else {
                    SmallButton(if (chat.stopAsked.contains(p.pid)) "Force stop..." else "Stop...", !chat.tasksBusy) { confirm = p.pid }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (chat.tasksBusy) "Working..." else "Refresh", !chat.tasksBusy) { chat.listTasks() }
            SmallButton("Back") { onClose() }
        }
        Text("Clear only removes lines from this screen and stops nothing. Stop here is the only thing that ends a process, and only the one you tapped.", style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
    }
}

@Composable
fun LinuxScreen(ai: AiState, chat: ChatState) {
    val info = ai.linuxInfo
    val found = dev.karim.termuxchat.core.Linux.distros(info)
    var pick by rememberSaveable { mutableStateOf<String?>(null) }
    val name = pick?.takeIf { p -> found.any { it.first == p } } ?: LinuxDesk.ubuntuName(info) ?: found.firstOrNull()?.first
    val ready = name != null
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (ready) "\u25CF " else "\u25CB ") + (if (found.isNotEmpty() && LinuxDesk.ubuntuName(info) == null) "Linux: " + found.size + " found. Opening: " + name else LinuxDesk.status(info)), style = Mono.copy(color = if (ready) C.accent else C.dim, fontSize = 13.sp, lineHeight = 17.sp), modifier = Modifier.weight(1f))
            Text(if (ai.linuxBusy) "Checking..." else "Rescan", style = Mono.copy(color = if (ai.linuxBusy) C.dim else C.accent, fontSize = 13.sp),
                modifier = Modifier.clickable(enabled = !ai.linuxBusy) { ai.checkLinux() }.padding(8.dp))
        }
        if (ai.linuxNote.isNotBlank()) Text(ai.linuxNote, style = Mono.copy(color = C.dim, fontSize = 12.sp))
        if (info != null) {
            val roots = dev.karim.termuxchat.core.Linux.roots(info)
            Text("Looked in: " + (if (roots.isEmpty()) "no proot-distro folder found at the usual places" else roots.joinToString(", ")), style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
        }
        if (found.isNotEmpty()) {
            Text("Installed systems. Tap one to use it:", style = Mono.copy(color = C.text, fontSize = 12.sp))
            found.forEach { (n, path) ->
                Column(Modifier.fillMaxWidth().border(1.dp, if (n == name) C.accent else C.line, RoundedCornerShape(12.dp))
                    .clickable { pick = n; open = null; confirm = null; sent = "" }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text((if (n == name) "\u25CF " else "\u25CB ") + n, style = Mono.copy(color = if (n == name) C.accent else C.text, fontSize = 13.sp))
                    Text(path, style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
                }
            }
        }
        val cur = open?.let { LinuxDesk.tile(it) }
        if (cur == null) {
            LinuxDesk.tiles.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { t ->
                        Column(Modifier.weight(1f).border(1.dp, if (ready) C.accent else C.line, RoundedCornerShape(14.dp))
                            .clickable(enabled = ready) { open = t.id; confirm = null; sent = "" }.padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(t.glyph, style = Mono.copy(color = if (ready) C.accent else C.dim, fontSize = 26.sp))
                            Text(t.label, style = Mono.copy(color = if (ready) C.text else C.dim, fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) {} }
                }
            }
            Text(if (ready) "Tap an icon. Nothing runs until you tap a button." else "The icons turn on after the Check finds Ubuntu.", style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 14.sp))
            if (!ready) {
                Text("Install it from the Termux tab, by pasting these yourself:", style = Mono.copy(color = C.text, fontSize = 12.sp))
                SelectionContainer { Text("pkg install proot-distro\nproot-distro install ubuntu", style = Mono.copy(color = C.accent, fontSize = 12.sp)) }
                Text("Download size is not known yet and the exact commands depend on your proot-distro version. This page installs nothing.", style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
            }
        } else {
            Text(cur.glyph + "  " + cur.label, style = Mono.copy(color = C.accent, fontSize = 16.sp))
            if (cur.id == "terminal") {
                Text("Opens an Ubuntu shell in a Termux session, only when you tap.", style = Mono.copy(color = C.dim, fontSize = 11.sp))
                SmallButton("Open Terminal") { chat.run(RunRequest(LinuxDesk.loginCommand(name ?: "ubuntu"), true)); sent = "Opened in Termux." }
            }
            cur.cmds.forEach { c ->
                Column(Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.label, style = Mono.copy(color = C.text, fontSize = 14.sp))
                    Text(c.command + "   (inside Ubuntu)", style = Mono.copy(color = C.dim, fontSize = 11.sp))
                    if (confirm == c.command) {
                        Text("This changes Ubuntu. Run it?", style = Mono.copy(color = C.text, fontSize = 11.sp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton("Yes, run") { chat.run(RunRequest(LinuxDesk.inUbuntu(name ?: "ubuntu", c.command), false)); confirm = null; sent = "Sent to Termux. The result shows on the Termux page." }
                            SmallButton("Cancel") { confirm = null }
                        }
                    } else SmallButton("Run") {
                        if (c.confirm) confirm = c.command
                        else { chat.run(RunRequest(LinuxDesk.inUbuntu(name ?: "ubuntu", c.command), false)); sent = "Sent to Termux. The result shows on the Termux page." }
                    }
                }
            }
            if (sent.isNotBlank()) Text(sent, style = Mono.copy(color = C.accent, fontSize = 12.sp))
            SmallButton("Back") { open = null; confirm = null; sent = "" }
        }
    }
}

@Composable
private fun SmallButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        style = Mono.copy(color = if (enabled) C.accent else C.dim, fontSize = 13.sp),
        modifier = Modifier
            .border(1.dp, C.line, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

private fun secs(ms: Long): String = String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)

@Composable
private fun Field(label: String, hint: String, value: String, onChange: (String) -> Unit, multiline: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = Mono.copy(color = C.text, fontSize = 12.sp))
        Text(hint, style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
        Box(Modifier.fillMaxWidth().padding(top = 3.dp).border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) {
            BasicTextField(value, onChange, textStyle = Mono.copy(fontSize = 13.sp), cursorBrush = SolidColor(C.accent), singleLine = !multiline, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** A number the user drags instead of typing. The value stays text: blank = "Default" (nothing is sent), so saving and parsing are unchanged. */
@Composable
private fun SliderField(label: String, hint: String, value: String, onChange: (String) -> Unit, lo: Float, hi: Float, step: Float, decimals: Int, startAt: String?) {
    fun fmt(x: Float): String {
        val r = Math.round(x / step) * step
        return if (decimals == 0) r.toInt().toString() else String.format(java.util.Locale.US, "%." + decimals + "f", r)
    }
    val isDefault = value.isBlank() && startAt != null
    val num = value.trim().toFloatOrNull()
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Mono.copy(color = C.text, fontSize = 12.sp), modifier = Modifier.weight(1f))
            Text(if (isDefault) "Default: server decides" else (num?.let { fmt(it) } ?: value), style = Mono.copy(color = if (isDefault) C.dim else C.accent, fontSize = 13.sp))
            if (startAt != null) Text(
                if (isDefault) "  Set" else "  Default",
                style = Mono.copy(color = C.accent, fontSize = 12.sp),
                modifier = Modifier.clickable { onChange(if (isDefault) startAt else "") }.padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
        Text(hint, style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
        androidx.compose.material3.Slider(
            value = (num ?: startAt?.toFloatOrNull() ?: lo).coerceIn(lo, hi),
            onValueChange = { onChange(fmt(it)) },
            valueRange = lo..hi,
            steps = (((hi - lo) / step).toInt() - 1).let { if (it > 60) 0 else it.coerceAtLeast(0) },
            enabled = !isDefault,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = C.accent, activeTrackColor = C.accent, inactiveTrackColor = C.line,
                disabledThumbColor = C.dim, disabledActiveTrackColor = C.line, disabledInactiveTrackColor = C.line,
                activeTickColor = C.accent, inactiveTickColor = C.line, disabledActiveTickColor = C.line, disabledInactiveTickColor = C.line,
            ),
        )
    }
}

@Composable
fun AiSettings(ai: AiState, onClose: () -> Unit) {
    val s = ai.settings
    fun t(x: Any?) = x?.toString() ?: ""
    var temp by remember { mutableStateOf(t(s.temperature)) }
    var topP by remember { mutableStateOf(t(s.topP)) }
    var topK by remember { mutableStateOf(t(s.topK)) }
    var minP by remember { mutableStateOf(t(s.minP)) }
    var rep by remember { mutableStateOf(t(s.repeatPenalty)) }
    var maxT by remember { mutableStateOf(s.maxTokens.toString()) }
    var sys by remember { mutableStateOf(s.system) }
    var thr by remember { mutableStateOf(t(s.threads)) }
    var ctx by remember { mutableStateOf(t(s.ctx)) }
    var err by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text("Reply settings (sent with every message; Default = the server decides)", style = Mono.copy(color = C.accent, fontSize = 12.sp))
        SliderField("Max reply length (tokens)", "Hard cap on one reply. Lower = replies end sooner, so they finish faster.", maxT, { maxT = it }, 1f, 2048f, 1f, 0, null)
        SliderField("Temperature", "Higher = more varied and creative, lower = more predictable.", temp, { temp = it }, 0f, 2f, 0.05f, 2, "0.8")
        SliderField("Top-p", "Only consider the most likely words that add up to this share.", topP, { topP = it }, 0f, 1f, 0.05f, 2, "0.95")
        SliderField("Top-k", "Only consider this many most likely words. 0 turns it off.", topK, { topK = it }, 0f, 200f, 1f, 0, "40")
        SliderField("Min-p", "Drop words much less likely than the best one.", minP, { minP = it }, 0f, 1f, 0.01f, 2, "0.05")
        SliderField("Repeat penalty", "Above 1 discourages repeating itself.", rep, { rep = it }, 0.5f, 2f, 0.05f, 2, "1.0")
        Field("System instruction", "Sent first in every chat. It starts with this default (direct, practical answers, no apologies); edit or clear it any time.", sys, { sys = it }, multiline = true)
        if (err.isNotBlank()) Text(err, style = Mono.copy(color = C.bad, fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Save") { val e = ai.saveSettings(temp, topP, topK, minP, rep, maxT, sys, thr, ctx); if (e == null) onClose() else err = e }
            SmallButton("Defaults") { temp = ""; topP = ""; topK = ""; minP = ""; rep = ""; maxT = "400"; sys = Ai.DEFAULT_SYSTEM; thr = ""; ctx = "" }
            SmallButton("Cancel") { onClose() }
        }
    }
}

@Composable
fun ModelsPage(ai: AiState, onClose: () -> Unit) {
    var picked by remember { mutableStateOf<String?>(null) }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Models in ~/llama.cpp/models", style = Mono.copy(color = C.accent, fontSize = 12.sp))
        Text("Pick one to get its run command. Copy it and paste it in Termux yourself. This app never runs it or touches a running server; stop the current one in Termux first.", style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
        ai.models?.forEach { f ->
            Text((if (picked == f) "> " else "  ") + f, style = Mono.copy(color = if (picked == f) C.accent else C.text, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth().clickable { picked = f; copied = false }.padding(vertical = 8.dp))
        }
        if (ai.modelsNote.isNotBlank()) Text(ai.modelsNote, style = Mono.copy(color = C.dim, fontSize = 11.sp))
        val cmd = picked?.let { Ai.launchCommand(it) }
        if (cmd != null) {
            androidx.compose.foundation.text.selection.SelectionContainer { Text(cmd, style = Mono.copy(color = C.text, fontSize = 11.sp, lineHeight = 15.sp)) }
            SmallButton(if (copied) "Copied" else "Copy command") { clip.setText(androidx.compose.ui.text.AnnotatedString(cmd)); copied = true }
        }
        Text("Only files in that folder ending in .gguf are listed. A file name containing a line break cannot be listed.", style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            SmallButton(if (ai.scriptBusy) "Looking..." else "Refresh", !ai.scriptBusy) { ai.listModels() }
            SmallButton("Back") { onClose() }
        }
    }
}

@Composable
fun AiScreen(ai: AiState, chat: ChatState? = null) {
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { if (ai.server == null) ai.check() }
    val last = ai.messages.lastOrNull()
    LaunchedEffect(ai.messages.size, last?.text?.length) {
        if (ai.messages.isNotEmpty()) list.scrollToItem(ai.messages.size - 1)
    }
    val s = ai.server
    val ready = s is Ai.Server.Ours
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(Ai.NAME, style = Mono.copy(color = C.accent, fontSize = 15.sp))
            Text("Runs in: llama-server, started through Termux. On this phone only (${Ai.HOST}:${Ai.PORT}).", style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp))
            var details by remember { mutableStateOf(false) }
            val dot = when {
                ai.checking || s == Ai.Server.Loading -> Color(0xFFE0B341)
                ready -> C.accent
                s == null || s == Ai.Server.Free -> C.dim
                else -> C.bad
            }
            Row(Modifier.fillMaxWidth().clickable { details = !details }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(dot, CircleShape))
                Text(
                    "  " + Ai.friendly(s, ai.checking) + if (details) "  (hide details)" else "  (tap for details)",
                    style = Mono.copy(color = if (ready) C.accent else C.text, fontSize = 12.sp, lineHeight = 16.sp),
                )
            }
            if (details) {
                if (s != null) Text(Ai.describe(s), style = Mono.copy(color = C.text, fontSize = 11.sp, lineHeight = 15.sp))
                if (ai.lastCheck.isNotBlank()) Text(ai.lastCheck, style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp))
                if (ai.note.isNotBlank()) Text(ai.note, style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(if (ai.checking) "Checking..." else "Check", !ai.checking) { ai.check() }
                SmallButton("Settings") { showSettings = true }
                SmallButton("Models") { showModels = true; if (ai.models == null) ai.listModels() }
                SmallButton(if (ai.generating) "Replying..." else "Clear chat", !ai.generating && ai.messages.isNotEmpty()) { ai.clearChat() }
            }
        }
        if (showModels) {
            Box(Modifier.fillMaxWidth().weight(1f)) { ModelsPage(ai) { showModels = false } }
            return@Column
        }
        if (showSettings) {
            Box(Modifier.fillMaxWidth().weight(1f)) { AiSettings(ai) { showSettings = false } }
            return@Column
        }
        if (chat != null) ProcessStrip(chat)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (ai.messages.isEmpty()) {
                Text(
                    if (ready) "Ask ${Ai.NAME} something." else "Start the server in Termux, then press Check.",
                    style = Mono.copy(color = C.dim), modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ai.messages.size) { i ->
                    val m = ai.messages[i]
                    Column(Modifier.fillMaxWidth()) {
                        val live = !m.fromUser && ai.generating && i == ai.messages.lastIndex
                        val timing = when {
                            m.fromUser -> ""
                            live -> "  ·  " + (if (m.firstMs != null) "first " + secs(m.firstMs) + "  ·  " else "waiting for first word  ·  ") + secs(ai.elapsedMs) + (if (ai.quietMs > 10_000) "  ·  no new text for " + secs(ai.quietMs) else "") + (if (ai.liveDiag.isNotBlank()) "\n" + ai.liveDiag else "")
                            m.totalMs != null -> "  ·  " + (if (m.firstMs != null) "first " + secs(m.firstMs) + "  ·  " else "no words  ·  ") + "total " + secs(m.totalMs) + (if (m.chunks > 0) "  ·  ~" + m.chunks + " pieces" else "") + (if (m.chunks > 0) "\nlongest wait between reads " + secs(m.maxReadGapMs) + "  ·  longest read-to-app-state delay " + secs(m.maxShowLagMs) else "") + (if (m.diag.isNotBlank()) "\n" + m.diag else "")
                            else -> ""
                        }
                        Text((if (m.fromUser) "you" else Ai.NAME) + timing, style = Mono.copy(color = C.dim, fontSize = 11.sp))
                        SelectionContainer {
                            Text(m.text.ifEmpty { "..." }, style = Mono.copy(color = if (m.fromUser) C.text else C.accent))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).border(1.dp, C.line, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (input.isEmpty()) Text("Message", style = Mono.copy(color = C.dim))
                BasicTextField(input, { input = it }, textStyle = Mono, cursorBrush = SolidColor(C.accent), modifier = Modifier.fillMaxWidth())
            }
            if (ai.generating) SmallButton("Stop reply") { ai.stopReply() }
            else SmallButton("Send", ready && input.isNotBlank()) { ai.send(input); input = "" }
        }
    }
}

private const val HARNESS_START = """proot-distro login --isolated ubuntu -- env -i HOME=/root PATH=/usr/local/bin:/usr/bin:/bin bash -c 'cd /root/ws && if node -e "require(\"net\").connect(8080,\"127.0.0.1\").on(\"connect\",()=>process.exit(0)).on(\"error\",()=>process.exit(1))"; then echo "PORT 8080 BUSY: an earlier test may still be running. Wait 2 minutes and run this again."; else exec dsh --profile web --no-open --host 127.0.0.1 --port 8080; fi'"""

private class Quick(val label: String, val confirm: Boolean, val note: String, val act: () -> Unit)

/**
 * Ready-made buttons for the commands Karim runs by hand. Each runs only when tapped; the ones that change things ask first.
 * Commands that keep running or ask questions open a Termux session, so progress and any link show there.
 * Nothing here deletes or resets anything. Not yet tried on his phone.
 */
@Composable
private fun QuickCommands(chat: ChatState, ai: AiState, onTasks: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Int?>(null) }
    var sent by remember { mutableStateOf("") }
    val items = listOf(
        Quick("Start Harness server", false, "Opens a Termux session that starts the server. The link it prints shows there; copy it to the Harness tab, paste it and tap Open.") { chat.run(RunRequest(HARNESS_START, true)) },
        Quick("Stop Harness server", false, "Opens the task list. Tap Stop next to the proot-distro line that runs dsh.") { onTasks() },
        Quick("Enter Ubuntu", false, "Opens an Ubuntu shell in a Termux session.") { chat.run(RunRequest(LinuxDesk.loginCommand("ubuntu"), true)) },
        Quick("Update Termux packages", true, "Runs pkg update and upgrade in a Termux session.") { chat.run(RunRequest("pkg update -y && pkg upgrade -y", true)) },
        Quick("Update Ubuntu packages", true, "Runs apt update and upgrade inside Ubuntu, in a Termux session.") { chat.run(RunRequest(LinuxDesk.inUbuntu("ubuntu", "apt update && apt upgrade -y"), true)) },
        Quick("Update Harness", true, "Installs the pinned Harness version 0.2.2-rc.5 inside Ubuntu, in a Termux session.") { chat.run(RunRequest(LinuxDesk.inUbuntu("ubuntu", "npm install -g @deepseek-ai/dsh@0.2.2-rc.5"), true)) },
        Quick("Show running tasks", false, "Opens the task list.") { onTasks() },
        Quick("Check status", false, "Read-only: lists installed systems and the CPU type. The answer shows in this chat.") { chat.run(RunRequest("proot-distro list; uname -m", false)) },
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (open) "Quick commands (hide)" else "Quick commands (show)", style = Mono.copy(color = C.accent, fontSize = 12.sp),
            modifier = Modifier.clickable { open = !open; confirm = null; sent = "" }.padding(vertical = 4.dp))
        if (open) {
            Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Linux status", style = Mono.copy(color = C.text, fontSize = 13.sp))
                val found = Linux.distros(ai.linuxInfo)
                val roots = Linux.roots(ai.linuxInfo)
                Text(if (ai.linuxInfo == null) "Not checked yet." else if (found.isNotEmpty()) "Found: " + found.joinToString { it.first } else "Nothing found. " + (if (roots.isEmpty()) "None of the 3 proot-distro folders exist, or the check printed nothing." else "Folders that exist: " + roots.joinToString() + ", but no system inside."), style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 14.sp))
                if (ai.linuxNote.isNotBlank()) Text(ai.linuxNote, style = Mono.copy(color = C.bad, fontSize = 11.sp, lineHeight = 14.sp))
                if (ai.linuxRaw.isNotBlank()) Text(ai.linuxRaw, style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
                SmallButton(if (ai.linuxBusy) "Checking..." else "Check Linux", !ai.linuxBusy) { ai.checkLinux() }
            }
                items.forEachIndexed { i, q ->
                    Column(Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(q.label, style = Mono.copy(color = C.text, fontSize = 13.sp))
                        Text(q.note, style = Mono.copy(color = C.dim, fontSize = 10.sp, lineHeight = 13.sp))
                        if (confirm == i) {
                            Text("This changes software. Run it?", style = Mono.copy(color = C.text, fontSize = 11.sp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallButton("Yes, run") { q.act(); confirm = null; sent = q.label + ": sent." }
                                SmallButton("Cancel") { confirm = null }
                            }
                        } else SmallButton("Run") { if (q.confirm) confirm = i else { q.act(); sent = q.label + ": sent." } }
                    }
                }
            }
            if (sent.isNotBlank()) Text(sent, style = Mono.copy(color = C.accent, fontSize = 11.sp))
        }
    }
}
