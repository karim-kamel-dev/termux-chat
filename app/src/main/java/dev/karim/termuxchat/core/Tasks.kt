package dev.karim.termuxchat.core

/** Live processes of the Termux user, and the one action the user can take on one of them: ask it to stop. */
object Tasks {
    data class Proc(val pid: Long, val start: String, val raw: String) { val cmd: String get() = raw.trim() }

    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Read-only. Prints "pid TAB command line" for every process this user can see. The comment is a marker so the listing hides itself. */
    fun listScript(): String = ("# TC_TASKS_LIST\n" +
        "for d in /proc/[0-9]*; do p=\u00A7{d#/proc/}; [ -r \"\u00A7d/cmdline\" ] || continue; " +
        "c=\u00A7(tr '\\0' ' ' < \"\u00A7d/cmdline\" 2>/dev/null); s=\u00A7(sed 's/.*) //' \"\u00A7d/stat\" 2>/dev/null | cut -d' ' -f20); [ -n \"\u00A7c\" ] && printf '%s\\t%s\\t%s\\n' \"\u00A7p\" \"\u00A7s\" \"\u00A7c\"; done; true").replace('\u00A7', '$')

    fun parse(out: String): List<Proc> {
        val list = out.lines().mapNotNull {
            val parts = it.trim('\r').split('\t', limit = 3)
            if (parts.size < 3) return@mapNotNull null
            val pid = parts[0].toLongOrNull() ?: return@mapNotNull null
            val start = parts[1]; val raw = parts[2]
            if (pid <= 1 || start.isBlank() || raw.isBlank() || raw.contains("TC_TASKS_LIST") || raw.startsWith("com.termux")) null else Proc(pid, start, raw)
        }
        return list.sortedWith(compareBy({ !it.cmd.contains("llama-server") }, { it.pid })).take(200)
    }

    /** Asks one process to stop, but only if its command line still is exactly what the user saw. Never touches anything else. */
    fun stopScript(p: Proc, force: Boolean): String {
        require(p.pid > 1)
        val sig = if (force) "KILL" else "TERM"
        val n = p.pid
        return ("p=$n; if [ \"\u00A7(tr '\\0' ' ' < /proc/\u00A7p/cmdline 2>/dev/null)\" = ${shq(p.raw)} ] && [ \"\u00A7(sed 's/.*) //' /proc/\u00A7p/stat 2>/dev/null | cut -d' ' -f20)\" = ${shq(p.start)} ]; then " +
            "if kill -$sig \u00A7p 2>/dev/null; then echo \"Sent $sig to process $n.\"; else echo \"Could not stop process $n.\"; fi; " +
            "else echo \"Process $n changed or already ended. Nothing was stopped.\"; fi").replace('\u00A7', '$')
    }
}
