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

class AgentReplayGapTest {
    private val roots = listOf("/home/p")

    @Test fun theCallIsRecordedBeforeItRunsAndTheResultAfter() {
        val snaps = ArrayList<List<Agent.Turn>>()
        var atRun: List<Agent.Turn> = emptyList()
        val env = object : Agent.Env {
            override fun read(path: String) = ""
            override fun write(path: String, text: String) {}
            override fun list(path: String) = emptyList<String>()
            override fun exists(path: String) = false
            override fun backup(path: String) = path
            override fun run(command: String): Pair<Int, String> { atRun = snaps.last(); return 0 to "ok" }
        }
        val q = ArrayDeque(listOf<Agent.Reply>(Agent.Reply.Tool("run_command", mapOf("command" to "echo hi"), "c1", "{\"command\":\"echo hi\"}"), Agent.Reply.Final("done")))
        Agent.run("t", Agent.Settings(roots), env, { q.removeFirst() }, confirm = { true }, onTurns = { snaps.add(it) })
        // when the command ran, the last saved state ended with the call and had no result yet
        assertEquals("assistant", atRun.last().role); assertEquals("run_command", atRun.last().toolName)
        assertTrue(atRun.none { it.role == "tool" })
        // afterwards the result was saved
        assertEquals("tool", snaps.last().last().role)
    }

    @Test fun aSavedCallWithoutResultIsNeverRunAgainOnResume() {
        val env = FakeEnv()
        val saved = listOf(Agent.Turn("system", "s"), Agent.Turn("user", "task"),
            Agent.Turn("assistant", "", "c9", "run_command", "{\"command\":\"rm -rf x\"}"))
        val seen = ArrayList<List<Agent.Turn>>()
        val o = Agent.run("task", Agent.Settings(roots), env, { t -> seen.add(t.toList()); Agent.Reply.Final("checked") }, confirm = { true }, resume = saved)
        assertEquals(Agent.End.DONE, o.end)
        assertTrue(env.ran.isEmpty())
        val tool = seen.first().last()
        assertEquals("tool", tool.role); assertEquals("c9", tool.id)
        assertTrue(tool.content.contains("NOT run again"))
    }

    @Test fun aCompleteSavedConversationGetsNoExtraNote() {
        val env = FakeEnv()
        val saved = listOf(Agent.Turn("system", "s"), Agent.Turn("user", "task"),
            Agent.Turn("assistant", "", "c1", "list_dir", "{}"), Agent.Turn("tool", "a", "c1"))
        val seen = ArrayList<List<Agent.Turn>>()
        Agent.run("task", Agent.Settings(roots), env, { t -> seen.add(t.toList()); Agent.Reply.Final("ok") }, resume = saved)
        assertEquals(4, seen.first().size)
    }

    @Test fun ifTheCheckpointCannotBeSavedNothingRuns() {
        val env = FakeEnv()
        val q = ArrayDeque(listOf<Agent.Reply>(Agent.Reply.Tool("run_command", mapOf("command" to "echo hi"), "c1", "{}"), Agent.Reply.Final("done")))
        val o = Agent.run("t", Agent.Settings(roots), env, { q.removeFirst() }, confirm = { true }, onTurns = { throw RuntimeException("disk full") })
        assertEquals(Agent.End.MODEL_FAILED, o.end)
        assertTrue(o.text.contains("not run"))
        assertTrue(env.ran.isEmpty())
        assertTrue(o.turns.none { it.toolName == "run_command" })
    }

    @Test fun onlyTheCallsWithoutResultsAreClosedAndNeverReplayed() {
        val env = FakeEnv(mutableMapOf("/home/p/a.txt" to "x"))
        val saved = listOf(Agent.Turn("system", "s"), Agent.Turn("user", "task"),
            Agent.Turn("assistant", "", "c1", "list_dir", "{}"), Agent.Turn("tool", "a.txt", "c1"),
            Agent.Turn("assistant", "", "c2", "run_command", "{\"command\":\"x\"}"),
            Agent.Turn("assistant", "", "c3", "list_dir", "{}"), Agent.Turn("tool", "a.txt", "c3"))
        val seen = ArrayList<List<Agent.Turn>>()
        Agent.run("task", Agent.Settings(roots), env, { t -> seen.add(t.toList()); Agent.Reply.Final("ok") }, confirm = { true }, resume = saved)
        assertTrue(env.ran.isEmpty())
        val turns = seen.first()
        val c2 = turns.indexOfFirst { it.id == "c2" && it.role == "assistant" }
        assertEquals("tool", turns[c2 + 1].role); assertEquals("c2", turns[c2 + 1].id)
        assertTrue(turns[c2 + 1].content.contains("NOT run again"))
        assertEquals(1, turns.count { it.role == "tool" && it.content.contains("NOT run again") })
        assertEquals("a.txt", turns.first { it.id == "c1" && it.role == "tool" }.content)
    }
}
