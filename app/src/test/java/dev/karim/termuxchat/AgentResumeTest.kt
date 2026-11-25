package dev.karim.termuxchat

import dev.karim.termuxchat.core.*
import org.junit.Assert.*
import org.junit.Test

class AgentResumeTest {
    private val roots = listOf("/home/p")
    private fun w(id: String, p: String, c: String) = Agent.Reply.Tool("write_file", mapOf("path" to p, "content" to c), id, "{\"path\":\"$p\"}")

    @Test fun aFailedRunKeepsItsConversationAndResumeContinuesWithoutRerunningSteps() {
        val env = FakeEnv()
        var calls = 0
        val first = Agent.run("make a and b", Agent.Settings(roots), env, { _ ->
            calls++
            when (calls) { 1 -> w("c1", "/home/p/a.txt", "A"); else -> throw RuntimeException("HTTP 429 quota") }
        }, confirm = { true })
        assertEquals(Agent.End.MODEL_FAILED, first.end)
        assertEquals(1, first.steps.size)
        assertEquals("A", env.files["/home/p/a.txt"])
        assertEquals(listOf("system", "user", "assistant", "tool"), first.turns.map { it.role })

        val seen = ArrayList<List<Agent.Turn>>()
        val q = ArrayDeque(listOf<Agent.Reply>(w("c2", "/home/p/b.txt", "B"), Agent.Reply.Final("done")))
        val second = Agent.run("make a and b", Agent.Settings(roots), env, { t -> seen.add(t.toList()); q.removeFirst() },
            confirm = { true }, resume = first.turns)
        assertEquals(Agent.End.DONE, second.end)
        assertEquals("B", env.files["/home/p/b.txt"])
        // the first model call after resume already sees the earlier tool call and result, and the task text is not added twice
        assertEquals(4, seen.first().size)
        assertEquals(1, seen.first().count { it.role == "user" })
        assertEquals(1, second.steps.size)
        assertNull(env.files["/home/p/a.txt.bak"])
    }

    @Test fun savedTurnsRoundTrip() {
        val turns = listOf(Agent.Turn("system", "s"), Agent.Turn("user", "task \"q\"\nline2 \u0627\u0644\u0639\u0631\u0628\u064a\u0629"),
            Agent.Turn("assistant", "", "c1", "list_dir", "{\"path\":\"/home/p\"}"), Agent.Turn("tool", "a.txt", "c1"))
        assertEquals(turns, AgentWire.loadTurns(AgentWire.saveTurns(turns)))
    }

    @Test fun damagedOrForeignSavedStateIsRefusedNotGuessed() {
        assertNull(AgentWire.loadTurns(""))
        assertNull(AgentWire.loadTurns("not json"))
        assertNull(AgentWire.loadTurns("{\"v\":2,\"turns\":[]}"))
        assertNull(AgentWire.loadTurns("{\"v\":1,\"turns\":[]}"))
        assertNull(AgentWire.loadTurns("{\"v\":1,\"turns\":[{\"role\":\"boss\",\"content\":\"x\"}]}"))
        assertNull(AgentWire.loadTurns("{\"v\":1,\"turns\":[{\"role\":\"user\"}]}"))
    }

    @Test fun emptyResumeStartsAFreshRun() {
        val env = FakeEnv()
        val seen = ArrayList<List<Agent.Turn>>()
        val o = Agent.run("t", Agent.Settings(roots), env, { t -> seen.add(t.toList()); Agent.Reply.Final("ok") }, resume = emptyList())
        assertEquals(Agent.End.DONE, o.end)
        assertEquals(2, seen.first().size)
    }
}
