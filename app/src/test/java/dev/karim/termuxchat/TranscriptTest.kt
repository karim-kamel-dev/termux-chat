package dev.karim.termuxchat

import dev.karim.termuxchat.core.Interactive
import dev.karim.termuxchat.termux.TermuxResult
import dev.karim.termuxchat.ui.Item
import dev.karim.termuxchat.ui.Transcript
import org.junit.Assert.*
import org.junit.Test

class TranscriptTest {
    private fun state() = Transcript.State(
        mutableListOf(
            Item.Command("c1", "pkg upgrade", false),
            Item.Output("o1", "", null, running = true, startedAt = 1000),
        ),
        mutableMapOf("exec1" to "o1"),
        null,
    )

    @Test fun roundTripKeepsRunningOutputAndRouting() {
        val s = state()
        val items = Transcript.fromJson(Transcript.toJson(s.items))
        val pending = Transcript.pendingFromJson(Transcript.pendingToJson(s.pending))
        assertEquals(s.items, items)
        assertEquals(mapOf("exec1" to "o1"), pending)
    }

    @Test fun resultAfterRecreationLandsInRightOutput() {
        val s = state()
        val re = Transcript.State(
            Transcript.fromJson(Transcript.toJson(s.items)).toMutableList(),
            Transcript.pendingFromJson(Transcript.pendingToJson(s.pending)), null,
        )
        val ok = Transcript.apply(re, TermuxResult("exec1", "done\n__TC_CWD__/data/data/com.termux/files/home/x", "", 0, null))
        assertTrue(ok)
        val out = re.items[1] as Item.Output
        assertEquals("done", out.text)
        assertFalse(out.running)
        assertEquals(0, out.exitCode)
        assertTrue(re.pending.isEmpty())
        assertEquals("/data/data/com.termux/files/home/x", re.cwd)
    }

    @Test fun unknownResultIsIgnored() {
        assertFalse(Transcript.apply(state(), TermuxResult("other", "x", "", 0, null)))
    }

    @Test fun clearKeepsRunningCommandAndOutput() {
        val items = listOf(
            Item.Command("a", "ls", false), Item.Output("b", "x", 0, false),
            Item.Command("c", "pkg upgrade", false), Item.Output("d", "", null, true),
            Item.Notice("e", "n"),
        )
        assertEquals(listOf("c", "d"), Transcript.clearKeepingRunning(items).map { it.id })
    }

    @Test fun runningNoteAppearsAfter20sAndIsHonest() {
        assertNull(Transcript.runningNote(1000, 1000 + 19_000))
        val n = Transcript.runningNote(1000, 1000 + 200_000)!!
        assertTrue(n.contains("3 min"))
        assertTrue(n.contains("may still be running or may have ended"))
        assertNull(Transcript.runningNote(0, 500_000))
    }

    @Test fun packageCommandsStayInChat() {
        assertFalse(Interactive.looksInteractive("pkg update -y && pkg upgrade -y"))
        assertFalse(Interactive.looksInteractive("pkg install -y git"))
    }

    @Test fun shortOutputIsNeverFolded() {
        assertFalse(dev.karim.termuxchat.ui.Fold.needs("a\nb\nc"))
        assertFalse(dev.karim.termuxchat.ui.Fold.needs((1..12).joinToString("\n") { "l$it" }))
    }

    @Test fun longOutputFoldsToTheLastLinesAndKeepsCount() {
        val text = (1..40).joinToString("\n") { "line $it" }
        assertTrue(dev.karim.termuxchat.ui.Fold.needs(text))
        val (hidden, body) = dev.karim.termuxchat.ui.Fold.preview(text)
        assertEquals(35, hidden)
        assertEquals((36..40).joinToString("\n") { "line $it" }, body)
        assertTrue(dev.karim.termuxchat.ui.Fold.needs("x".repeat(2000)))
    }
}
