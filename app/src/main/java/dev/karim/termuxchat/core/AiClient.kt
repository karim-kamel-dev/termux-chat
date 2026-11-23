package dev.karim.termuxchat.core

import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** HTTP to the local model server only. The address is a constant; no caller can pass a host. */
object AiClient {
    /** Tests only: replaces the loopback port (never the host). Null in the app. */
    @Volatile internal var testPort: Int? = null
    private fun base(): String = testPort?.let { "http://127.0.0.1:$it" } ?: Ai.BASE

    private fun open(path: String): HttpURLConnection {
        require(path.startsWith("/"))
        return (URL(base() + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            connectTimeout = 2000
            useCaches = false
        }
    }

    fun probe(path: String): Ai.Probe = try {
        val c = open(path).apply { readTimeout = 4000 }
        val code = c.responseCode
        val stream = if (code in 200..399) c.inputStream else c.errorStream
        val body = stream?.bufferedReader()?.use { it.readText().take(20_000) }.orEmpty()
        c.disconnect()
        Ai.Probe(code, body)
    } catch (e: ConnectException) {
        Ai.Probe(null, refused = e.message.orEmpty().contains("refused", true) || e.message.orEmpty().contains("ECONNREFUSED"), error = e.message)
    } catch (e: Throwable) {
        Ai.Probe(null, error = e.javaClass.simpleName + ": " + (e.message ?: ""))
    }

    fun status(): Pair<Ai.Server, String> {
        val h = probe("/health")
        val p = if (h.code == 200) probe("/props") else null
        return Ai.classify(h, p) to Ai.detail(h, p)
    }

    /** Streams the reply; [onText] gets each piece. Throws on failure. [onOpen] hands over the connection so Stop can close it. */
    fun chat(history: List<Ai.Msg>, settings: Ai.Settings, isActive: () -> Boolean, onOpen: (HttpURLConnection) -> Unit, onText: (String) -> Unit) {
        val c = open("/v1/chat/completions").apply {
            readTimeout = 180_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        onOpen(c)
        try {
            c.outputStream.use { it.write(Ai.requestJson(history, settings).toByteArray()) }
            val code = c.responseCode
            if (code != 200) error("HTTP $code " + (c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(300)))
            c.inputStream.bufferedReader().use { r ->
                while (isActive()) {
                    val line = r.readLine() ?: break
                    when (val s = Ai.parseSse(line)) {
                        is Ai.Sse.Text -> onText(s.s)
                        Ai.Sse.Done -> break
                        Ai.Sse.Skip -> {}
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }
}
