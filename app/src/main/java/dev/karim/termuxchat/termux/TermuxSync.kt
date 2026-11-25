package dev.karim.termuxchat.termux

import android.content.Context
import android.util.Base64
import dev.karim.termuxchat.core.Agent
import dev.karim.termuxchat.core.Session
import dev.karim.termuxchat.core.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Runs one command in Termux and waits for its result. Call from a background thread only. */
object TermuxSync {
    fun exec(ctx: Context, command: String, timeoutMs: Long = 60_000): TermuxResult {
        val got = ConcurrentHashMap<String, TermuxResult>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // UNDISPATCHED: the collector is subscribed before the command is sent, so a fast result is not missed.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { TermuxResults.flow.collect { got[it.executionId] = it } }
        try {
            when (val d = TermuxRunner.run(ctx, command, false, TermuxRunner.HOME, logged = false)) {
                is Dispatch.Failed -> throw IllegalStateException(d.detail)
                is Dispatch.Sent -> {
                    val end = System.currentTimeMillis() + timeoutMs
                    while (System.currentTimeMillis() < end) {
                        got.remove(d.executionId)?.let { return it }
                        Thread.sleep(50)
                    }
                    throw IllegalStateException("Termux did not answer in time")
                }
            }
        } finally {
            scope.cancel()
        }
    }
}

/** The agent's file and command tools, all running inside Termux. Paths are already checked by Agent. */
class TermuxEnv(private val ctx: Context) : Agent.Env {
    private fun out(r: TermuxResult): String = Session.split(r.stdout).first.trimEnd()
    private fun fail(r: TermuxResult, what: String): Nothing =
        throw IllegalStateException(what + ": " + (r.error ?: r.stderr.ifBlank { "exit " + r.exitCode }).take(200))

    override fun read(path: String): String {
        val r = TermuxSync.exec(ctx, "head -c 20000 -- " + Shell.quote(path))
        if (r.exitCode != 0) fail(r, "cannot read")
        return out(r)
    }
    override fun list(path: String): List<String> {
        val r = TermuxSync.exec(ctx, "ls -1Ap -- " + Shell.quote(path))
        if (r.exitCode != 0) fail(r, "cannot list")
        return out(r).lines().filter { it.isNotBlank() }
    }
    /** Nearest existing parent (or the path itself) goes through realpath; the missing tail has no links. Null on any failure. */
    override fun resolve(path: String): String? {
        val script = "p=" + Shell.quote(path) + "; s=; while [ ! -e \"\$p\" ] && [ ! -L \"\$p\" ] && [ \"\$p\" != / ]; do s=\"/\$(basename \"\$p\")\$s\"; p=\$(dirname \"\$p\"); done; r=\$(realpath -- \"\$p\") || exit 1; printf %s \"\$r\$s\""
        val r = try { TermuxSync.exec(ctx, script) } catch (e: Exception) { return null }
        val o = out(r)
        return if (r.exitCode == 0 && o.startsWith("/") && !o.contains('\n')) o else null
    }
    override fun exists(path: String): Boolean = TermuxSync.exec(ctx, "test -e " + Shell.quote(path)).exitCode == 0
    override fun backup(path: String): String {
        val b = path + ".bak-" + System.currentTimeMillis()
        val r = TermuxSync.exec(ctx, "cp -p -- " + Shell.quote(path) + " " + Shell.quote(b))
        if (r.exitCode != 0) fail(r, "backup failed, file not changed")
        return b
    }
    override fun write(path: String, text: String) {
        if (text.length > 60_000) throw IllegalStateException("content too large (limit 60000 characters)")
        val b64 = Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP)
        val dir = path.substringBeforeLast('/', "/").ifEmpty { "/" }
        val r = TermuxSync.exec(ctx, "mkdir -p -- " + Shell.quote(dir) + " && printf %s " + Shell.quote(b64) + " | base64 -d > " + Shell.quote(path))
        if (r.exitCode != 0) fail(r, "cannot write")
    }
    override fun run(command: String): Pair<Int, String> {
        val r = TermuxSync.exec(ctx, command)
        val text = out(r) + (if (r.stderr.isNotBlank()) "\n" + r.stderr else "")
        return (r.exitCode ?: -1) to text.trim()
    }
}
