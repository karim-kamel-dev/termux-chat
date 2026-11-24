package dev.karim.termuxchat

import dev.karim.termuxchat.core.Linux
import dev.karim.termuxchat.core.LinuxDesk
import org.junit.Assert.*
import org.junit.Test

class LinuxDeskTest {
    @Test fun notReadyUntilCheckFindsUbuntu() {
        assertFalse(LinuxDesk.ready(null))
        assertEquals("Ubuntu: not checked yet", LinuxDesk.status(null))
        val no = Linux.parse("proot_distro=yes\ninstalled=\n")
        assertFalse(LinuxDesk.ready(no)); assertTrue(LinuxDesk.status(no).contains("not installed yet"))
        val yes = Linux.parse("proot_distro=yes\ninstalled=debian,ubuntu,\n")
        assertTrue(LinuxDesk.ready(yes)); assertEquals("ubuntu", LinuxDesk.ubuntuName(yes)); assertEquals("Ubuntu: found (ubuntu)", LinuxDesk.status(yes))
    }
    @Test fun commandsAreQuotedAndRunInsideUbuntu() {
        assertEquals("proot-distro login 'ubuntu' -- bash -lc 'apt update'", LinuxDesk.inUbuntu("ubuntu", "apt update"))
        assertEquals("proot-distro login 'ubuntu'", LinuxDesk.loginCommand("ubuntu"))
        assertTrue(LinuxDesk.inUbuntu("ubuntu", "echo 'x'").contains("'echo '\\''x'\\'''"))
    }
    @Test fun displayConstantsAreExactAndNotAutoRun() {
        assertEquals("com.termux.x11.MainActivity", LinuxDesk.DISPLAY_ACTIVITY)
        assertEquals("termux-x11 :0", LinuxDesk.DISPLAY_SERVER_LINE)
        assertTrue(LinuxDesk.tiles.flatMap { it.cmds }.none { it.command.contains("termux-x11") })
    }
    @Test fun noBuiltInCommandDeletesOrStopsAnything() {
        val all = LinuxDesk.tiles.flatMap { it.cmds }
        assertTrue(all.isNotEmpty())
        all.forEach { c -> assertFalse(c.command, Regex("""\b(rm|dd|mkfs|kill|pkill|remove|purge|autoremove)\b""").containsMatchIn(c.command)) }
        assertTrue(all.filter { it.command.contains("apt install") || it.command.contains("upgrade") || it.command.contains("fix-broken") || it.command.contains("--configure") }.all { it.confirm })
        assertEquals(8, LinuxDesk.tiles.size); assertNull(LinuxDesk.tile("stopall"))
    }
}
