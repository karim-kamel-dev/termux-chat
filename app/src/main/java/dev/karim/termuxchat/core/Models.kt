package dev.karim.termuxchat.core

data class Param(val name: String, val label: String = name, val default: String = "")

/** A built-in command. [template] may contain {name} placeholders that are filled from [params]. */
data class LibCommand(
    val category: String,
    val title: String,
    val template: String,
    val params: List<Param> = emptyList(),
    val confirm: Boolean = false,
    /** Interactive programs (editors, top, ssh) need a real Termux session. */
    val terminal: Boolean = false,
)

/** A button the user created. Placeholders {name} in [command] become input fields. */
data class UserButton(
    val id: String,
    val name: String,
    val command: String,
    val terminal: Boolean = false,
)

/** A command ready to run, after parameters were filled and confirmation was handled. */
data class RunRequest(val command: String, val terminal: Boolean)
