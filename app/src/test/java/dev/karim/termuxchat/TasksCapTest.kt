package dev.karim.termuxchat

import dev.karim.termuxchat.core.Tasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Boundary behaviour of the process list cap. On a busy CI host 42 processes were visible and a cap of 40 hid the newest one. */
class TasksCapTest {
    private fun rows(n: Int) = (1..n).joinToString("\n") { "${it + 1}\t${1000 + it}\tproc$it " }

    @Test fun listsEverythingWhenBelowTheCap() {
        val out = rows(42)
        assertEquals(42, Tasks.parse(out).size)
        assertEquals(0, Tasks.truncatedCount(out))
        assertTrue(Tasks.parse(out).any { it.pid == 43L })
    }

    @Test fun listsExactlyTheCapWithoutTruncationNote() {
        val out = rows(Tasks.MAX_LISTED)
        assertEquals(Tasks.MAX_LISTED, Tasks.parse(out).size)
        assertEquals(0, Tasks.truncatedCount(out))
    }

    @Test fun aboveTheCapTheCutIsCountedNotSilent() {
        val out = rows(Tasks.MAX_LISTED + 7)
        assertEquals(Tasks.MAX_LISTED, Tasks.parse(out).size)
        assertEquals(7, Tasks.truncatedCount(out))
    }

    @Test fun llamaServerStaysFirstEvenWithHighPidAndMarkerLinesDoNotCount() {
        val out = rows(Tasks.MAX_LISTED + 3) + "\n9999\t5\t./llama-server -m x.gguf \n8888\t6\tbash -c # TC_TASKS_LIST \n"
        val l = Tasks.parse(out)
        assertTrue(l.first().cmd.contains("llama-server"))
        assertTrue(l.none { it.raw.contains("TC_TASKS_LIST") })
        assertEquals(4, Tasks.truncatedCount(out))
    }
}
