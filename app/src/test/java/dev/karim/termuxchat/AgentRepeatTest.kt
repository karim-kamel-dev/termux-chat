package dev.karim.termuxchat

import dev.karim.termuxchat.core.*
import org.junit.Assert.*
import org.junit.Test

class AgentRepeatTest {
    private val roots = listOf("/home/p")
    @Test fun identicalCallWithIdenticalResultGetsANoteInTheModelTurnOnly() {
        val env = FakeEnv(mutableMapOf("/home/p/a.txt" to "x"))
        val seenTurns = ArrayList<List<Agent.Turn>>()
        val q = ArrayDeque(listOf<Agent.Reply>(
            Agent.Reply.Tool("list_dir", mapOf("path" to "/home/p"), "c1", "{\"path\":\"/home/p\"}"),
            Agent.Reply.Tool("list_dir", mapOf("path" to "/home/p"), "c2", "{\"path\":\"/home/p\"}"),
            Agent.Reply.Final("done")))
        val o = Agent.run("t", Agent.Settings(roots), env, { t -> seenTurns.add(t.toList()); q.removeFirst() })
        assertEquals(Agent.End.DONE, o.end)
        val last = seenTurns.last().filter { it.role == "tool" }
        assertFalse(last[0].content.contains("same call"))
        assertTrue(last[1].content.contains("same call"))
        assertFalse(o.steps[1].result.contains("same call"))
    }
    @Test fun changedResultGetsNoNote() {
        val env = FakeEnv(mutableMapOf("/home/p/a.txt" to "x"))
        val seenTurns = ArrayList<List<Agent.Turn>>()
        val q = ArrayDeque(listOf<Agent.Reply>(
            Agent.Reply.Tool("list_dir", mapOf("path" to "/home/p"), "c1", "{}"),
            Agent.Reply.Tool("write_file", mapOf("path" to "/home/p/b.txt", "content" to "y"), "c2", "{\"p\":1}"),
            Agent.Reply.Tool("list_dir", mapOf("path" to "/home/p"), "c3", "{}"),
            Agent.Reply.Final("done")))
        Agent.run("t", Agent.Settings(roots), env, { t -> seenTurns.add(t.toList()); q.removeFirst() }, confirm = { true })
        assertTrue(seenTurns.last().filter { it.role == "tool" }.none { it.content.contains("same call") })
    }
}
