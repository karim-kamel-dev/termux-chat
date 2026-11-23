package dev.karim.termuxchat

import dev.karim.termuxchat.core.Session
import dev.karim.termuxchat.core.Shell
import dev.karim.termuxchat.ui.Details
import dev.karim.termuxchat.ui.Item
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Runs the real generated shell scripts with bash, so the live log wrapper is checked for real. */
class LiveLogTest {
    private fun bash(home: File, script: String): Process =
        ProcessBuilder("bash", "-lc", script).apply { environment()["HOME"] = home.path; redirectErrorStream(false) }.start()

    @Test fun loggedRunKeepsOutputExitCodeCwdAndRemovesLog() {
        val home = Files.createTempDirectory("tc").toFile()
        val p = bash(home, Shell.let { Session.wrapLogged("echo hi; echo err 1>&2; cd /tmp; false", "abc-123") })
        val out = p.inputStream.bufferedReader().readText()
        assertEquals(1, p.waitFor())
        val (visible, dir) = Session.split(out)
        assertEquals("hi\nerr", visible.trimEnd())
        assertEquals("/tmp", dir)
        assertEquals(0, File(home, ".cache/termux-chat").listFiles { f -> f.name.endsWith(".log") }!!.size)
    }

    @Test fun pollSeesOutputWhileRunningAndNologAfter() {
        val home = Files.createTempDirectory("tc").toFile()
        val p = bash(home, Session.wrapLogged("echo first; sleep 3; echo second", "run-1"))
        Thread.sleep(1500)
        val q = bash(home, Session.pollCommand("run-1"))
        val reply = q.inputStream.bufferedReader().readText(); q.waitFor()
        val parsed = Session.parsePoll(reply)!!
        assertEquals("first", parsed.second)
        assertTrue(parsed.first!! in 0..3)
        p.inputStream.readBytes(); p.waitFor()
        val q2 = bash(home, Session.pollCommand("run-1"))
        val after = q2.inputStream.bufferedReader().readText(); q2.waitFor()
        assertNull(Session.parsePoll(after))
    }

    @Test fun pollRejectsUnsafeIds() {
        assertThrows(IllegalArgumentException::class.java) { Session.pollCommand("a;rm -rf x") }
        assertThrows(IllegalArgumentException::class.java) { Session.wrapLogged("ls", "a b") }
    }

    @Test fun detailsTextIsHonest() {
        val running = Item.Output("o", "", null, true, startedAt = 0, liveAge = 120)
        val l = Details.lines(running, 200_000)
        assertTrue(l.any { it.startsWith("Last output 2 min ago") })
        val done = Item.Output("o", "x", 0, false, startedAt = 1000, finishedAt = 8000)
        assertEquals(listOf("Finished OK (exit 0).", "Took 7s"), Details.lines(done))
    }
}
