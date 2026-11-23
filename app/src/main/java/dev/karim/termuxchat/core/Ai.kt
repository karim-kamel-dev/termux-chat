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

    /** Exact command line the server is started with, as the kernel reports it (args separated by single spaces). */
    private const val ARGS = "-m \"\$M\" --host $HOST --port $PORT -c $CTX"

    private const val PRELUDE =
        "D=\"$STATE_DIR\"; BIN=\"\$HOME/$BIN_REL\"; M=\"\$HOME/$MODEL_REL\"; umask 077; mkdir -p \"\$D\"\n" +
            "EXPECT=\"\$BIN -m \$M --host $HOST --port $PORT -c $CTX \"\n" +
            // true when the recorded pid is alive, has the recorded start time, and runs exactly our command line
            "owned() { [ -f \"\$D/llama.pid\" ] || return 1; read -r p st < \"\$D/llama.pid\"; [ -n \"\$p\" ] && [ -d \"/proc/\$p\" ] || return 1; " +
            "[ \"\$(awk '{print \$22}' \"/proc/\$p/stat\" 2>/dev/null)\" = \"\$st\" ] || return 1; " +
            "[ \"\$(tr '\\0' ' ' < \"/proc/\$p/cmdline\" 2>/dev/null)\" = \"\$EXPECT\" ]; }\n"

    /**
     * Starts the server once. Refuses if our own earlier start is still alive, or the files are missing.
     * The app also checks the port first; this script never touches other processes.
     */
    fun startScript(): String = PRELUDE +
        "[ -x \"\$BIN\" ] || { echo \"refused: llama-server not found at \$BIN\"; exit 3; }\n" +
        "[ -f \"\$M\" ] || { echo \"refused: model file not found at \$M\"; exit 3; }\n" +
        "if owned; then echo \"refused: already started by this app (pid \$p)\"; exit 3; fi\n" +
        "rm -f \"\$D/llama.pid\"\n" +
        "nohup setsid \"\$BIN\" $ARGS > \"\$D/llama.log\" 2>&1 < /dev/null &\n" +
        "p=\$!; sleep 1\n" +
        "if [ -d \"/proc/\$p\" ] && [ \"\$(tr '\\0' ' ' < \"/proc/\$p/cmdline\" 2>/dev/null)\" = \"\$EXPECT\" ]; then " +
        "echo \"\$p \$(awk '{print \$22}' \"/proc/\$p/stat\")\" > \"\$D/llama.pid\"; echo \"started pid \$p\"; " +
        "else echo \"refused: server did not stay up. Last log lines:\"; tail -n 8 \"\$D/llama.log\" 2>/dev/null; exit 4; fi"

    /** Stops only a server this app started and that is verifiably still the same process. Otherwise does nothing. */
    fun stopScript(): String = PRELUDE +
        "if [ ! -f \"\$D/llama.pid\" ]; then echo \"refused: this app has no record of starting a server. Nothing was stopped.\"; exit 3; fi\n" +
        "if ! owned; then rm -f \"\$D/llama.pid\"; echo \"not running (the recorded process is gone or is not our server). Nothing was stopped.\"; exit 3; fi\n" +
        "kill -TERM \"\$p\"; i=0; while [ \$i -lt 20 ] && [ -d \"/proc/\$p\" ]; do sleep 0.25; i=\$((i+1)); done\n" +
        "if [ -d \"/proc/\$p\" ]; then echo \"asked pid \$p to stop, still running\"; exit 5; else rm -f \"\$D/llama.pid\"; echo \"stopped pid \$p\"; fi"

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
        one("/health", health) + (if (props != null) "\n" + one("/props", props).take(160) else "")

    fun describe(s: Server): String = when (s) {
        Server.Free -> "Not running. Nothing is listening on port $PORT. Press Start, or start it in Termux, then Check."
        Server.Loading -> "Port $PORT says: loading model. Wait a moment, then Check."
        is Server.Ours -> "Ready. llama-server with $MODEL_FILE."
        is Server.OtherModel -> "A llama-server is running on port $PORT, but with a different model file (${s.modelPath.substringAfterLast('/')}). Not touched."
        is Server.Foreign -> "Port $PORT is used by something else (${s.note}). Not touched."
        is Server.Unknown -> "Could not tell what is on port $PORT (${s.note}). Not touched."
    }

    // ---- chat ----

    data class Msg(val fromUser: Boolean, val text: String)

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

    fun requestJson(history: List<Msg>, maxTokens: Int = 400): String {
        val arr = JSONArray()
        trim(history).forEach { arr.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text)) }
        return JSONObject().put("messages", arr).put("stream", true).put("max_tokens", maxTokens).toString()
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
        val c = ch.optJSONObject("delta")?.optString("content", "") ?: ""
        return if (c.isEmpty()) Sse.Skip else Sse.Text(c)
    }
}
