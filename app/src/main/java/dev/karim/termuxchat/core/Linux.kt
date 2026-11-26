package dev.karim.termuxchat.core

/** Read-only readiness check for an Ubuntu (proot-distro) setup. It installs, downloads and changes nothing. */
object Linux {
    /** Folders where proot-distro keeps installed systems. The check lists all that exist, so a different location is not missed. */
    private const val ROOTS = "\"\u00A7PREFIX/var/lib/proot-distro/installed-rootfs\" /data/data/com.termux/files/usr/var/lib/proot-distro/installed-rootfs \"\u00A7HOME/.proot-distro/installed-rootfs\""

    fun checkScript(): String = (
        "printf 'arch=%s\\n' \"\u00A7(uname -m)\"; " +
        "printf 'android=%s\\n' \"\u00A7(getprop ro.build.version.release)\"; " +
        "printf 'sdk=%s\\n' \"\u00A7(getprop ro.build.version.sdk)\"; " +
        "printf 'free_kb=%s\\n' \"\u00A7(df -k \"\u00A7HOME\" | awk 'NR==2{print \u00A74}')\"; " +
        "printf 'ram_mb=%s\\n' \"\u00A7(awk '/MemTotal/{printf \"%d\", \u00A72/1024}' /proc/meminfo)\"; " +
        "printf 'proot_distro=%s\\n' \"\u00A7(command -v proot-distro >/dev/null 2>&1 && echo yes || echo no)\"; " +
        "printf 'installed=%s\\n' \"\u00A7(ls \"\u00A7PREFIX/var/lib/proot-distro/installed-rootfs\" 2>/dev/null | tr '\\n' ',' )\"; " +
        "printf 'roots=%s\\n' \"\u00A7(for d in " + ROOTS + "; do [ -d \"\u00A7d\" ] && printf '%s,' \"\u00A7d\"; done)\"; " +
        "printf 'scan=%s\\n' \"\u00A7(for d in " + ROOTS + "; do [ -d \"\u00A7d\" ] || continue; for n in \u00A7(ls \"\u00A7d\" 2>/dev/null); do printf '%s|%s,' \"\u00A7n\" \"\u00A7d\"; done; done)\"; true"
        ).replace('\u00A7', '$')

    fun parse(out: String): Map<String, String> = out.lines().mapNotNull {
        val l = it.trim('\r'); val i = l.indexOf('=')
        if (i <= 0) null else l.substring(0, i) to l.substring(i + 1).trim()
    }.toMap().let { withScan(it) }

    /** Every installed system the check saw, as (name, folder). Empty when the check did not print a scan. */
    fun distros(m: Map<String, String>?): List<Pair<String, String>> =
        (m?.get("scan") ?: "").split(',').map { it.trim() }.filter { it.contains('|') }
            .map { it.substringBefore('|') to it.substringAfter('|') }.filter { it.first.isNotEmpty() }.distinctBy { it.first }

    /** Folders the check found to exist, for showing what was looked at. */
    fun roots(m: Map<String, String>?): List<String> = (m?.get("roots") ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun withScan(m: Map<String, String>): Map<String, String> {
        val found = distros(m).map { it.first }
        if (found.isEmpty()) return m
        val old = (m["installed"] ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return m + ("installed" to (old + found).distinct().joinToString(",") + ",")
    }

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
