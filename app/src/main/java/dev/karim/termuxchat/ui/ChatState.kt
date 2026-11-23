package dev.karim.termuxchat.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.karim.termuxchat.core.ButtonJson
import dev.karim.termuxchat.core.RunRequest
import dev.karim.termuxchat.core.Session
import dev.karim.termuxchat.core.Shell
import dev.karim.termuxchat.core.UserButton
import dev.karim.termuxchat.termux.Dispatch
import dev.karim.termuxchat.termux.Reason
import dev.karim.termuxchat.termux.TermuxResults
import dev.karim.termuxchat.termux.TermuxRunner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface Item {
    val id: String

    data class Command(override val id: String, val text: String, val terminal: Boolean) : Item
    data class Output(
        override val id: String,
        val text: String,
        val exitCode: Int?,
        val running: Boolean,
        val note: String? = null,
    ) : Item

    data class Notice(override val id: String, val text: String) : Item
}

const val MAX_OUTPUT_CHARS = 20_000

class ChatState(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("termux_chat", 0)

    val items = mutableStateListOf<Item>()
    var buttons by mutableStateOf(ButtonJson.fromJson(prefs.getString("buttons", null)))
        private set
    var permissionMissing by mutableStateOf(false)
    var history: List<String> = prefs.getString("history", "").orEmpty().split('\u0000').filter { it.isNotBlank() }
        private set

    var cwd by mutableStateOf(prefs.getString("cwd", Session.HOME) ?: Session.HOME)
        private set

    private val pending = HashMap<String, String>() // executionId -> output item id

    init {
        viewModelScope.launch {
            TermuxResults.flow.collect { r ->
                val outId = pending.remove(r.executionId) ?: return@collect
                val (out, newDir) = Session.split(r.stdout)
                if (newDir != null) { cwd = newDir; prefs.edit().putString("cwd", newDir).apply() }
                val body = buildString {
                    append(Shell.stripAnsi(out))
                    if (r.stderr.isNotBlank()) {
                        if (isNotEmpty() && !endsWith("\n")) append('\n')
                        append(Shell.stripAnsi(r.stderr))
                    }
                    if (!r.error.isNullOrBlank()) {
                        if (isNotEmpty() && !endsWith("\n")) append('\n')
                        append(r.error)
                    }
                }.trimEnd()
                val clipped = if (body.length > MAX_OUTPUT_CHARS) {
                    "[... earlier output cut ...]\n" + body.takeLast(MAX_OUTPUT_CHARS)
                } else body
                replace(outId) { Item.Output(outId, clipped, r.exitCode, running = false) }
            }
        }
    }

    private fun replace(id: String, f: (Item.Output) -> Item.Output) {
        val i = items.indexOfFirst { it.id == id }
        if (i >= 0) (items[i] as? Item.Output)?.let { items[i] = f(it) }
    }

    fun refreshPermission() {
        permissionMissing = !TermuxRunner.hasPermission(getApplication())
    }

    fun run(req: RunRequest) {
        val ctx = getApplication<Application>()
        rememberHistory(req.command)
        items.add(Item.Command(UUID.randomUUID().toString(), req.command, req.terminal))
        when (val d = TermuxRunner.run(ctx, req.command, req.terminal, cwd)) {
            is Dispatch.Sent -> {
                if (req.terminal) {
                    items.add(Item.Notice(UUID.randomUUID().toString(), "Opened in a Termux session."))
                } else {
                    val outId = UUID.randomUUID().toString()
                    pending[d.executionId] = outId
                    items.add(Item.Output(outId, "", null, running = true))
                    viewModelScope.launch {
                        delay(20_000)
                        if (pending.containsKey(d.executionId)) {
                            replace(outId) {
                                it.copy(note = "Still waiting. A long command may be fine. If nothing ever comes back, check Setup (?).")
                            }
                        }
                    }
                }
            }
            is Dispatch.Failed -> {
                refreshPermission()
                val hint = when (d.reason) {
                    Reason.TERMUX_MISSING -> "Install Termux first (F-Droid or GitHub build)."
                    Reason.PERMISSION -> "Allow \"Run commands in Termux\" for this app, then try again."
                    Reason.REFUSED -> "Termux refused it. Open Setup (?) and check allow-external-apps."
                }
                items.add(Item.Notice(UUID.randomUUID().toString(), "${d.detail} $hint"))
            }
        }
    }

    private fun rememberHistory(cmd: String) {
        history = (listOf(cmd) + history.filter { it != cmd }).take(50)
        prefs.edit().putString("history", history.joinToString("\u0000")).apply()
    }

    fun clear() {
        items.clear()
        pending.clear()
    }

    fun saveButton(b: UserButton) {
        val list = buttons.toMutableList()
        val i = list.indexOfFirst { it.id == b.id }
        if (i >= 0) list[i] = b else list.add(b)
        applyButtons(list)
    }

    fun deleteButton(id: String) = applyButtons(buttons.filter { it.id != id })

    private fun applyButtons(list: List<UserButton>) {
        buttons = list
        prefs.edit().putString("buttons", ButtonJson.toJson(list)).apply()
    }
}
