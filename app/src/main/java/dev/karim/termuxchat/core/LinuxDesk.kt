package dev.karim.termuxchat.core

/** The Linux page as icons and command buttons. Nothing here runs by itself: every button is one tap by the user. */
object LinuxDesk {
    data class Cmd(val label: String, val command: String, val confirm: Boolean = false)
    data class Tile(val id: String, val label: String, val glyph: String, val cmds: List<Cmd>)

    /** The installed Ubuntu name exactly as the check printed it, or null. */
    fun ubuntuName(info: Map<String, String>?): String? =
        (info?.get("installed") ?: "").split(',').map { it.trim() }.firstOrNull { it.startsWith("ubuntu", ignoreCase = true) }

    fun ready(info: Map<String, String>?): Boolean = ubuntuName(info) != null

    fun status(info: Map<String, String>?): String = when {
        info == null -> "Ubuntu: not checked yet"
        ready(info) -> "Ubuntu: found (" + ubuntuName(info) + ")"
        else -> "Ubuntu: not installed yet. Install it in Termux first."
    }

    /** The built-in X11 display screen comes from upstream Termux:X11 (GPL v3) and only exists in builds that include it. */
    const val DISPLAY_ACTIVITY = "com.termux.x11.MainActivity"
    const val DISPLAY_SERVER_LINE = "termux-x11 :0"
    const val DISPLAY_NOTE = "This build has no display built in."

    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Runs one command inside the installed Ubuntu. Syntax per the proot-distro README; not yet tried on his phone. */
    fun inUbuntu(name: String, cmd: String): String = "proot-distro login " + shq(name) + " -- bash -lc " + shq(cmd)

    /** Opens an interactive Ubuntu shell. Only used by the Open Terminal button. */
    fun loginCommand(name: String): String = "proot-distro login " + shq(name)

    val tiles: List<Tile> = listOf(
        Tile("terminal", "Terminal", ">_", emptyList()),
        Tile("files", "Files", "[ ]", listOf(Cmd("Show my home folder", "ls -la ~"), Cmd("Show where I am", "pwd"))),
        Tile("tools", "Tools", "+", listOf(Cmd("Which common tools exist", "command -v git curl python3 nano || true"))),
        Tile("update", "Update", "^", listOf(Cmd("Update package list", "apt update"), Cmd("Upgrade everything", "apt upgrade -y", confirm = true), Cmd("Clean old downloads", "apt clean"))),
        Tile("install", "Install", "v", listOf(Cmd("Install git", "apt install -y git", confirm = true), Cmd("Install curl", "apt install -y curl", confirm = true), Cmd("Install python3", "apt install -y python3", confirm = true), Cmd("Install nano", "apt install -y nano", confirm = true))),
        Tile("fix", "Fix", "!", listOf(Cmd("Finish interrupted installs", "dpkg --configure -a", confirm = true), Cmd("Repair broken packages", "apt --fix-broken install -y", confirm = true))),
        Tile("network", "Network", "~", listOf(Cmd("Show DNS settings", "cat /etc/resolv.conf"))),
        Tile("system", "System", "i", listOf(Cmd("Ubuntu version", "cat /etc/os-release"), Cmd("Free space", "df -h"), Cmd("Kernel info", "uname -a"))),
    )

    fun tile(id: String): Tile? = tiles.firstOrNull { it.id == id }
}
