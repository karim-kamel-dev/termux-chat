package dev.karim.termuxchat.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * One HTTPS call to Groq. The host is a constant; callers pass a model and the key, never an address.
 * The key goes only into the Authorization header. It is never logged, stored here, or put in an error text.
 */
object GroqClient {
    const val BASE = "https://api.groq.com/openai/v1/chat/completions"
    /** Tests only: points at a local fake server. Null in the app. */
    @Volatile internal var testUrl: String? = null

    fun call(key: String, body: String, timeoutMs: Int = 60_000): Router.Outcome {
        val c = try {
            (URL(testUrl ?: BASE).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = timeoutMs; requestMethod = "POST"; doOutput = true; useCaches = false
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("User-Agent", "TermuxChat/0.1")
            }
        } catch (e: IOException) { return Router.Outcome.NetworkError }
        return try {
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            when {
                code == 200 -> Router.Outcome.Ok(c.inputStream.bufferedReader().use { it.readText() })
                code == 429 -> Router.Outcome.RateLimited(c.getHeaderField("retry-after")?.trim()?.toDoubleOrNull())
                code == 401 || code == 403 -> Router.Outcome.AuthError(code)
                code >= 500 -> Router.Outcome.ServerError(code)
                else -> Router.Outcome.BadReply("HTTP $code")
            }
        } catch (e: IOException) {
            Router.Outcome.NetworkError
        } finally {
            c.disconnect()
        }
    }
}
