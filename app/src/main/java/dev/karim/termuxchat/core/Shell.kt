package dev.karim.termuxchat.core

/** Pure helpers for building shell commands safely. No Android dependencies. */
object Shell {
    private val placeholder = Regex("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}")

    /** Names of {placeholders} in a template, in order of first appearance, without duplicates. */
    fun paramNames(template: String): List<String> =
        placeholder.findAll(template).map { it.groupValues[1] }.distinct().toList()

    /**
     * Quote one value so the shell treats it as a single literal word.
     * A leading ~ is kept working by expanding it to $HOME.
     */
    fun quote(value: String): String {
        if (value == "~") return "\"\$HOME\""
        if (value.startsWith("~/")) return "\"\$HOME\"" + single(value.substring(1))
        return single(value)
    }

    private fun single(v: String): String = "'" + v.replace("'", "'\\''") + "'"

    /** Replace every {name} with its quoted value. Missing names become an empty quoted string. */
    fun fill(template: String, values: Map<String, String>): String =
        placeholder.replace(template) { m -> quote(values[m.groupValues[1]].orEmpty()) }

    private val ansi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

    /** Remove terminal colour/cursor escape codes from command output. */
    fun stripAnsi(text: String): String = ansi.replace(text, "")
}

/** Programs that need a real terminal (editors, pagers, interactive shells). */
object Interactive {
    private val names = setOf("nano", "vim", "vi", "nvim", "emacs", "htop", "top", "less", "more", "man", "ssh", "mc", "tmux", "bash", "sh", "zsh", "python", "node", "ftp", "sftp", "telnet")

    fun looksInteractive(command: String): Boolean {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || trimmed.contains("&&") || trimmed.contains("|") || trimmed.contains(";")) return false
        val parts = trimmed.split(Regex("\\s+"))
        val first = parts.first()
        // "python" or "node" alone open a shell; with a file or flags they run and exit.
        if ((first == "python" || first == "node" || first == "bash" || first == "sh" || first == "zsh") && parts.size > 1) return false
        return first in names
    }
}

/** Keeps the working folder between commands, since every Termux command starts a fresh shell. */
object Session {
    const val MARK = "__TC_CWD__"
    const val HOME = "/data/data/com.termux/files/home"

    const val LOG_DIR = "\$HOME/.cache/termux-chat"

    /** Run [command], then report the final folder on a marker line, keeping the command's exit code. */
    fun wrap(command: String): String =
        command + "\n__tc_rc=\$?\nprintf '\\n$MARK%s' \"\$PWD\"\nexit \$__tc_rc"

    /**
     * Same as [wrap], but the combined output is also copied to a private log file while the command runs,
     * so the details view can read it. The log is deleted when the command ends; leftovers older than a day
     * are pruned on the next run. [logId] must be a plain id (letters, digits, dash).
     */
    fun wrapLogged(command: String, logId: String, trimEverySecs: Int = 20, maxBytes: Int = 4_000_000, keepBytes: Int = 500_000): String {
        require(logId.all { it.isLetterOrDigit() || it == '-' })
        val f = "$LOG_DIR/$logId.log"
        // A small watcher keeps the log bounded while the command runs: when it passes maxBytes it keeps the last keepBytes.
        val trimmer = "( while sleep $trimEverySecs; do s=\$(stat -c %s \"$f\" 2>/dev/null || echo 0); " +
            "if [ \"\$s\" -gt $maxBytes ]; then tail -c $keepBytes \"$f\" > \"$f.t\" && cat \"$f.t\" > \"$f\"; rm -f \"$f.t\"; fi; done ) >/dev/null 2>&1 &"
        return "umask 077; mkdir -p \"$LOG_DIR\"; find \"$LOG_DIR\" -name '*.log' -mtime +1 -delete 2>/dev/null\n" +
            ": > \"$f\" 2>/dev/null\n" + trimmer + "\n__tc_w=\$!\n" +
            "( " + wrap(command) + "\n) 2>&1 | tee -a \"$f\"\n" +
            "__tc_rc=\${PIPESTATUS[0]}; kill \$__tc_w 2>/dev/null; rm -f \"$f\" \"$f.t\"\nexit \$__tc_rc"
    }

    /** Read-only command that prints the log's age in seconds, then its tail. Prints "nolog" if there is none. */
    fun pollCommand(logId: String): String {
        require(logId.all { it.isLetterOrDigit() || it == '-' })
        val f = "$LOG_DIR/$logId.log"
        return "f=\"$f\"; if [ -f \"\$f\" ]; then echo \"age=\$(( \$(date +%s) - \$(stat -c %Y \"\$f\") ))\"; tail -c 3000 \"\$f\"; else echo nolog; fi"
    }

    /** Turn a poll reply into (secondsSinceLastOutput, readable tail), or null when there is no log. */
    fun parsePoll(stdout: String): Pair<Long?, String>? {
        val first = stdout.substringBefore('\n').trim()
        if (first == "nolog" || !first.startsWith("age=")) return null
        val age = first.removePrefix("age=").toLongOrNull()
        val body = stdout.substringAfter('\n', "")
        val clean = Shell.stripAnsi(body.replace("\r\n", "\n").replace('\r', '\n'))
        val noMark = split(clean).first
        return age to noMark.lines().filter { it.isNotBlank() }.takeLast(40).joinToString("\n")
    }

    /** Split the marker line off the output. Returns the visible output and the new folder, if present. */
    fun split(stdout: String): Pair<String, String?> {
        val i = stdout.lastIndexOf(MARK)
        if (i < 0) return stdout to null
        val dir = stdout.substring(i + MARK.length).trim()
        val visible = stdout.substring(0, i).removeSuffix("\n")
        return visible to dir.ifEmpty { null }
    }

    fun short(dir: String): String =
        if (dir == HOME) "~" else if (dir.startsWith("$HOME/")) "~" + dir.removePrefix(HOME) else dir
}
