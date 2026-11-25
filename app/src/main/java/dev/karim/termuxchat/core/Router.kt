package dev.karim.termuxchat.core

/**
 * Provider fallback with per-provider cooldown. Pure logic: the transport and the clock are passed in.
 * Cooldown rules: 429 waits the server's retry-after (default 20 s, at most 1 h); 5xx and network errors 45 s;
 * 401/403 15 min. The state survives restarts as plain text ("name=untilMillis" per line).
 * Providers that share one account share one quota. Listing three models of one account is fallback
 * between per-model limits only, not independent capacity.
 */
class Router(private val names: List<String>, private val now: () -> Long = { System.currentTimeMillis() }) {
    sealed class Result {
        data class Ok(val provider: String, val text: String) : Result()
        data class Wait(val untilMillis: Long) : Result()
        data class Failed(val errors: List<String>) : Result()
    }

    sealed class Outcome {
        data class Ok(val text: String) : Outcome()
        data class RateLimited(val retryAfterSeconds: Double?) : Outcome()
        data class ServerError(val code: Int) : Outcome()
        object NetworkError : Outcome()
        data class AuthError(val code: Int) : Outcome()
        data class BadReply(val why: String) : Outcome()
    }

    private val until = HashMap<String, Long>()

    fun cooldownUntil(name: String): Long = until[name] ?: 0L

    fun available(): List<String> = names.filter { cooldownUntil(it) <= now() }

    fun serialize(): String = until.entries.sortedBy { it.key }.joinToString("\n") { it.key + "=" + it.value }

    fun load(text: String) {
        until.clear()
        for (line in text.lines()) {
            val i = line.lastIndexOf('=')
            if (i <= 0) continue
            val k = line.substring(0, i)
            val v = line.substring(i + 1).trim().toLongOrNull() ?: continue
            if (k in names) until[k] = v
        }
    }

    private fun cool(name: String, seconds: Double) {
        until[name] = now() + (seconds * 1000).toLong()
    }

    /** Tries each available provider in order. [call] does one request to the named provider. */
    fun route(call: (String) -> Outcome): Result {
        val errors = ArrayList<String>()
        val avail = available()
        if (avail.isEmpty()) return Result.Wait(names.minOf { cooldownUntil(it) })
        for (n in avail) {
            when (val o = try { call(n) } catch (e: Exception) { Outcome.NetworkError }) {
                is Outcome.Ok -> return Result.Ok(n, o.text)
                is Outcome.RateLimited -> { cool(n, 1.0 + (o.retryAfterSeconds ?: 20.0).coerceIn(0.0, 3600.0)); errors.add("$n: rate limited") }
                is Outcome.ServerError -> { cool(n, 45.0); errors.add("$n: server error ${o.code}") }
                Outcome.NetworkError -> { cool(n, 45.0); errors.add("$n: network error") }
                is Outcome.AuthError -> { cool(n, 900.0); errors.add("$n: key rejected (${o.code})") }
                is Outcome.BadReply -> errors.add("$n: unusable reply: ${o.why}")
            }
        }
        return Result.Failed(errors)
    }
}
