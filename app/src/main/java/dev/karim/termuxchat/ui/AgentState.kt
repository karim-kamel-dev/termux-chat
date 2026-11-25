package dev.karim.termuxchat.ui

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import dev.karim.termuxchat.core.Agent
import dev.karim.termuxchat.core.AgentStore
import dev.karim.termuxchat.core.AgentWire
import dev.karim.termuxchat.core.GroqClient
import dev.karim.termuxchat.core.Router
import dev.karim.termuxchat.core.SecretStore
import dev.karim.termuxchat.termux.TermuxEnv
import dev.karim.termuxchat.termux.TermuxRunner
import java.io.File
import java.util.concurrent.CompletableFuture

/**
 * Runs the agent loop on a background thread. The model is Groq online (key kept on this phone); every file
 * and command action runs in Termux. A command only runs after the user taps Yes: the loop blocks on [answer].
 */
class AgentState(
    app: Application,
    private val envOverride: Agent.Env? = null,
    private val modelOverride: ((List<Agent.Turn>) -> Agent.Reply)? = null,
) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, null, null)

    val steps = mutableStateListOf<Agent.Step>()
    var running by mutableStateOf(false); private set
    var result by mutableStateOf(""); private set
    var status by mutableStateOf(""); private set
    /** The exact command waiting for a yes or no, or null. */
    var pending by mutableStateOf<String?>(null); private set
    var hasKey by mutableStateOf(false); private set
    var maxSteps by mutableStateOf(8)
    var lastLog by mutableStateOf(""); private set
    /** A saved, unfinished run that the user may resume by tapping Resume. Nothing resumes by itself. */
    var saved by mutableStateOf<AgentStore.Summary?>(null); private set

    // App-private folder. The saved run can contain file contents the agent read, so it is deleted when a run finishes or on Discard.
    private val store = AgentStore(File(app.filesDir, "agent"))
    private val prefs = app.getSharedPreferences("termux_chat", 0)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stop = false
    @Volatile private var gate: CompletableFuture<Boolean>? = null
    private val router = Router(listOf("openai/gpt-oss-20b", "openai/gpt-oss-120b")).also { it.load(prefs.getString("agent_router", "") ?: "") }

    init {
        hasKey = modelOverride != null || SecretStore.has(app)
        saved = try { store.summary() } catch (e: Exception) { null }
        maxSteps = prefs.getInt("agent_max_steps", 8).coerceIn(1, 20)
    }

    private fun ui(f: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) f() else main.post(f) }

    fun saveKey(k: String): Boolean {
        val t = k.trim()
        if (t.length < 20 || t.any { it.isWhitespace() }) { status = "That does not look like a key. Nothing saved."; return false }
        return try { SecretStore.save(getApplication(), t); hasKey = true; status = "Key saved on this phone."; true }
        catch (e: Exception) { status = "Could not save the key here."; false }
    }

    fun removeKey() { SecretStore.clear(getApplication()); hasKey = false; status = "Key removed." }

    fun setSteps(n: Int) { maxSteps = n.coerceIn(1, 20); prefs.edit().putInt("agent_max_steps", maxSteps).apply() }

    /** The user's answer to the pending command. */
    fun answer(yes: Boolean) { val g = gate; pending = null; g?.complete(yes) }

    fun stopRun() { stop = true; answer(false) }

    /** Throws away the saved run. */
    fun discard() { if (running) return; store.clear(); saved = null; status = "Saved run deleted." }

    /** Explicit, manual. Continues the saved conversation; a call that has no saved result is NOT run again. Every command still needs its own Yes. */
    fun resume() {
        if (running) return
        val turns = store.load()
        if (turns == null) { store.clear(); saved = null; status = "The saved run is damaged or unreadable. Nothing was run."; return }
        launch("", turns)
    }

    fun start(task: String) {
        if (running || task.isBlank()) return
        if (saved != null) { status = "There is a saved run. Resume it or delete it first."; return }
        launch(task, null)
    }

    private fun launch(task: String, resumeTurns: List<Agent.Turn>?) {
        val key = if (modelOverride != null) "" else SecretStore.load(getApplication())
        if (modelOverride == null && key.isNullOrEmpty()) { status = "Add your Groq key in Settings first."; return }
        steps.clear(); result = ""; status = "Working..."; running = true; stop = false; lastLog = ""
        val env = envOverride ?: TermuxEnv(getApplication())
        val model: (List<Agent.Turn>) -> Agent.Reply = modelOverride ?: { turns ->
            val r = router.route { name -> GroqClient.call(key!!, AgentWire.request(name, turns, true)) }
            prefs.edit().putString("agent_router", router.serialize()).apply()
            when (r) {
                is Router.Result.Ok -> AgentWire.parse(r.text)
                is Router.Result.Wait -> throw IllegalStateException("Rate limited. Try again in " + ((r.untilMillis - System.currentTimeMillis()) / 1000 + 1) + " s.")
                is Router.Result.Failed -> throw IllegalStateException(r.errors.joinToString("; ").take(250))
            }
        }
        Thread {
            val o = Agent.run(
                task, Agent.Settings(listOf(TermuxRunner.HOME), maxSteps), env, model,
                confirm = { cmd ->
                    val f = CompletableFuture<Boolean>(); gate = f
                    ui { pending = cmd }
                    try { f.get() } catch (e: Exception) { false }
                },
                stopped = { stop },
                onStep = { st -> ui { steps.add(st) } },
                resume = resumeTurns,
                onTurns = { t -> store.save(t) },
            )
            // Finished runs are deleted. An unfinished one is kept so it can be resumed by hand; if keeping it fails, say so.
            var keepNote = ""
            val keep = try {
                if (o.end == Agent.End.DONE) { store.clear(); null } else { if (o.turns.isNotEmpty()) store.save(o.turns); store.summary() }
            } catch (e: Exception) { keepNote = " (Could not save this run for Resume.)"; null }
            val log = Agent.logText(o)
            ui {
                running = false; pending = null; lastLog = log; saved = keep
                result = o.text
                status = when (o.end) {
                    Agent.End.DONE -> "Done."
                    Agent.End.MAX_STEPS -> "Stopped: reached the step limit."
                    Agent.End.STOPPED -> "Stopped."
                    Agent.End.MODEL_ERROR -> "Stopped: the model kept sending unusable replies."
                    Agent.End.MODEL_FAILED -> "Stopped: " + o.text
                } + keepNote
            }
        }.start()
    }
}
