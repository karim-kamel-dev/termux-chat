package dev.karim.termuxchat

import dev.karim.termuxchat.core.Linux
import org.junit.Assert.*
import org.junit.Test

class LinuxTest {
    @Test fun parsesAndSummarises() {
        val m = Linux.parse("arch=aarch64\r\nandroid=14\nsdk=34\nfree_kb=11534336\nram_mb=7600\nproot_distro=yes\ninstalled=debian,ubuntu,\nnoise")
        assertEquals("aarch64", m["arch"]); assertEquals("yes", m["proot_distro"])
        val s = Linux.summary(m).joinToString("\n")
        assertTrue(s.contains("Android 14")); assertTrue(s.contains("11.0 GB")); assertTrue(s.contains("Ubuntu: found (ubuntu)")); assertTrue(s.contains("Nothing needs installing"))
    }
    @Test fun missingTools() {
        val s = Linux.summary(Linux.parse("arch=aarch64\nproot_distro=no\ninstalled=")).joinToString("\n")
        assertTrue(s.contains("proot-distro: not installed")); assertTrue(s.contains("separate step you approve"))
        assertEquals(listOf("The check printed nothing."), Linux.summary(emptyMap()))
    }
    @Test fun scriptIsReadOnly() {
        val s = Linux.checkScript()
        assertFalse(s.contains("\u00A7"))
        for (bad in listOf("pkg ", "apt", "rm ", "mkdir", "curl", "wget", "> /", ">>")) assertFalse(bad, s.contains(bad))
        assertTrue(s.contains("\$(uname -m)")); assertTrue(s.contains("\$HOME"))
    }
    @Test fun realBashRuns() {
        val p = ProcessBuilder("bash", "-c", Linux.checkScript()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText(); p.waitFor()
        val m = Linux.parse(out)
        assertTrue(out, m.containsKey("arch")); assertTrue(m.containsKey("proot_distro")); assertTrue(m.containsKey("installed"))
    }
}
