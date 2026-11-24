package dev.karim.termuxchat.core

import org.json.JSONArray
import org.json.JSONObject

/** The user's own llama-server setup, exactly as he gave it. Nothing here is discovered or downloaded. */
object Ai {
    const val NAME = "qwin 1.5b"
    const val HOST = "127.0.0.1"
    const val PORT = 8080
    const val CTX = 2048
    const val BASE = "http://$HOST:$PORT"
    const val MODEL_FILE = "qwen1.5b.gguf"

    // Paths relative to $HOME (his command uses /data/data/com.termux/files/home/...).
    const val BIN_REL = "llama.cpp/build/bin/llama-server"
    const val MODEL_REL = "llama.cpp/models/$MODEL_FILE"

    const val STATE_DIR = "\$HOME/.cache/termux-chat"

    private const val FIXED = "--host $HOST --port $PORT"

    /** Launch options the user may change. Blank means his original command. Values are range-checked numbers only. */
    fun launchArgs(ctx: Int?, threads: Int?): String {
        val c = (ctx ?: CTX).coerceIn(256, 8192)
        return "-c $c" + (if (threads != null) " -t ${threads.coerceIn(1, 32)}" else "")
    }

    private fun prelude(args: String): String =
        "D=\"$STATE_DIR\"; BIN=\"\$HOME/$BIN_REL\"; M=\"\$HOME/$MODEL_REL\"; umask 077; mkdir -p \"\$D\"\n" +
            "EXPECT=\"\$BIN -m \$M $FIXED $args \"\n" +
            // true when the recorded pid is alive, has the recorded start time, and runs exactly the command line this app recorded for it
            "owned() { [ -f \"\$D/llama.pid\" ] || return 1; read -r p st < \"\$D/llama.pid\"; [ -n \"\$p\" ] && [ -d \"/proc/\$p\" ] || return 1; " +
            "[ \"\$(awk '{print \$22}' \"/proc/\$p/stat\" 2>/dev/null)\" = \"\$st\" ] || return 1; " +
            "REC=\$(cat \"\$D/llama.cmd\" 2>/dev/null); case \"\$REC\" in \"\$BIN -m \$M $FIXED \"*) ;; *) return 1;; esac; " +
            "[ \"\$(tr '\\0' ' ' < \"/proc/\$p/cmdline\" 2>/dev/null)\" = \"\$REC\" ]; }\n"

    /**
     * Starts the server once. Refuses if our own earlier start is still alive, or the files are missing.
     * The app also checks the port first; this script never touches other processes.
     * With no options this is exactly his original command.
     */
    fun startScript(ctx: Int? = null, threads: Int? = null): String {
        val args = launchArgs(ctx, threads)
        return prelude(args) +
            "[ -x \"\$BIN\" ] || { echo \"refused: llama-server not found at \$BIN\"; exit 3; }\n" +
            "[ -f \"\$M\" ] || { echo \"refused: model file not found at \$M\"; exit 3; }\n" +
            "if owned; then echo \"refused: already started by this app (pid \$p)\"; exit 3; fi\n" +
            "rm -f \"\$D/llama.pid\" \"\$D/llama.cmd\"\n" +
            "nohup setsid \"\$BIN\" -m \"\$M\" $FIXED $args > \"\$D/llama.log\" 2>&1 < /dev/null &\n" +
            "p=\$!; sleep 1\n" +
            "if [ -d \"/proc/\$p\" ] && [ \"\$(tr '\\0' ' ' < \"/proc/\$p/cmdline\" 2>/dev/null)\" = \"\$EXPECT\" ]; then " +
            "printf '%s' \"\$EXPECT\" > \"\$D/llama.cmd\"; echo \"\$p \$(awk '{print \$22}' \"/proc/\$p/stat\")\" > \"\$D/llama.pid\"; echo \"started pid \$p with: $args\"; " +
            "else echo \"refused: server did not stay up. Last log lines:\"; tail -n 8 \"\$D/llama.log\" 2>/dev/null; exit 4; fi"
    }

    /** Stops only a server this app started and that is verifiably still the same process. Otherwise does nothing. */
    fun stopScript(): String = prelude("") +
        "if [ ! -f \"\$D/llama.pid\" ]; then echo \"refused: this app has no record of starting a server. Nothing was stopped.\"; exit 3; fi\n" +
        "if ! owned; then rm -f \"\$D/llama.pid\" \"\$D/llama.cmd\"; echo \"not running (the recorded process is gone or is not our server). Nothing was stopped.\"; exit 3; fi\n" +
        "kill -TERM \"\$p\"; i=0; while [ \$i -lt 20 ] && [ -d \"/proc/\$p\" ]; do sleep 0.25; i=\$((i+1)); done\n" +
        "if [ -d \"/proc/\$p\" ]; then echo \"asked pid \$p to stop, still running\"; exit 5; else rm -f \"\$D/llama.pid\" \"\$D/llama.cmd\"; echo \"stopped pid \$p\"; fi"

    // ---- probing ----

    /** One HTTP answer, or a connection failure (code null). */
    data class Probe(val code: Int?, val body: String = "", val refused: Boolean = false, val error: String? = null)

    sealed interface Server {
        /** Nothing is listening on the port. Safe to start. */
        data object Free : Server
        /** The port answers "loading model". Cannot tell whose it is until it is ready. */
        data object Loading : Server
        /** llama.cpp server with the file name from the launch command. */
        data class Ours(val modelPath: String) : Server
        /** llama.cpp server serving some other model file. */
        data class OtherModel(val modelPath: String) : Server
        /** Something answers on the port that is not recognisable as llama.cpp. */
        data class Foreign(val note: String) : Server
        /** Could not tell (timeout, odd error). Never start in this state. */
        data class Unknown(val note: String) : Server
    }

    fun classify(health: Probe, props: Probe?): Server {
        if (health.code == null) {
            return if (health.refused) Server.Free else Server.Unknown(health.error ?: "no answer")
        }
        if (health.code == 503 && health.body.contains("Loading model")) return Server.Loading
        if (health.code == 200 && (health.body.contains("\"status\"") && health.body.contains("ok"))) {
            if (props?.code != 200) return Server.Foreign("it answers /health but not /props")
            val o = runCatching { JSONObject(props.body) }.getOrNull() ?: return Server.Foreign("unreadable /props")
            if (!o.has("total_slots") && !o.has("default_generation_settings")) return Server.Foreign("/props does not look like llama.cpp")
            val path = o.optString("model_path", "")
            return if (path.substringAfterLast('/') == MODEL_FILE) Server.Ours(path) else Server.OtherModel(path.ifEmpty { "unknown model file" })
        }
        return Server.Foreign("it answered HTTP ${health.code} on /health")
    }

    private fun one(path: String, p: Probe): String = when {
        p.code != null -> "$path: HTTP ${p.code}" + (if (p.body.isNotBlank()) " " + p.body.replace(Regex("\\s+"), " ").take(120) else "")
        p.refused -> "$path: connection refused"
        else -> "$path: ${p.error ?: "no answer"}"
    }

    /** Raw facts of one check, shown under the status so a re-check is never silent. */
    fun detail(health: Probe, props: Probe?): String =
        one("/health", health) + (if (props != null) "\n" + one("/props", props).take(160) + "\n" + templateInfo(props) else "")

    // ---- model files (read-only listing; the app never starts anything) ----

    /** Read-only: prints the names of the .gguf files in the models folder, one per line. Starts nothing. */
    fun listModelsScript(): String = "for f in \"\$HOME\"/llama.cpp/models/*.gguf \"\$HOME\"/llama.cpp/models/*.GGUF; do [ -f \"\$f\" ] && printf '%s\\n' \"\${f##*/}\"; done; true"
    /** File names from the listing. Spaces and other ordinary characters are fine (the command quotes them). A name containing a line break cannot be listed. */
    fun parseModelList(out: String): List<String> = out.lines().map { it.trim('\r') }
        .filter { it.isNotBlank() && it.length <= 200 && !it.startsWith(".") && !it.contains('/') && it.none { c -> c.isISOControl() } && it.lowercase().endsWith(".gguf") }
        .distinct().sorted()
    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"
    /** The command to paste into Termux for one listed file, same shape as the user's own, with the file name shell-quoted. Null for a name that cannot be quoted safely. */
    fun launchCommand(file: String): String? =
        if (file.isBlank() || file.contains('/') || file.any { it.isISOControl() } || !file.lowercase().endsWith(".gguf")) null
        else "\$HOME/$BIN_REL -m \"\$HOME\"/llama.cpp/models/${shq(file)} --host $HOST --port $PORT -c $CTX"

    /** Read-only diagnostic from GET /props: does the server expose a chat template, and which end/begin tokens does it name. Says nothing about runtime behaviour. */
    fun templateInfo(props: Probe?): String {
        if (props?.code != 200) return "template: /props not available"
        val o = runCatching { JSONObject(props.body) }.getOrNull() ?: return "template: /props unreadable"
        val t = if (o.has("chat_template") && !o.isNull("chat_template")) o.optString("chat_template") else ""
        val toks = listOf("bos_token", "eos_token").filter { o.has(it) && !o.isNull(it) }.joinToString(", ") { it + "=" + o.optString(it).take(30) }
        val head = if (t.isBlank()) "template: not shown by /props" else "template: " + t.length + " chars, starts: " + t.take(200).replace('\n', ' ')
        return head + (if (toks.isNotEmpty()) "\ntokens: $toks" else "\ntokens: not shown by /props")
    }

    /** Karim's wording for the default instruction. Shown and editable in Settings; sent first in every chat. */
    const val DEFAULT_SYSTEM = "Answer directly and practically, without introductions, apologies or disclaimers. Focus on realistic, direct advice. Keep points ordered and short."

    /** One short, plain line for the status bar. Technical detail stays behind a tap. */
    fun friendly(s: Server?, checking: Boolean): String = when {
        checking -> "Checking..."
        s == null -> "Not checked yet. Press Check."
        s == Server.Free -> "Server is stopped. Start it in Termux, then press Check."
        s == Server.Loading -> "Loading the model, wait a moment."
        s is Server.Ours -> "Ready."
        s is Server.OtherModel -> "A server is running with a different model."
        else -> "Cannot reach the model server."
    }

    fun describe(s: Server): String = when (s) {
        Server.Free -> "Not running. Nothing is listening on port $PORT. Start it in Termux, then Check."
        Server.Loading -> "Port $PORT says: loading model. Wait a moment, then Check."
        is Server.Ours -> "Ready. llama-server with $MODEL_FILE."
        is Server.OtherModel -> "A llama-server is running on port $PORT, but with a different model file (${s.modelPath.substringAfterLast('/')}). Not touched."
        is Server.Foreign -> "Port $PORT is used by something else (${s.note}). Not touched."
        is Server.Unknown -> "Could not tell what is on port $PORT (${s.note}). Not touched."
    }

    // ---- chat ----

    data class Msg(val fromUser: Boolean, val text: String, val firstMs: Long? = null, val totalMs: Long? = null, val chunks: Int = 0,
        /** Diagnostics: longest wait between two socket reads (before the app sees text), and longest delay between a read and the text being applied on screen. */
        val maxReadGapMs: Long = 0, val maxShowLagMs: Long = 0, val diag: String = "")

    /**
     * Settings sent with each chat request (null = let the server use its own default) and options used only
     * when THIS app starts the server. Defaults reproduce what the app did before: max_tokens 400, nothing else set.
     */
    data class Settings(
        val temperature: Double? = null, val topP: Double? = null, val topK: Int? = null, val minP: Double? = null,
        val repeatPenalty: Double? = null, val maxTokens: Int = 400, val system: String = DEFAULT_SYSTEM,
        val threads: Int? = null, val ctx: Int? = null,
    )

    /** Parse the text fields. Blank = default. Returns the settings or a one-line error naming the field. */
    fun parseSettings(temperature: String, topP: String, topK: String, minP: String, repeat: String, maxTokens: String, system: String, threads: String, ctx: String): Pair<Settings?, String?> {
        fun d(name: String, v: String, lo: Double, hi: Double): Pair<Double?, String?> {
            val t = v.trim(); if (t.isEmpty()) return null to null
            val x = t.toDoubleOrNull() ?: return null to "$name must be a number"
            return if (x in lo..hi) x to null else null to "$name must be between $lo and $hi"
        }
        fun i(name: String, v: String, lo: Int, hi: Int): Pair<Int?, String?> {
            val t = v.trim(); if (t.isEmpty()) return null to null
            val x = t.toIntOrNull() ?: return null to "$name must be a whole number"
            return if (x in lo..hi) x to null else null to "$name must be between $lo and $hi"
        }
        val a = d("Temperature", temperature, 0.0, 2.0); val b = d("Top-p", topP, 0.0, 1.0); val c = i("Top-k", topK, 0, 1000)
        val e = d("Min-p", minP, 0.0, 1.0); val f = d("Repeat penalty", repeat, 0.5, 2.0); val g = i("Max reply length", maxTokens, 1, 2048)
        val h = i("Threads", threads, 1, 32); val k = i("Context", ctx, 256, 8192)
        listOf(a.second, b.second, c.second, e.second, f.second, g.second, h.second, k.second).firstOrNull { it != null }?.let { return null to it }
        return Settings(a.first, b.first, c.first, e.first, f.first, g.first ?: 400, system.trim().take(1000), h.first, k.first) to null
    }

    fun settingsToJson(s: Settings): String = JSONObject().apply {
        s.temperature?.let { put("temperature", it) }; s.topP?.let { put("top_p", it) }; s.topK?.let { put("top_k", it) }
        s.minP?.let { put("min_p", it) }; s.repeatPenalty?.let { put("repeat_penalty", it) }; put("max_tokens", s.maxTokens)
        put("system", s.system); s.threads?.let { put("threads", it) }; s.ctx?.let { put("ctx", it) }
    }.toString()

    fun settingsFromJson(j: String?): Settings {
        val o = runCatching { JSONObject(j ?: "") }.getOrNull() ?: return Settings()
        fun dd(k: String) = if (o.has(k) && !o.isNull(k)) o.optDouble(k).takeIf { !it.isNaN() } else null
        fun ii(k: String) = if (o.has(k) && !o.isNull(k)) o.optInt(k) else null
        return Settings(dd("temperature"), dd("top_p"), ii("top_k"), dd("min_p"), dd("repeat_penalty"), ii("max_tokens") ?: 400, o.optString("system", DEFAULT_SYSTEM), ii("threads"), ii("ctx"))
    }

    /** Keep the newest messages that fit in about [maxChars], always including the last one. Context is only $CTX tokens. */
    fun trim(history: List<Msg>, maxChars: Int = 3000): List<Msg> {
        val out = ArrayDeque<Msg>()
        var used = 0
        for (m in history.asReversed()) {
            if (out.isNotEmpty() && used + m.text.length > maxChars) break
            out.addFirst(m); used += m.text.length
        }
        return out.toList()
    }

    fun requestJson(history: List<Msg>, st: Settings = Settings()): String {
        val arr = JSONArray()
        if (st.system.isNotBlank()) arr.put(JSONObject().put("role", "system").put("content", st.system))
        trim(history).forEach { arr.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text)) }
        return JSONObject().put("messages", arr).put("stream", true).put("max_tokens", st.maxTokens).apply {
            st.temperature?.let { put("temperature", it) }; st.topP?.let { put("top_p", it) }; st.topK?.let { put("top_k", it) }
            st.minP?.let { put("min_p", it) }; st.repeatPenalty?.let { put("repeat_penalty", it) }
        }.toString()
    }

    /** Result of one SSE line. */
    sealed interface Sse {
        data class Text(val s: String) : Sse
        data object Done : Sse
        data object Skip : Sse
    }

    fun parseSse(line: String): Sse {
        if (!line.startsWith("data:")) return Sse.Skip
        val d = line.removePrefix("data:").trim()
        if (d == "[DONE]") return Sse.Done
        val o = runCatching { JSONObject(d) }.getOrNull() ?: return Sse.Skip
        val ch = o.optJSONArray("choices")?.optJSONObject(0) ?: return Sse.Skip
        val delta = ch.optJSONObject("delta") ?: return Sse.Skip
        // The first chunk carries "content": null. org.json's optString turns that into the text "null".
        if (!delta.has("content") || delta.isNull("content")) return Sse.Skip
        val c = delta.optString("content", "")
        return if (c.isEmpty()) Sse.Skip else Sse.Text(c)
    }
}
