package dev.karim.termuxchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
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
import dev.karim.termuxchat.core.Ai

enum class Page(val label: String) { TERMUX("Termux"), AI("AI"), LINUX("Linux") }

/** Three plain pages. Pages organise the app; each one says where its commands actually run. */
@Composable
fun Root(chat: ChatState, ai: AiState, onRequestPermission: () -> Unit, initial: Page = Page.TERMUX) {
    var page by rememberSaveable { mutableStateOf(initial) }
    Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Page.values().forEach { p ->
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
                Page.TERMUX -> ChatScreen(chat, onRequestPermission)
                Page.AI -> AiScreen(ai)
                Page.LINUX -> LinuxScreen()
            }
        }
    }
}

@Composable
fun LinuxScreen() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Linux", style = Mono.copy(color = C.accent, fontSize = 15.sp))
        Text("Not set up yet.", style = Mono.copy(color = C.text))
        Text(
            "No Linux is installed, and nothing is downloaded from here.\nWhen you install a light one in Termux, this page will be connected to it. Until then there is nothing to run.",
            style = Mono.copy(color = C.dim),
        )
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

@Composable
fun AiScreen(ai: AiState) {
    var input by remember { mutableStateOf("") }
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
            Text(
                if (ai.checking) "Checking..." else if (s == null) "Not checked yet." else Ai.describe(s),
                style = Mono.copy(color = if (ready) C.accent else C.text, fontSize = 12.sp, lineHeight = 16.sp),
            )
            if (ai.lastCheck.isNotBlank()) Text(ai.lastCheck, style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp))
            if (ai.note.isNotBlank()) Text(ai.note, style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Check", !ai.checking) { ai.check() }
                SmallButton("Start", s == Ai.Server.Free && !ai.scriptBusy && !ai.checking) { ai.start() }
                SmallButton("Stop", !ai.scriptBusy) { ai.stop() }
                SmallButton("Clear chat", !ai.generating && ai.messages.isNotEmpty()) { ai.clearChat() }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (ai.messages.isEmpty()) {
                Text(
                    if (ready) "Ask ${Ai.NAME} something." else "Start the server, then ask. Stop only stops a server started from this app.",
                    style = Mono.copy(color = C.dim), modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ai.messages.size) { i ->
                    val m = ai.messages[i]
                    Column(Modifier.fillMaxWidth()) {
                        Text(if (m.fromUser) "you" else Ai.NAME, style = Mono.copy(color = C.dim, fontSize = 11.sp))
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
            if (ai.generating) SmallButton("Stop") { ai.stopReply() }
            else SmallButton("Send", ready && input.isNotBlank()) { ai.send(input); input = "" }
        }
    }
}
