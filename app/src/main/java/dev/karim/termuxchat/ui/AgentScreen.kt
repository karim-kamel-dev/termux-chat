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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.karim.termuxchat.core.Agent

private val QUICK = listOf(
    "List my home folder" to "List the files in my home folder and tell me what is there.",
    "Disk space" to "Run df -h and tell me how much space is free.",
    "Read notes" to "Read the file notes.txt in my home folder and summarise it.",
)

@Composable
private fun Btn(label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val col = if (!enabled) C.dim else if (danger) C.bad else C.accent
    Text(
        label, style = Mono.copy(color = col, fontSize = 13.sp),
        modifier = Modifier.border(1.dp, col, RoundedCornerShape(8.dp)).clickable(enabled = enabled) { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
fun AgentScreen(agent: AgentState) {
    var input by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    var keyText by remember { mutableStateOf("") }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Agent", style = Mono.copy(color = C.accent, fontSize = 15.sp))
        Text(
            "Model: Groq online (task-relevant file contents are sent there). File tools stay in the Termux home folder (links are checked, but this is not a sandbox). A command runs only after you tap Yes, and then it is NOT limited to any folder.",
            style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp),
        )
        Text(
            (if (agent.hasKey) "Key: saved on this phone" else "Key: not set (open Settings)") + "   Steps: up to ${agent.maxSteps}",
            style = Mono.copy(color = if (agent.hasKey) C.accent else C.bad, fontSize = 12.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (settings) "Close settings" else "Settings") { settings = !settings }
            Btn("Copy log", enabled = agent.lastLog.isNotEmpty()) { clip.setText(androidx.compose.ui.text.AnnotatedString(agent.lastLog)) }
        }
        if (settings) {
            Column(Modifier.fillMaxWidth().border(1.dp, C.dim, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Groq key (stays on this phone, never shown again)", style = Mono.copy(color = C.text, fontSize = 12.sp))
                BasicTextField(
                    value = keyText, onValueChange = { keyText = it }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = Mono.copy(color = C.text, fontSize = 13.sp), cursorBrush = SolidColor(C.accent),
                    modifier = Modifier.fillMaxWidth().border(1.dp, C.dim, RoundedCornerShape(6.dp)).padding(8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Save key", enabled = keyText.isNotBlank()) { if (agent.saveKey(keyText)) keyText = "" }
                    Btn("Remove key", enabled = agent.hasKey, danger = true) { agent.removeKey() }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Max steps: ${agent.maxSteps}", style = Mono.copy(color = C.text, fontSize = 12.sp))
                    Btn("-", enabled = agent.maxSteps > 1) { agent.setSteps(agent.maxSteps - 1) }
                    Btn("+", enabled = agent.maxSteps < 20) { agent.setSteps(agent.maxSteps + 1) }
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (agent.steps.isEmpty() && !agent.running) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Try one:", style = Mono.copy(color = C.dim, fontSize = 12.sp))
                        QUICK.forEach { (label, task) -> Btn(label) { input = task } }
                    }
                }
            }
            items(agent.steps) { st -> StepRow(st) }
            if (agent.result.isNotEmpty()) item {
                SelectionContainer {
                    Text(agent.result, style = Mono.copy(color = C.text, fontSize = 13.sp, lineHeight = 18.sp),
                        modifier = Modifier.fillMaxWidth().background(C.bg).border(1.dp, C.accent, RoundedCornerShape(8.dp)).padding(10.dp))
                }
            }
        }
        if (agent.running) Text("Stop does not kill a command that is already running in Termux. It only prevents further steps.", style = Mono.copy(color = C.dim, fontSize = 11.sp))
        if (agent.status.isNotEmpty()) Text(agent.status, style = Mono.copy(color = C.dim, fontSize = 12.sp))
        val sv = agent.saved
        if (sv != null && !agent.running) {
            Column(Modifier.fillMaxWidth().border(1.dp, C.accent, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Unfinished run saved on this phone:", style = Mono.copy(color = C.text, fontSize = 12.sp))
                Text(sv.task, style = Mono.copy(color = C.accent, fontSize = 12.sp))
                Text(
                    "It can contain file contents the agent read. Resume continues it only when you tap. " +
                        (if (sv.unansweredCalls > 0) "A step was interrupted: it may or may not have run and it will NOT be run again, so check first. " else "") +
                        "Every command still needs its own Yes.",
                    style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Resume") { agent.resume() }
                    Btn("Delete saved run", danger = true) { agent.discard() }
                }
            }
        }
        val p = agent.pending
        if (p != null) {
            Column(Modifier.fillMaxWidth().border(1.dp, C.bad, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The agent wants to run this in Termux:", style = Mono.copy(color = C.text, fontSize = 12.sp))
                SelectionContainer { Text(p, style = Mono.copy(color = C.accent, fontSize = 13.sp)) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Yes, run it") { agent.answer(true) }
                    Btn("No", danger = true) { agent.answer(false) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).border(1.dp, C.dim, RoundedCornerShape(8.dp)).padding(10.dp)) {
                if (input.isEmpty()) Text("Give the agent a task", style = Mono.copy(color = C.dim, fontSize = 13.sp))
                BasicTextField(value = input, onValueChange = { input = it }, textStyle = Mono.copy(color = C.text, fontSize = 13.sp),
                    cursorBrush = SolidColor(C.accent), modifier = Modifier.fillMaxWidth())
            }
            if (agent.running) Btn("Stop after this step", danger = true) { agent.stopRun() }
            else Btn("Run", enabled = input.isNotBlank()) { agent.start(input) }
        }
    }
}

@Composable
private fun StepRow(st: Agent.Step) {
    Column(Modifier.fillMaxWidth().border(1.dp, if (st.ok) C.dim else C.bad, RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("${st.n}. ${st.tool}" + if (st.ok) "" else "  (failed)", style = Mono.copy(color = if (st.ok) C.accent else C.bad, fontSize = 12.sp))
        if (st.input.isNotEmpty()) Text(st.input, style = Mono.copy(color = C.text, fontSize = 12.sp))
        Text(st.result.take(600), style = Mono.copy(color = C.dim, fontSize = 11.sp, lineHeight = 15.sp))
    }
}
