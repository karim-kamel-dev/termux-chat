package dev.karim.termuxchat

import dev.karim.termuxchat.core.Agent
import dev.karim.termuxchat.core.AgentStore
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AgentStoreTest {
    private fun dir(): File = java.nio.file.Files.createTempDirectory("agentstore").toFile()
    private val turns = listOf(
        Agent.Turn("system", "s"), Agent.Turn("user", "do the thing"),
        Agent.Turn("assistant", "", "c1", "run_command", "{\"command\":\"ls\"}"))

    @Test fun roundTrip() {
        val s = AgentStore(dir()); assertFalse(s.exists()); assertNull(s.load())
        s.save(turns); assertTrue(s.exists()); assertEquals(turns, s.load())
    }
    @Test fun summaryShowsUnansweredCall() {
        val s = AgentStore(dir()); s.save(turns)
        val m = s.summary()!!; assertEquals("do the thing", m.task); assertEquals(1, m.unansweredCalls)
        s.save(turns + Agent.Turn("tool", "ok", "c1")); assertEquals(0, s.summary()!!.unansweredCalls)
    }
    @Test fun damagedFileIsNotLoaded() {
        val d = dir(); val s = AgentStore(d); s.save(turns)
        File(d, "agent-run.json").writeText("{not json"); assertNull(s.load()); assertNull(s.summary())
    }
    @Test fun foreignVersionIsNotLoaded() {
        val d = dir(); File(d, "agent-run.json").writeText("{\"v\":2,\"turns\":[]}"); assertNull(AgentStore(d).load())
    }
    @Test fun tooLargeFailsToSaveAndKeepsOldFile() {
        val d = dir(); val s = AgentStore(d, maxBytes = 400); s.save(turns)
        try { s.save(turns + Agent.Turn("tool", "x".repeat(1000), "c1")); fail("should throw") } catch (e: java.io.IOException) {}
        assertEquals(turns, s.load())
    }
    @Test fun clearRemovesEverything() {
        val d = dir(); val s = AgentStore(d); s.save(turns); File(d, "agent-run.json.tmp").writeText("x")
        s.clear(); assertFalse(s.exists()); assertFalse(File(d, "agent-run.json.tmp").exists())
    }
    @Test fun saveFailureStopsTheAgentBeforeAnyCommand() {
        val d = dir(); val blocked = File(d, "file"); blocked.writeText("x")
        val s = AgentStore(File(blocked, "sub")) // parent is a file, so saving must throw
        var ran = false
        val env = object : Agent.Env {
            override fun read(path: String) = ""; override fun write(path: String, text: String) {}
            override fun list(path: String) = emptyList<String>(); override fun exists(path: String) = false
            override fun backup(path: String) = ""; override fun run(command: String): Pair<Int, String> { ran = true; return 0 to "" }
        }
        var n = 0
        val o = Agent.run("t", Agent.Settings(roots = listOf("/"), commandsEnabled = true), env,
            model = { if (n++ == 0) Agent.Reply.Tool("run_command", mapOf("command" to "ls"), "c1", "{\"command\":\"ls\"}") else Agent.Reply.Final("x") },
            confirm = { true }, onTurns = { s.save(it) })
        assertFalse(ran); assertEquals(Agent.End.MODEL_FAILED, o.end)
    }
}
