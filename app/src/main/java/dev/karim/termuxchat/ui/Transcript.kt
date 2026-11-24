package dev.karim.termuxchat.ui

import android.content.SharedPreferences
import dev.karim.termuxchat.core.Session
import dev.karim.termuxchat.core.Shell
import dev.karim.termuxchat.termux.TermuxResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * The chat transcript and the "which output is waiting for which command" routing, stored in
 * SharedPreferences so a result that arrives after the app was closed or recreated still lands
 * in the right place.
 */
object Transcript {
    const val MAX_ITEMS = 60
    const val MAX_OUTPUT_CHARS = 20_000

    data class State(val items: MutableList<Item>, val pending: MutableMap<String, String>, var cwd: String?)

    fun toJson(items: List<Item>): String {
        val arr = JSONArray()
        items.takeLast(MAX_ITEMS).forEach {
            val o = JSONObject().put("id", it.id)
            when (it) {
                is Item.Command -> o.put("k", "c").put("text", it.text).put("terminal", it.terminal)
                is Item.Notice -> o.put("k", "n").put("text", it.text)
                is Item.Output -> o.put("k", "o").put("text", it.text).put("running", it.running)
                    .put("started", it.startedAt).put("finished", it.finishedAt).put("note", it.note ?: JSONObject.NULL)
                    .put("exit", it.exitCode ?: JSONObject.NULL)
            }
            arr.put(o)
        }
        return arr.toString()
    }

    fun fromJson(json: String?): List<Item> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                val id = o.getString("id")
                when (o.getString("k")) {
                    "c" -> Item.Command(id, o.getString("text"), o.optBoolean("terminal"))
                    "o" -> Item.Output(
                        id, o.optString("text"),
                        if (o.isNull("exit")) null else o.getInt("exit"),
                        o.optBoolean("running"),
                        if (o.isNull("note")) null else o.getString("note"),
                        o.optLong("started"),
                        o.optLong("finished"),
                    )
                    else -> Item.Notice(id, o.optString("text"))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun pendingToJson(p: Map<String, String>): String {
        val o = JSONObject()
        p.forEach { (k, v) -> o.put(k, v) }
        return o.toString()
    }

    fun pendingFromJson(json: String?): MutableMap<String, String> {
        val m = HashMap<String, String>()
        if (json.isNullOrBlank()) return m
        try {
            val o = JSONObject(json)
            o.keys().forEach { m[it] = o.getString(it) }
        } catch (_: Exception) {
        }
        return m
    }

    fun load(prefs: SharedPreferences): State = State(
        fromJson(prefs.getString("items", null)).toMutableList(),
        pendingFromJson(prefs.getString("pending", null)),
        null,
    )

    fun save(prefs: SharedPreferences, items: List<Item>, pending: Map<String, String>, cwd: String? = null) {
        val e = prefs.edit().putString("items", toJson(items)).putString("pending", pendingToJson(pending))
        if (cwd != null) e.putString("cwd", cwd)
        e.apply()
    }

    /** Put a finished result into its waiting output. Returns false if nothing was waiting for it. */
    fun apply(state: State, r: TermuxResult, now: Long = 0): Boolean {
        val outId = state.pending.remove(r.executionId) ?: return false
        if (outId.startsWith("poll:")) return applyPoll(state, outId.removePrefix("poll:"), r)
        val (out, newDir) = Session.split(r.stdout)
        if (newDir != null) state.cwd = newDir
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
        val clipped = if (body.length > MAX_OUTPUT_CHARS) "[... earlier output cut ...]\n" + body.takeLast(MAX_OUTPUT_CHARS) else body
        val i = state.items.indexOfFirst { it.id == outId }
        if (i >= 0) {
            val old = state.items[i] as? Item.Output
            state.items[i] = Item.Output(outId, clipped, r.exitCode, running = false, startedAt = old?.startedAt ?: 0, finishedAt = now)
        }
        return true
    }

    private fun applyPoll(state: State, outId: String, r: TermuxResult): Boolean {
        val i = state.items.indexOfFirst { it.id == outId }
        val old = state.items.getOrNull(i) as? Item.Output ?: return true
        if (!old.running) return true
        val p = Session.parsePoll(r.stdout)
        state.items[i] = if (p == null) {
            old.copy(live = null, liveAge = null, liveState = "No live output available for this command. It may have started before live details existed, or it has just ended.")
        } else {
            old.copy(live = p.second, liveAge = p.first, liveState = null)
        }
        return true
    }

    /** "clear" must not drop a command that is still running, or its result would have nowhere to go. */
    fun clearKeepingRunning(items: List<Item>): List<Item> {
        val keep = HashSet<String>()
        items.forEachIndexed { i, it ->
            if (it is Item.Output && it.running) {
                keep.add(it.id)
                if (i > 0 && items[i - 1] is Item.Command) keep.add(items[i - 1].id)
            }
        }
        return items.filter { it.id in keep }
    }

    fun runningNote(startedAt: Long, now: Long): String? {
        val s = (now - startedAt) / 1000
        if (startedAt <= 0 || s < 20) return null
        val t = if (s < 90) "${s}s" else "${s / 60} min"
        return "No result yet ($t). The app is only waiting for Termux to report back; it may still be running or may have ended. Tap the arrow for its log, or open Tasks to see what really runs."
    }

    /** What the strip says. "running" only for a fresh command; later it says what is actually known. */
    fun stateLabel(running: Boolean, exitCode: Int?, startedAt: Long, now: Long, liveAge: Long?): String {
        if (!running) return "finished" + (exitCode?.let { " (exit $it)" } ?: "")
        val s = (now - startedAt) / 1000
        if (startedAt > 0 && s < 90) return "sent, waiting for result"
        val t = if (startedAt <= 0) "age unknown" else "${s / 60} min"
        val log = liveAge?.let { " \u00B7 log changed " + (if (it < 90) "${it}s" else "${it / 60} min") + " ago" } ?: ""
        return "no result yet ($t)$log"
    }

    /** Clear: keeps a command sent in the last 10 minutes that has no result yet. Older ones are only dropped from this screen; nothing is stopped. */
    fun clearKeepingRecentRunning(items: List<Item>, now: Long, maxAgeMs: Long = 600_000): List<Item> {
        val keep = HashSet<String>()
        items.forEachIndexed { i, it ->
            if (it is Item.Output && it.running && it.startedAt > 0 && now - it.startedAt < maxAgeMs) {
                keep.add(it.id)
                if (i > 0 && items[i - 1] is Item.Command) keep.add(items[i - 1].id)
            }
        }
        return items.filter { it.id in keep }
    }
}

/** Long finished output is shown as a short preview; the full text is one tap away under the arrow. */
object Fold {
    const val MAX_LINES = 12
    const val MAX_CHARS = 1500
    const val PREVIEW_LINES = 5

    fun needs(text: String): Boolean = text.count { it == '\n' } + 1 > MAX_LINES || text.length > MAX_CHARS

    /** The last few lines (where errors and results usually are) and how many earlier lines are hidden. */
    fun preview(text: String): Pair<Int, String> {
        val lines = text.lines()
        val keep = lines.takeLast(PREVIEW_LINES)
        var body = keep.joinToString("\n")
        if (body.length > MAX_CHARS) body = body.takeLast(MAX_CHARS)
        return (lines.size - keep.size) to body
    }
}
