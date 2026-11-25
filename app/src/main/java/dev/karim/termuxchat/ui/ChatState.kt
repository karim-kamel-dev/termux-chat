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
import dev.karim.termuxchat.core.Tasks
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
        val startedAt: Long = 0,
        val finishedAt: Long = 0,
        /** Live tail of the running command's output, fetched on demand. Not stored. */
        val live: String? = null,
        val liveAge: Long? = null,
        val liveState: String? = null,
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

    private val pending: MutableMap<String, String>

    /** poll executionId -> true while a poll is waiting for its answer */
    private val polling = HashSet<String>()

    var tasks by mutableStateOf<List<Tasks.Proc>?>(null)
    var tasksNote by mutableStateOf("")
    var tasksBusy by mutableStateOf(false)
        private set
    /** Processes already asked to stop once; a second, stronger stop is offered only for these. */
    val stopAsked = mutableStateListOf<Long>()
    private val taskListIds = HashSet<String>()
    private val taskStopIds = HashSet<String>()

    /** Read-only: what is running in Termux right now. */
    fun listTasks() {
        if (tasksBusy) return
        tasksNote = "Looking..."
        when (val d = TermuxRunner.run(getApplication(), Tasks.listScript(), false, Session.HOME, logged = false)) {
            is Dispatch.Sent -> { taskListIds.add(d.executionId); tasksBusy = true }
            is Dispatch.Failed -> tasksNote = d.detail
        }
    }

    /** One tap by the user on one listed process. The script re-checks that it is still the same command. */
    fun stopTask(p: Tasks.Proc, force: Boolean) {
        if (tasksBusy) return
        tasksNote = "Asking process ${p.pid} to stop..."
        when (val d = TermuxRunner.run(getApplication(), Tasks.stopScript(p, force), false, Session.HOME, logged = false)) {
            is Dispatch.Sent -> { taskStopIds.add(d.executionId); tasksBusy = true; if (!stopAsked.contains(p.pid)) stopAsked.add(p.pid) }
            is Dispatch.Failed -> tasksNote = d.detail
        }
    }

    /** Ask Termux for the live tail of a running command's log. Read-only; at most one poll in flight per command. */
    fun poll(outId: String) {
        val execId = pending.entries.firstOrNull { it.value == outId }?.key ?: return
        if (polling.any { pending[it] == "poll:$outId" }) return
        val d = TermuxRunner.run(getApplication(), Session.pollCommand(execId), false, Session.HOME, logged = false)
        if (d is Dispatch.Sent) { pending[d.executionId] = "poll:$outId"; polling.add(d.executionId) }
    }

    private fun persist() = Transcript.save(prefs, items.toList(), pending.filterValues { !it.startsWith("poll:") }, cwd)

    init {
        val loaded = Transcript.load(prefs)
        items.addAll(loaded.items)
        pending = loaded.pending
        // Drop routing for outputs that no longer exist.
        pending.values.retainAll(items.map { it.id }.toSet())
        viewModelScope.launch {
            TermuxResults.flow.collect { r ->
                if (taskListIds.remove(r.executionId)) {
                    val listing = Session.split(r.stdout).first
                    val l = Tasks.parse(listing)
                    tasks = l; tasksBusy = false
                    stopAsked.removeAll { pid -> l.none { it.pid == pid } }
                    tasksNote = r.error ?: if (l.isEmpty()) "Nothing is running in Termux that this app can see." else Tasks.truncatedCount(listing).let { n -> if (n > 0) "Showing the first ${Tasks.MAX_LISTED} processes. $n more are not shown." else "" }
                    return@collect
                }
                if (taskStopIds.remove(r.executionId)) {
                    tasksNote = (Session.split(r.stdout).first + (r.error?.let { "\n$it" } ?: "")).trim().ifEmpty { "Termux finished with exit code ${r.exitCode}." }
                    tasksBusy = false
                    viewModelScope.launch { delay(1500); listTasks() }
                    return@collect
                }
                // The receiver may already have stored this result while the app was away.
                val st = Transcript.State(items, pending, null)
                polling.remove(r.executionId)
                if (Transcript.apply(st, r, System.currentTimeMillis())) {
                    st.cwd?.let { cwd = it }
                    persist()
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                val now = System.currentTimeMillis()
                var changed = false
                items.forEachIndexed { i, it ->
                    if (it is Item.Output && it.running) {
                        val n = Transcript.runningNote(it.startedAt, now)
                        if (n != null && n != it.note) { items[i] = it.copy(note = n); changed = true }
                    }
                }
                if (changed) persist()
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
                    items.add(Item.Notice(UUID.randomUUID().toString(),
                        "Opened in a Termux session. Progress and any questions show there; this chat shows no output for it."))
                } else {
                    val outId = UUID.randomUUID().toString()
                    pending[d.executionId] = outId
                    items.add(Item.Output(outId, "", null, running = true, startedAt = System.currentTimeMillis()))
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
        persist()
    }

    private fun rememberHistory(cmd: String) {
        history = (listOf(cmd) + history.filter { it != cmd }).take(50)
        prefs.edit().putString("history", history.joinToString("\u0000")).apply()
    }

    fun clear() {
        val keep = Transcript.clearKeepingRecentRunning(items.toList(), System.currentTimeMillis())
        items.clear()
        items.addAll(keep)
        persist()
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
