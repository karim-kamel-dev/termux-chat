package dev.karim.termuxchat.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.karim.termuxchat.core.Ai
import dev.karim.termuxchat.core.Linux
import dev.karim.termuxchat.core.AiClient
import dev.karim.termuxchat.core.Session
import dev.karim.termuxchat.termux.Dispatch
import dev.karim.termuxchat.termux.TermuxResults
import dev.karim.termuxchat.termux.TermuxRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection

class AiState(app: Application, private val chatFn: (List<Ai.Msg>, Ai.Settings, () -> Boolean, (HttpURLConnection) -> Unit, (String) -> Unit) -> Unit = AiClient::chat) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, AiClient::chat)

    /** True when every reply update was applied on the main thread (checked by tests). */
    @Volatile var updatesOnMain = true
        private set

    /** Null until the first check finishes. */
    var server by mutableStateOf<Ai.Server?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    /** Time and raw result of the last check. */
    var lastCheck by mutableStateOf("")
        private set
    var note by mutableStateOf("")
        private set
    var scriptBusy by mutableStateOf(false)
        private set
    var generating by mutableStateOf(false)
        private set

    val messages = mutableStateListOf<Ai.Msg>()

    private val prefs = app.getSharedPreferences("termux_chat", 0)
    var settings by mutableStateOf(Ai.settingsFromJson(prefs.getString("ai_settings", null)))
        private set

    /** Milliseconds since the current reply was requested; ticks while generating. */
    var elapsedMs by mutableStateOf(0L)
        private set

    /** Milliseconds since the last piece of text (or since the request, before the first one). */
    var quietMs by mutableStateOf(0L)
        private set
    @Volatile private var lastPieceAt = 0L
    /** Diagnostics written on the IO thread at socket read time. */
    @Volatile private var ioReads = 0
    @Volatile private var ioLastReadAt = 0L
    var liveDiag by mutableStateOf("")
        private set
    private fun diagText(now: Long, applied: Int): String =
        "reads " + ioReads + " · applied to screen state " + applied + " · last read " + (if (ioReads == 0) "none yet" else secsText(now - ioLastReadAt) + " ago")
    private fun secsText(ms: Long) = String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)

    /** Returns null when saved, or a one-line error. */
    fun saveSettings(temperature: String, topP: String, topK: String, minP: String, repeat: String, maxTokens: String, system: String, threads: String, ctx: String): String? {
        val (st, err) = Ai.parseSettings(temperature, topP, topK, minP, repeat, maxTokens, system, threads, ctx)
        if (st == null) return err
        settings = st
        prefs.edit().putString("ai_settings", Ai.settingsToJson(st)).apply()
        return null
    }

    private val scriptIds = HashSet<String>()
    private val listIds = HashSet<String>()
    var models by mutableStateOf<List<String>?>(null)
    var modelsNote by mutableStateOf("")
    /** Read-only: lists .gguf files in the models folder. Never starts, stops or changes anything. */
    fun listModels() {
        if (scriptBusy) return
        modelsNote = "Looking..."
        when (val d = TermuxRunner.run(getApplication(), Ai.listModelsScript(), false, Session.HOME, logged = false)) {
            is Dispatch.Sent -> { listIds.add(d.executionId); scriptBusy = true }
            is Dispatch.Failed -> modelsNote = d.detail
        }
    }
    var linuxInfo by mutableStateOf<Map<String, String>?>(null)
    var linuxNote by mutableStateOf("")
    var linuxBusy by mutableStateOf(false)
        private set
    var linuxRaw by mutableStateOf("")
    private var linuxJob: Job? = null
    private val linuxIds = HashSet<String>()
    /** Read-only readiness check for Ubuntu. Installs, downloads and changes nothing. */
    fun checkLinux() {
        if (linuxBusy) return
        linuxNote = "Checking..."
        linuxRaw = ""
        when (val d = TermuxRunner.run(getApplication(), Linux.checkScript(), false, Session.HOME, logged = false)) {
            is Dispatch.Sent -> {
                linuxIds.add(d.executionId); linuxBusy = true
                linuxJob?.cancel()
                linuxJob = viewModelScope.launch {
                    delay(20000)
                    if (linuxBusy) {
                        linuxIds.clear(); linuxBusy = false
                        linuxNote = "No reply from Termux after 20 seconds. The command was sent but nothing came back."
                    }
                }
            }
            is Dispatch.Failed -> linuxNote = d.detail
        }
    }
    fun showLinuxForTest(m: Map<String, String>) { linuxInfo = m; linuxNote = "" }
    private var chatJob: Job? = null
    @Volatile private var conn: HttpURLConnection? = null

    init {
        viewModelScope.launch {
            TermuxResults.flow.collect { r ->
                if (linuxIds.remove(r.executionId)) {
                    val (out, _) = Session.split(r.stdout)
                    val m = Linux.parse(out)
                    linuxRaw = "output:\n" + out.trim().take(900) + "\nerrors:\n" + r.stderr.trim().take(400) + (r.error?.let { "\nfailure: $it" } ?: "")
                    linuxJob?.cancel()
                    linuxInfo = m; linuxBusy = false
                    linuxNote = r.error ?: if (m.isEmpty()) "The check printed nothing." + (if (r.stderr.isNotBlank()) " " + r.stderr.take(200) else "") else ""
                    return@collect
                }
                if (listIds.remove(r.executionId)) {
                    val (out, _) = Session.split(r.stdout)
                    val l = Ai.parseModelList(out)
                    models = l; scriptBusy = false
                    modelsNote = r.error ?: if (l.isEmpty()) "No .gguf files found in ~/llama.cpp/models." else ""
                    return@collect
                }
                if (scriptIds.remove(r.executionId)) {
                    val (out, _) = Session.split(r.stdout)
                    note = (out + (if (r.stderr.isNotBlank()) "\n" + r.stderr else "") + (r.error?.let { "\n$it" } ?: "")).trim()
                        .ifEmpty { "Termux finished with exit code ${r.exitCode}." }
                    scriptBusy = false
                }
            }
        }
    }

    /** For previews and tests only. */
    fun showForTest(s: Ai.Server, last: String = "") { server = s; lastCheck = last }

    fun check() {
        if (checking) return
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh(): Ai.Server {
        checking = true
        try {
            val (s, d) = withContext(Dispatchers.IO) { AiClient.status() }
            server = s
            lastCheck = "Checked at " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "\n" + d
            return s
        } catch (e: Throwable) {
            val s = Ai.Server.Unknown(e.javaClass.simpleName + ": " + (e.message ?: ""))
            server = s
            lastCheck = "Check failed: " + e.javaClass.simpleName + " " + (e.message ?: "")
            return s
        } finally {
            checking = false
        }
    }

    private fun runScript(script: String): Boolean {
        return when (val d = TermuxRunner.run(getApplication(), script, false, Session.HOME, logged = false)) {
            is Dispatch.Sent -> { scriptIds.add(d.executionId); scriptBusy = true; true }
            is Dispatch.Failed -> { note = d.detail; false }
        }
    }

    /** Starts the server only after a fresh check shows the port is free. */
    fun start() {
        if (scriptBusy || checking) return
        viewModelScope.launch {
            val s = refresh()
            if (s != Ai.Server.Free) { note = "Not started. " + Ai.describe(s); return@launch }
            note = "Starting..."
            if (!runScript(Ai.startScript(settings.ctx, settings.threads))) return@launch
            // Bounded wait for the model to load: at most about two minutes, loopback only.
            var tries = 0
            while (tries++ < 40) {
                delay(3000)
                val now = refresh()
                if (now is Ai.Server.Ours || now is Ai.Server.OtherModel || now is Ai.Server.Foreign) break
                if (!scriptBusy && now == Ai.Server.Free && tries > 3) break
            }
        }
    }

    fun stop() {
        if (scriptBusy) return
        note = "Checking that the server is the one this app started..."
        if (runScript(Ai.stopScript())) {
            viewModelScope.launch { delay(2500); refresh() }
        }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || generating) return
        if (server !is Ai.Server.Ours) { note = "Chat needs the ${Ai.NAME} server ready. Tap Check."; return }
        messages.add(Ai.Msg(true, t))
        val history = messages.toList()
        messages.add(Ai.Msg(false, ""))
        generating = true
        val st = settings
        val t0 = System.nanoTime()
        elapsedMs = 0; quietMs = 0; lastPieceAt = 0; ioReads = 0; ioLastReadAt = 0; liveDiag = ""
        fun ms() = (System.nanoTime() - t0) / 1_000_000
        val ticker = viewModelScope.launch { while (true) { delay(500); elapsedMs = ms(); quietMs = elapsedMs - lastPieceAt; liveDiag = diagText(elapsedMs, messages.lastOrNull()?.chunks ?: 0) } }
        // The network read runs on an IO thread and only hands pieces over a channel.
        // Every change to what is on screen is made here on the main thread.
        val pieces = kotlinx.coroutines.channels.Channel<Pair<String, Long>>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val reader = viewModelScope.launch(Dispatchers.IO) {
            val me = this
            try {
                chatFn(history, st, { me.isActive }, { conn = it }) { val at = ms(); ioReads++; ioLastReadAt = at; pieces.trySend(it to at) }
                pieces.close()
            } catch (e: Throwable) {
                pieces.close(e)
            }
        }
        chatJob = viewModelScope.launch {
            try {
                var prevRead = 0L
                for ((piece, readAt) in pieces) {
                    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) updatesOnMain = false
                    lastPieceAt = ms()
                    val i = messages.lastIndex
                    val m = messages[i]
                    messages[i] = m.copy(text = m.text + piece, firstMs = m.firstMs ?: ms(), chunks = m.chunks + 1,
                        maxReadGapMs = maxOf(m.maxReadGapMs, readAt - prevRead), maxShowLagMs = maxOf(m.maxShowLagMs, ms() - readAt))
                    prevRead = readAt
                }
            } catch (e: Throwable) {
                if (!stopRequested && e !is kotlinx.coroutines.CancellationException) {
                    val i = messages.lastIndex
                    messages[i] = messages[i].copy(text = messages[i].text + "\n[error: " + (e.message ?: e.javaClass.simpleName) + "]")
                }
            } finally {
                reader.cancel()
                val i = messages.lastIndex
                if (i >= 0) messages[i] = messages[i].copy(totalMs = ms(), diag = (if (stopRequested) "stopped by you at " else "ended at ") + secsText(ms()) + " · " + diagText(ms(), messages[i].chunks))
                ticker.cancel()
                conn = null
                stopRequested = false
                generating = false
            }
        }
    }

    @Volatile private var stopRequested = false

    /** Stops the reply being written. The server itself keeps running. */
    fun stopReply() {
        stopRequested = true
        val c = conn
        viewModelScope.launch(Dispatchers.IO) { runCatching { c?.disconnect() } }
        chatJob?.cancel()
    }

    fun clearChat() { if (!generating) messages.clear() }
}
