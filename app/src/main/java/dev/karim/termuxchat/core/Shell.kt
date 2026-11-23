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

    /** Run [command], then report the final folder on a marker line, keeping the command's exit code. */
    fun wrap(command: String): String =
        command + "\n__tc_rc=\$?\nprintf '\\n$MARK%s' \"\$PWD\"\nexit \$__tc_rc"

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
