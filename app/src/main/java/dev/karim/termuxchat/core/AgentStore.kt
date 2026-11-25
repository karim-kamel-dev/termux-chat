package dev.karim.termuxchat.core

import java.io.File

/**
 * Keeps ONE saved agent conversation in an app-private folder, so a run can be resumed by hand later.
 * Nothing here runs a command or resumes by itself: the caller must ask for it explicitly.
 * The saved text holds the task, tool calls and results, so it can contain file contents the agent read.
 * It is therefore only ever written inside [dir] (pass the app's private files folder) and never sent anywhere.
 */
class AgentStore(private val dir: File, private val maxBytes: Int = 2_000_000) {
    private val file get() = File(dir, "agent-run.json")
    private val tmp get() = File(dir, "agent-run.json.tmp")

    /** True when a saved conversation file exists (it may still be damaged; [load] decides). */
    fun exists(): Boolean = file.isFile

    /** Saves the turns atomically: write a temp file, then rename. Throws on any failure, so the agent loop fails closed. */
    fun save(turns: List<Agent.Turn>) {
        val text = AgentWire.saveTurns(turns)
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > maxBytes) throw java.io.IOException("saved conversation too large")
        if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException("cannot create folder")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) throw java.io.IOException("cannot replace saved file") }
    }

    /** The saved turns, or null when there is none, it is too big, damaged or from another version. Never a guess. */
    fun load(): List<Agent.Turn>? {
        if (!file.isFile || file.length() > maxBytes) return null
        return try { AgentWire.loadTurns(file.readText(Charsets.UTF_8)) } catch (e: Exception) { null }
    }

    /** What a Resume button should show before anything runs: the task and whether a call is unanswered. */
    data class Summary(val task: String, val turns: Int, val unansweredCalls: Int)

    fun summary(): Summary? {
        val t = load() ?: return null
        val task = t.firstOrNull { it.role == "user" }?.content ?: return null
        val open = t.count { c -> c.role == "assistant" && c.toolName != null && t.none { it.role == "tool" && it.id == c.id } }
        return Summary(task.take(200), t.size, open)
    }

    /** Deletes the saved conversation (and any half-written temp file). */
    fun clear() { file.delete(); tmp.delete() }
}
