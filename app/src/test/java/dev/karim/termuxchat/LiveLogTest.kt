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

    @Test fun logStaysBoundedWhileCommandRuns() {
        val home = Files.createTempDirectory("tc").toFile()
        // Fast producer: ~6 MB over ~4 s. Watcher trims every 1 s above 200 KB down to 50 KB.
        val p = bash(home, Session.wrapLogged("for i in 1 2 3 4; do head -c 1500000 /dev/zero | tr '\\\\0' x; echo; sleep 1; done", "big-1", 1, 200_000, 50_000))
        val drain = Thread { p.inputStream.readBytes() }; drain.start()
        var maxSeen = 0L
        repeat(14) {
            Thread.sleep(300)
            File(home, ".cache/termux-chat").listFiles()?.forEach { if (it.name.endsWith(".log")) maxSeen = maxOf(maxSeen, it.length()) }
        }
        assertEquals(0, p.waitFor()); drain.join()
        assertTrue("log reached $maxSeen bytes", maxSeen in 1..2_500_000)
        assertEquals(0, File(home, ".cache/termux-chat").listFiles { f -> f.name.contains(".log") }!!.size)
    }

    @Test fun finalOutputIsCompleteEvenIfLogCannotBeWritten() {
        val ro = File("/proc/nonexistent-home")
        val p = ProcessBuilder("bash", "-lc", Session.wrapLogged("echo hi; exit 3", "x-1")).apply { environment()["HOME"] = ro.path }.start()
        val out = p.inputStream.bufferedReader().readText()
        assertEquals(3, p.waitFor())
        assertEquals("hi", Session.split(out).first.trim())
    }

    @Test fun lateOrDuplicatePollNeverChangesAFinishedOutput() {
        val done = Item.Output("o1", "result", 0, false, startedAt = 1, finishedAt = 5)
        val st = dev.karim.termuxchat.ui.Transcript.State(mutableListOf(done), mutableMapOf("p1" to "poll:o1"), null)
        val reply = dev.karim.termuxchat.termux.TermuxResult("p1", "age=1\nlate line", "", 0, null)
        assertTrue(dev.karim.termuxchat.ui.Transcript.apply(st, reply, 9))
        assertEquals(done, st.items[0])
        assertTrue(st.pending.isEmpty())
        // A poll answer must not move the working folder or complete a running command.
        val run = Item.Output("o2", "", null, true, startedAt = 1)
        val st2 = dev.karim.termuxchat.ui.Transcript.State(mutableListOf(run), mutableMapOf("p2" to "poll:o2"), null)
        dev.karim.termuxchat.ui.Transcript.apply(st2, dev.karim.termuxchat.termux.TermuxResult("p2", "age=2\nline\n\n__TC_CWD__/x", "", 0, null), 9)
        val after = st2.items[0] as Item.Output
        assertTrue(after.running); assertNull(st2.cwd); assertEquals(2L, after.liveAge)
    }
}
