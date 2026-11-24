package dev.karim.termuxchat

import dev.karim.termuxchat.core.Tasks
import dev.karim.termuxchat.ui.Item
import dev.karim.termuxchat.ui.Transcript
import org.junit.Assert.*
import org.junit.Test

class TasksTest {
    @Test fun parseHidesNoiseAndSortsServerFirst() {
        val out = "1\t1\tinit \n812\t55\tsleep 900 \n900\t60\t/x/llama-server -m a.gguf --port 8080 \n901\t61\tbash -lc # TC_TASKS_LIST for d \n77\t5\tcom.termux \nbad\tline\njunk"
        val l = Tasks.parse(out)
        assertEquals(listOf(900L, 812L), l.map { it.pid })
        assertEquals("sleep 900", l[1].cmd)
    }
    @Test fun stopScriptChecksCommandAndOnlyTouchesOnePid() {
        val s = Tasks.stopScript(Tasks.Proc(812, "55", "sleep 900 "), false)
        assertTrue(s.contains("kill -TERM \$p")); assertTrue(s.contains("'sleep 900 '")); assertTrue(s.contains("Nothing was stopped"))
        assertFalse(s.contains("pkill")); assertFalse(s.contains("killall")); assertFalse(s.contains("-9 "))
        assertTrue(Tasks.stopScript(Tasks.Proc(812, "55", "x"), true).contains("kill -KILL"))
    }
    @Test fun hostileCommandTextCannotRunAnything() {
        val victim = java.io.File.createTempFile("tcxx", ".keep"); victim.writeText("x")
        val hostile = "a'; rm -f " + victim.absolutePath + "; echo '"
        val pr = ProcessBuilder("bash", "-c", Tasks.stopScript(Tasks.Proc(999999, "1", hostile), false)).redirectErrorStream(true).start()
        val o = pr.inputStream.bufferedReader().readText(); pr.waitFor()
        assertTrue(o, o.contains("Nothing was stopped")); assertTrue("file must survive", victim.exists()); victim.delete()
    }
    private fun startOf(pid: Long): String = java.io.File("/proc/$pid/stat").readText().substringAfterLast(") ").split(" ")[19]
    @Test fun sameCommandWithDifferentStartTimeIsRefused() {
        val sleeper = ProcessBuilder("bash", "-c", "echo \$\$; exec sleep 735").redirectErrorStream(true).start()
        val spid = sleeper.inputStream.bufferedReader().readLine().trim().toLong()
        try {
            val pid = spid
            val pr = ProcessBuilder("bash", "-c", Tasks.stopScript(Tasks.Proc(pid, "1", "sleep 735 "), false)).redirectErrorStream(true).start()
            val o = pr.inputStream.bufferedReader().readText(); pr.waitFor()
            assertTrue(o, o.contains("Nothing was stopped")); assertTrue(sleeper.isAlive)
        } finally { sleeper.destroyForcibly() }
    }
    @Test fun realBashStopsOnlyMatchingProcess() {
        val sleeper = ProcessBuilder("bash", "-c", "echo \$\$; exec sleep 731").redirectErrorStream(true).start()
        val spid = sleeper.inputStream.bufferedReader().readLine().trim().toLong()
        try {
            val pid = spid
            val wrong = ProcessBuilder("bash", "-c", Tasks.stopScript(Tasks.Proc(pid, startOf(pid), "sleep 999 "), false)).redirectErrorStream(true).start()
            val o1 = wrong.inputStream.bufferedReader().readText(); wrong.waitFor()
            assertTrue(o1, o1.contains("Nothing was stopped")); assertTrue(sleeper.isAlive)
            val right = ProcessBuilder("bash", "-c", Tasks.stopScript(Tasks.Proc(pid, startOf(pid), "sleep 731 "), false)).redirectErrorStream(true).start()
            val o2 = right.inputStream.bufferedReader().readText(); right.waitFor()
            assertTrue(o2, o2.contains("Sent TERM")); assertTrue(sleeper.waitFor(5, java.util.concurrent.TimeUnit.SECONDS))
        } finally { sleeper.destroyForcibly() }
    }
    @Test fun realBashListsAndHidesItself() {
        val sleeper = ProcessBuilder("bash", "-c", "echo \$\$; exec sleep 733").redirectErrorStream(true).start()
        val spid = sleeper.inputStream.bufferedReader().readLine().trim().toLong()
        try {
            val pr = ProcessBuilder("bash", "-c", Tasks.listScript()).redirectErrorStream(true).start()
            val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
            val l = Tasks.parse(out)
            assertTrue(out, l.any { it.pid == spid }); assertTrue(l.none { it.raw.contains("TC_TASKS_LIST") })
        } finally { sleeper.destroyForcibly() }
    }
    @Test fun labelsAreHonest() {
        assertEquals("sent, waiting for result", Transcript.stateLabel(true, null, 1000, 1000 + 30_000, null))
        assertEquals("no result yet (680 min) \u00B7 log changed 3s ago", Transcript.stateLabel(true, null, 1000, 1000 + 680 * 60_000L, 3))
        assertTrue(Transcript.stateLabel(true, null, 0, 5, null).contains("age unknown"))
        assertEquals("finished (exit 1)", Transcript.stateLabel(false, 1, 1, 2, null))
    }
    @Test fun clearDropsOldUnansweredButKeepsRecent() {
        val now = 10_000_000L
        val items = listOf(Item.Command("c1", "run model", false), Item.Output("o1", "", null, true, startedAt = now - 3_600_000),
            Item.Command("c2", "sleep 60", false), Item.Output("o2", "", null, true, startedAt = now - 60_000), Item.Command("c3", "ls", false), Item.Output("o3", "x", 0, false))
        assertEquals(listOf("c2", "o2"), Transcript.clearKeepingRecentRunning(items, now).map { it.id })
    }
}
