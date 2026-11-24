package dev.karim.termuxchat.core

/** Read-only readiness check for an Ubuntu (proot-distro) setup. It installs, downloads and changes nothing. */
object Linux {
    fun checkScript(): String = (
        "printf 'arch=%s\\n' \"\u00A7(uname -m)\"; " +
        "printf 'android=%s\\n' \"\u00A7(getprop ro.build.version.release)\"; " +
        "printf 'sdk=%s\\n' \"\u00A7(getprop ro.build.version.sdk)\"; " +
        "printf 'free_kb=%s\\n' \"\u00A7(df -k \"\u00A7HOME\" | awk 'NR==2{print \u00A74}')\"; " +
        "printf 'ram_mb=%s\\n' \"\u00A7(awk '/MemTotal/{printf \"%d\", \u00A72/1024}' /proc/meminfo)\"; " +
        "printf 'proot_distro=%s\\n' \"\u00A7(command -v proot-distro >/dev/null 2>&1 && echo yes || echo no)\"; " +
        "printf 'installed=%s\\n' \"\u00A7(ls \"\u00A7PREFIX/var/lib/proot-distro/installed-rootfs\" 2>/dev/null | tr '\\n' ',' )\"; true"
        ).replace('\u00A7', '$')

    fun parse(out: String): Map<String, String> = out.lines().mapNotNull {
        val l = it.trim('\r'); val i = l.indexOf('=')
        if (i <= 0) null else l.substring(0, i) to l.substring(i + 1).trim()
    }.toMap()

    private fun gb(kb: Long) = String.format(java.util.Locale.US, "%.1f GB", kb / 1024.0 / 1024.0)

    /** Plain lines for the page. Says only what the check printed. */
    fun summary(m: Map<String, String>): List<String> {
        if (m.isEmpty()) return listOf("The check printed nothing.")
        val ram = m["ram_mb"]?.toLongOrNull()?.let { ", " + String.format(java.util.Locale.US, "%.1f GB", it / 1024.0) + " RAM" } ?: ""
        val free = m["free_kb"]?.toLongOrNull()?.let { gb(it) } ?: "unknown"
        val installed = (m["installed"] ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val ubuntu = installed.filter { it.startsWith("ubuntu", ignoreCase = true) }
        val pd = m["proot_distro"] == "yes"
        val out = mutableListOf<String>()
        out += "Phone: Android " + (m["android"] ?: "?") + " (sdk " + (m["sdk"] ?: "?") + "), " + (m["arch"] ?: "?") + ram
        out += "Free space in Termux home: $free"
        out += "proot-distro: " + if (pd) "installed" else "not installed"
        out += "Ubuntu: " + if (ubuntu.isNotEmpty()) "found (" + ubuntu.joinToString(", ") + ")" else "not installed"
        out += when {
            ubuntu.isNotEmpty() -> "Ubuntu is already there. Nothing needs installing."
            pd -> "proot-distro is ready. Ubuntu is not installed yet; installing is a separate step you approve."
            else -> "proot-distro is missing. Setting it up is a separate step you approve."
        }
        return out
    }
}
