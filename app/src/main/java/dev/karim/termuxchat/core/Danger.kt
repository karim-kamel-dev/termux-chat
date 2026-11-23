package dev.karim.termuxchat.core

/** Heuristic check for commands that deserve an "are you sure" step. Not a security boundary. */
object Danger {
    private val patterns = listOf(
        Regex("""\brm\s+(-[a-zA-Z]*\s+)*-[a-zA-Z]*[rRfF]"""),
        Regex("""\brm\b.*\s/(\s|$)"""),
        Regex("""\bdd\s+"""),
        Regex("""\bmkfs"""),
        Regex("""\bchmod\s+(-[a-zA-Z]*\s+)*-[a-zA-Z]*R"""),
        Regex("""\bchown\s+(-[a-zA-Z]*\s+)*-[a-zA-Z]*R"""),
        Regex("""\b(pkg|apt|apt-get)\s+(uninstall|remove|purge|autoremove)\b"""),
        Regex("""\b(pkill|killall)\b"""),
        Regex("""\bgit\s+(reset\s+--hard|clean\s+-[a-zA-Z]*f|push\s+.*(--force|-f)\b)"""),
        Regex(""">\s*/dev/(sd|block|null\s*2>)"""),
        Regex(""":\(\)\s*\{"""),
        Regex("""\btermux-(sms-send|telephony-call|call-log|contact-list|sms-list)\b"""),
        Regex("""\|\s*(sh|bash)\b"""),
        Regex("""\bshred\b|\bwipe\b"""),
    )

    fun needsConfirm(command: String): Boolean = patterns.any { it.containsMatchIn(command) }
}
