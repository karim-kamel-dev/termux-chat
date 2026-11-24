package dev.karim.termuxchat.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.karim.termuxchat.core.Danger
import dev.karim.termuxchat.core.Interactive
import dev.karim.termuxchat.core.LibCommand
import dev.karim.termuxchat.core.Library
import dev.karim.termuxchat.core.Param
import dev.karim.termuxchat.core.RunRequest
import dev.karim.termuxchat.core.Session
import dev.karim.termuxchat.core.Shell
import dev.karim.termuxchat.core.UserButton
import java.util.UUID

/** A command that may still need parameters and/or confirmation before it runs. */
data class Pending(
    val title: String,
    val template: String,
    val params: List<Param>,
    val confirm: Boolean,
    val terminal: Boolean,
)

fun pendingOf(c: LibCommand) = Pending(c.title, c.template, c.params, c.confirm, c.terminal)
fun pendingOf(b: UserButton) =
    Pending(b.name, b.command, Shell.paramNames(b.command).map { Param(it, it) }, false, b.terminal)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(state: ChatState, onRequestPermission: () -> Unit, initialSheet: Boolean = false) {
    var input by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var confirmFor by remember { mutableStateOf<RunRequest?>(null) }
    var showLibrary by remember { mutableStateOf(initialSheet) }
    var editing by remember { mutableStateOf<UserButton?>(null) }
    var showHelp by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    fun submit(p: Pending, values: Map<String, String>) {
        try {
            val cmd = Shell.fill(p.template, values)
            val req = RunRequest(cmd, p.terminal || Interactive.looksInteractive(cmd))
            if (p.confirm || Danger.needsConfirm(cmd)) confirmFor = req else state.run(req)
        } catch (e: Throwable) {
            state.items.add(Item.Notice(UUID.randomUUID().toString(), "Could not prepare the command: " + e.javaClass.simpleName + " " + (e.cause?.toString() ?: e.message ?: "")))
        }
    }

    fun start(p: Pending) {
        if (p.params.isEmpty()) submit(p, emptyMap()) else pending = p
    }

    LaunchedEffect(state.items.size, state.items.lastOrNull()) {
        if (state.items.isNotEmpty()) list.scrollToItem(state.items.size - 1)
    }

    Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("termux  " + Session.short(state.cwd), style = Mono.copy(color = C.accent, fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("clear", style = Mono.copy(color = C.dim), modifier = Modifier.clickable { state.clear() }.padding(8.dp))
            Text("?", style = Mono.copy(color = C.dim), modifier = Modifier.clickable { showHelp = true }.padding(8.dp))
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (state.items.isEmpty()) {
                Text(
                    "Type a command, or tap a button.\nNothing is interpreted. What you type is what runs.",
                    style = Mono.copy(color = C.dim),
                    modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn(state = list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.items, key = { it.id }) { item -> ItemView(item, onPoll = { state.poll(it) }) }
            }
        }
        if (state.permissionMissing) {
            Text(
                "Permission to run commands in Termux is off. Tap here to allow.",
                style = Mono.copy(color = C.bad, fontSize = 12.sp),
                modifier = Modifier.fillMaxWidth().clickable { onRequestPermission() }.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.buttons, key = { it.id }) { b ->
                Chip(b.name, onClick = { start(pendingOf(b)) }, onLong = { editing = b })
            }
            item { Chip("+", onClick = { editing = UserButton(UUID.randomUUID().toString(), "", "") }) }
            item { Chip("Library", accent = true, onClick = { showLibrary = true }) }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).border(1.dp, C.line, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("$", style = Mono.copy(color = C.accent))
                Box(Modifier.padding(start = 8.dp).weight(1f)) {
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        textStyle = Mono,
                        cursorBrush = SolidColor(C.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp),
                    )
                    if (input.isEmpty()) Text("command", style = Mono.copy(color = C.dim))
                }
            }
            Text(
                "Run",
                style = Mono.copy(color = C.bg, fontSize = 15.sp),
                modifier = Modifier
                    .background(C.accent, RoundedCornerShape(10.dp))
                    .clickable(enabled = input.isNotBlank()) {
                        val cmd = input.trim()
                        input = ""
                        submit(Pending(cmd, cmd, emptyList(), false, false), emptyMap())
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }

    if (showLibrary) LibrarySheet(
        onDismiss = { showLibrary = false },
        onPick = { showLibrary = false; start(pendingOf(it)) },
        onStar = { c ->
            state.saveButton(UserButton(UUID.randomUUID().toString(), c.title, c.template, c.terminal))
        },
        history = state.history,
        onHistory = { showLibrary = false; input = it },
    )

    pending?.let { p -> ParamDialog(p, onDismiss = { pending = null }) { values -> pending = null; submit(p, values) } }

    confirmFor?.let { r ->
        AlertDialog(
            onDismissRequest = { confirmFor = null },
            containerColor = C.panel,
            title = { Text("Run this?", style = Mono.copy(color = C.bad, fontSize = 16.sp)) },
            text = { Text(r.command, style = Mono) },
            confirmButton = { TextButton({ confirmFor = null; state.run(r) }) { Text("Run", color = C.bad) } },
            dismissButton = { TextButton({ confirmFor = null }) { Text("Cancel", color = C.dim) } },
        )
    }

    editing?.let { b ->
        ButtonDialog(
            b,
            isNew = state.buttons.none { it.id == b.id },
            onDismiss = { editing = null },
            onSave = { state.saveButton(it); editing = null },
            onDelete = { state.deleteButton(b.id); editing = null },
        )
    }

    if (showHelp) HelpDialog { showHelp = false }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chip(label: String, accent: Boolean = false, onClick: () -> Unit, onLong: (() -> Unit)? = null) {
    Text(
        label,
        style = Mono.copy(color = if (accent) C.accent else C.text, fontSize = 13.sp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .border(1.dp, if (accent) C.accent else C.line, RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun ItemView(item: Item, onPoll: (String) -> Unit = {}) {
    when (item) {
        is Item.Command -> Text(
            "$ ${item.text}" + if (item.terminal) "   [terminal]" else "",
            style = Mono.copy(color = C.accent),
        )
        is Item.Notice -> Text(item.text, style = Mono.copy(color = C.bad, fontSize = 13.sp))
        is Item.Output -> {
            var open by remember(item.id) { mutableStateOf(false) }
            // While the details are open on a running command, refresh the live tail every few seconds.
            LaunchedEffect(open, item.running) {
                while (open && item.running) {
                    onPoll(item.id)
                    kotlinx.coroutines.delay(4000)
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    if (item.running && item.text.isEmpty()) Text("waiting for result...", style = Mono.copy(color = C.dim))
                    if (item.text.isNotEmpty()) {
                        val fold = !item.running && !open && Fold.needs(item.text)
                        if (fold) {
                            val (hidden, body) = Fold.preview(item.text)
                            Text(
                                "... $hidden earlier lines hidden. Tap the arrow for the full output.",
                                style = Mono.copy(color = C.dim, fontSize = 12.sp),
                            )
                            SelectionContainer { Text(body, style = Mono) }
                        } else {
                            SelectionContainer { Text(item.text, style = Mono) }
                        }
                    }
                    if (!item.running && item.text.isEmpty()) Text("(no output)", style = Mono.copy(color = C.dim))
                    item.exitCode?.let {
                        if (it != 0) Text("exit $it", style = Mono.copy(color = C.bad, fontSize = 12.sp))
                    }
                    item.note?.let { Text(it, style = Mono.copy(color = C.dim, fontSize = 12.sp)) }
                }
                Text(
                    if (open) "\u2304" else "\u203A",
                    style = Mono.copy(color = C.dim, fontSize = 20.sp),
                    modifier = Modifier.clickable { open = !open }.padding(start = 12.dp, end = 4.dp, bottom = 4.dp),
                )
            }
            if (open) Details(item)
        }
    }
}

@Composable
private fun Details(item: Item.Output) {
    Column(
        modifier = Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val small = Mono.copy(color = C.dim, fontSize = 12.sp)
        for (line in Details.lines(item)) Text(line, style = small)
        if (item.running) {
            item.liveState?.let { Text(it, style = small) }
            item.live?.let { SelectionContainer { Text(it, style = Mono.copy(fontSize = 12.sp)) } }
            if (item.live == null && item.liveState == null) Text("Reading live output...", style = small)
        }
    }
}

/** Plain-text facts shown in the details panel. Kept apart from the UI so it can be tested. */
object Details {
    fun lines(item: Item.Output, now: Long = System.currentTimeMillis()): List<String> {
        val out = ArrayList<String>()
        if (item.running) {
            if (item.startedAt > 0) out.add("Running for " + dur((now - item.startedAt) / 1000))
            item.liveAge?.let {
                out.add(if (it < 10) "Output is arriving now." else "Last output " + dur(it) + " ago. Quiet for a while is normal for downloads and installs, but it can also mean a stuck step.")
            }
        } else {
            val code = item.exitCode
            out.add(if (code == null) "Finished, exit code not reported." else if (code == 0) "Finished OK (exit 0)." else "Finished with exit $code.")
            if (item.startedAt > 0 && item.finishedAt >= item.startedAt) out.add("Took " + dur((item.finishedAt - item.startedAt) / 1000))
        }
        return out
    }

    fun dur(s: Long): String = if (s < 90) "${s}s" else if (s < 5400) "${s / 60} min" else "${s / 3600} h ${(s % 3600) / 60} min"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySheet(
    onDismiss: () -> Unit,
    onPick: (LibCommand) -> Unit,
    onStar: (LibCommand) -> Unit,
    history: List<String>,
    onHistory: (String) -> Unit,
) {
    var cat by remember { mutableStateOf(Library.categories.first()) }
    var starred by remember { mutableStateOf(setOf<String>()) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.panel) {
        Column(Modifier.padding(bottom = 16.dp)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Library.categories + "History") { c ->
                    Chip(c, accent = c == cat, onClick = { cat = c })
                }
            }
            LazyColumn(Modifier.heightIn(max = 460.dp).padding(top = 8.dp)) {
                if (cat == "History") {
                    if (history.isEmpty()) item { Text("Nothing yet.", style = Mono.copy(color = C.dim), modifier = Modifier.padding(16.dp)) }
                    items(history) { h ->
                        Text(h, style = Mono, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { onHistory(h) }.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                } else items(Library.inCategory(cat)) { c ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.title, style = Mono.copy(color = if (c.confirm) C.bad else C.text))
                            Text(c.template, style = Mono.copy(color = C.dim, fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            if (c.title in starred) "saved" else "+ button",
                            style = Mono.copy(color = C.dim, fontSize = 12.sp),
                            modifier = Modifier.clickable { onStar(c); starred = starred + c.title }.padding(8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun fieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = C.bg, unfocusedContainerColor = C.bg,
    focusedTextColor = C.text, unfocusedTextColor = C.text,
    focusedIndicatorColor = C.accent, unfocusedIndicatorColor = C.line,
    focusedLabelColor = C.accent, unfocusedLabelColor = C.dim, cursorColor = C.accent,
)

@Composable
private fun ParamDialog(p: Pending, onDismiss: () -> Unit, onRun: (Map<String, String>) -> Unit) {
    val values = remember { mutableStateOf(p.params.associate { it.name to it.default }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.panel,
        title = { Text(p.title, style = Mono.copy(fontSize = 16.sp)) },
        text = { ParamBody(p, values.value) { values.value = it } },
        confirmButton = { TextButton({ onRun(values.value) }) { Text("Run", color = C.accent) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = C.dim) } },
    )
}

@Composable
private fun ButtonDialog(b: UserButton, isNew: Boolean, onDismiss: () -> Unit, onSave: (UserButton) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(b.name) }
    var cmd by remember { mutableStateOf(b.command) }
    var term by remember { mutableStateOf(b.terminal) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.panel,
        title = { Text(if (isNew) "New button" else "Edit button", style = Mono.copy(fontSize = 16.sp)) },
        text = { ButtonBody(name, cmd, term, { name = it }, { cmd = it }, { term = it }) },
        confirmButton = {
            TextButton(onClick = { onSave(b.copy(name = name.trim(), command = cmd.trim(), terminal = term)) }, enabled = name.isNotBlank() && cmd.isNotBlank()) {
                Text("Save", color = C.accent)
            }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onDelete) { Text("Delete", color = C.bad) }
                TextButton(onDismiss) { Text("Cancel", color = C.dim) }
            }
        },
    )
}

@Composable
private fun HelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.panel,
        title = { Text("Setup", style = Mono.copy(fontSize = 16.sp)) },
        text = {
            Text(
                "1. In Termux run:\n" +
                    "f=\"\$HOME/.termux/termux.properties\"; mkdir -p \"\$HOME/.termux\"; touch \"\$f\"; if grep -qE '^[#[:space:]]*allow-external-apps' \"\$f\"; then sed -i -E '0,/^[#[:space:]]*allow-external-apps.*/s//allow-external-apps=true/' \"\$f\"; sed -i -E '0,/^allow-external-apps=true\$/!{/^[#[:space:]]*allow-external-apps/d}' \"\$f\"; else echo 'allow-external-apps=true' >> \"\$f\"; fi; termux-reload-settings\n\n" +
                    "2. Allow \"Run commands in Termux\" for this app when asked (or in Android app permissions).\n\n" +
                    "3. Commands run with bash -lc in your home folder. Editors and other interactive programs open a Termux session instead.",
                style = Mono.copy(fontSize = 13.sp),
            )
        },
        confirmButton = { TextButton(onDismiss) { Text("OK", color = C.accent) } },
    )
}

@Composable
internal fun ParamBody(p: Pending, values: Map<String, String>, onChange: (Map<String, String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        p.params.forEach { prm ->
            OutlinedTextField(
                value = values[prm.name].orEmpty(),
                onValueChange = { onChange(values + (prm.name to it)) },
                label = { Text(prm.label) },
                singleLine = true,
                textStyle = Mono,
                colors = fieldColors(),
            )
        }
        Text(Shell.fill(p.template, values), style = Mono.copy(color = C.dim, fontSize = 12.sp))
    }
}

@Composable
internal fun ButtonBody(name: String, cmd: String, term: Boolean, onName: (String) -> Unit, onCmd: (String) -> Unit, onTerm: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, onName, label = { Text("Name") }, singleLine = true, textStyle = Mono, colors = fieldColors())
        OutlinedTextField(cmd, onCmd, label = { Text("Command") }, textStyle = Mono, colors = fieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false))
        Text("Use {name} in the command to ask for a value each time.", style = Mono.copy(color = C.dim, fontSize = 12.sp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(term, onTerm)
            Text("Open in a Termux session", style = Mono.copy(fontSize = 13.sp))
        }
    }
}
