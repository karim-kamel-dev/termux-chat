package dev.karim.termuxchat

import dev.karim.termuxchat.core.*
import org.junit.Assert.*
import org.junit.Test

class FakeEnv(val files: MutableMap<String, String> = mutableMapOf(), val cmdOut: Pair<Int, String> = 0 to "ok") : Agent.Env {
    val ran = ArrayList<String>()
    override fun read(path: String) = files[path] ?: error("no such file")
    override fun write(path: String, text: String) { files[path] = text }
    override fun list(path: String) = files.keys.filter { it.startsWith(path.trimEnd('/') + "/") }.sorted()
    override fun exists(path: String) = path in files
    override fun backup(path: String): String { val b = "$path.bak"; files[b] = files[path]!!; return b }
    override fun run(command: String): Pair<Int, String> { ran.add(command); return cmdOut }
}

class AgentTest {
    private val roots = listOf("/home/p")
    private fun script(vararg r: Agent.Reply): (List<Agent.Turn>) -> Agent.Reply { val q = ArrayDeque(r.toList()); return { q.removeFirst() } }
    private fun tool(n: String, vararg kv: Pair<String, String>) = Agent.Reply.Tool(n, mapOf(*kv))

    @Test fun normalizeResolvesDots() {
        assertEquals("/home/p/a", Agent.normalize("/home/p/./b/../a"))
        assertNull(Agent.normalize("rel/x")); assertNull(Agent.normalize("/.."))
        assertEquals("/", Agent.normalize("/"))
    }
    @Test fun allowedChecksRootsNotPrefixes() {
        assertTrue(Agent.allowed("/home/p/x", roots)); assertTrue(Agent.allowed("/home/p", roots))
        assertFalse(Agent.allowed("/home/pp/x", roots)); assertFalse(Agent.allowed("/home/p/../q", roots))
        assertFalse(Agent.allowed("/etc/passwd", roots)); assertFalse(Agent.allowed("/x", listOf("/")))
    }
    @Test fun clipsLongResults() {
        val c = Agent.clip("a".repeat(5000)); assertTrue(c.length < 2100); assertTrue(c.contains("3000 more"))
        assertEquals("short", Agent.clip("short"))
    }
    @Test fun writesWithBackupThenReadsThenFinishes() {
        val env = FakeEnv(mutableMapOf("/home/p/a.txt" to "old"))
        val o = Agent.run("t", Agent.Settings(roots), env, script(
            tool("write_file", "path" to "/home/p/a.txt", "content" to "new"),
            tool("read_file", "path" to "/home/p/a.txt"),
            Agent.Reply.Final("done")))
        assertEquals(Agent.End.DONE, o.end); assertEquals("done", o.text)
        assertEquals("new", env.files["/home/p/a.txt"]); assertEquals("old", env.files["/home/p/a.txt.bak"])
        assertEquals(2, o.steps.size); assertTrue(o.steps.all { it.ok }); assertTrue(o.steps[0].result.contains("backup"))
    }
    @Test fun newFileHasNoBackup() {
        val env = FakeEnv()
        Agent.run("t", Agent.Settings(roots), env, script(tool("write_file", "path" to "/home/p/n.txt", "content" to "x"), Agent.Reply.Final("ok")))
        assertEquals(setOf("/home/p/n.txt"), env.files.keys)
    }
    @Test fun outsidePathDenied() {
        val env = FakeEnv(mutableMapOf("/etc/x" to "secret"))
        val o = Agent.run("t", Agent.Settings(roots), env, script(tool("read_file", "path" to "/etc/x"), Agent.Reply.Final("ok")))
        assertFalse(o.steps[0].ok); assertTrue(o.steps[0].result.startsWith("denied"))
        assertFalse(o.steps[0].result.contains("secret"))
    }
    @Test fun dotDotEscapeDenied() {
        val env = FakeEnv(mutableMapOf("/etc/x" to "secret"))
        val o = Agent.run("t", Agent.Settings(roots), env, script(tool("write_file", "path" to "/home/p/../../etc/x", "content" to "z"), Agent.Reply.Final("ok")))
        assertFalse(o.steps[0].ok); assertEquals("secret", env.files["/etc/x"])
    }
    @Test fun commandsNeverRunWithoutApproval() {
        val env = FakeEnv()
        val o = Agent.run("t", Agent.Settings(roots), env, script(tool("run_command", "command" to "ls"), Agent.Reply.Final("ok")))
        assertTrue(env.ran.isEmpty()); assertEquals("declined by the user", o.steps[0].result)
    }
    @Test fun commandsOffInSettings() {
        val env = FakeEnv()
        val o = Agent.run("t", Agent.Settings(roots, commandsEnabled = false), env, script(tool("run_command", "command" to "ls"), Agent.Reply.Final("ok")), confirm = { true })
        assertTrue(env.ran.isEmpty()); assertTrue(o.steps[0].result.contains("turned off"))
    }
    @Test fun everyCommandAsksAndOnlyApprovedOnesRun() {
        val env = FakeEnv(); val asked = ArrayList<String>()
        val o = Agent.run("t", Agent.Settings(roots), env, script(tool("run_command", "command" to "ls"), tool("run_command", "command" to "rm -rf x"), tool("run_command", "command" to "git status"), Agent.Reply.Final("ok")),
            confirm = { asked.add(it); !it.startsWith("rm") })
        assertEquals(listOf("ls", "rm -rf x", "git status"), asked); assertEquals(listOf("ls", "git status"), env.ran)
        assertEquals("declined by the user", o.steps[1].result)
    }
    @Test fun failedCommandMarkedNotOk() {
        val env = FakeEnv(cmdOut = 2 to "boom")
        val o = Agent.run("t", Agent.Settings(roots), env, script(tool("run_command", "command" to "false"), Agent.Reply.Final("ok")), confirm = { true })
        assertFalse(o.steps[0].ok); assertTrue(o.steps[0].result.startsWith("exit 2"))
    }
    @Test fun maxStepsStops() {
        val env = FakeEnv(mutableMapOf("/home/p/a" to "x"))
        val loop = { _: List<Agent.Turn> -> tool("read_file", "path" to "/home/p/a") }
        val o = Agent.run("t", Agent.Settings(roots, maxSteps = 3), env, loop)
        assertEquals(Agent.End.MAX_STEPS, o.end); assertEquals(3, o.steps.size)
    }
    @Test fun stopWorksBetweenSteps() {
        val env = FakeEnv(mutableMapOf("/home/p/a" to "x")); var n = 0
        val o = Agent.run("t", Agent.Settings(roots), env, { tool("read_file", "path" to "/home/p/a") }, stopped = { n++ >= 2 })
        assertEquals(Agent.End.STOPPED, o.end); assertEquals(2, o.steps.size)
    }
    @Test fun malformedToolNameRejectedThenRecovers() {
        val env = FakeEnv(mutableMapOf("/home/p/a" to "x")); val seen = ArrayList<String>()
        val q = ArrayDeque(listOf<Agent.Reply>(tool("write<|channel|>commentary"), tool("read_file", "path" to "/home/p/a"), Agent.Reply.Final("ok")))
        val o = Agent.run("t", Agent.Settings(roots), env, { t -> seen.add(t.last().content); q.removeFirst() })
        assertEquals(Agent.End.DONE, o.end); assertFalse(o.steps[0].ok); assertTrue(o.steps[1].ok)
        assertTrue(seen[1].contains("read_file"))
    }
    @Test fun twoBadRepliesInARowEndTheRun() {
        val o = Agent.run("t", Agent.Settings(roots), FakeEnv(), script(tool("nope"), Agent.Reply.Bad("garbled")))
        assertEquals(Agent.End.MODEL_ERROR, o.end)
    }
    @Test fun modelFailureReported() {
        val o = Agent.run("t", Agent.Settings(roots), FakeEnv(), { throw RuntimeException("all providers failed") })
        assertEquals(Agent.End.MODEL_FAILED, o.end); assertEquals("all providers failed", o.text)
    }
    @Test fun missingArgsAndToolErrorsAreResultsNotCrashes() {
        val env = FakeEnv()
        val o = Agent.run("t", Agent.Settings(roots), env, script(tool("read_file"), tool("read_file", "path" to "/home/p/none"), Agent.Reply.Final("ok")))
        assertEquals(Agent.End.DONE, o.end); assertTrue(o.steps[0].result.startsWith("missing")); assertTrue(o.steps[1].result.startsWith("error"))
    }
    @Test fun logTextHasStepsAndEnd() {
        val o = Agent.run("t", Agent.Settings(roots), FakeEnv(), script(tool("list_dir", "path" to "/home/p"), Agent.Reply.Final("fin")))
        val l = Agent.logText(o); assertTrue(l.startsWith("1. list_dir ok")); assertTrue(l.endsWith("end: done\nfin"))
    }
}

class LinkEnv(val links: Map<String, String>, val failResolve: Boolean = false) : Agent.Env {
    val touched = ArrayList<String>()
    override fun read(path: String): String { touched.add("r:$path"); return "x" }
    override fun write(path: String, text: String) { touched.add("w:$path") }
    override fun list(path: String): List<String> { touched.add("l:$path"); return emptyList() }
    override fun exists(path: String) = false
    override fun backup(path: String) = "$path.bak"
    override fun run(command: String) = 0 to ""
    override fun resolve(path: String): String? {
        if (failResolve) return null
        val hit = links.keys.filter { path == it || path.startsWith("$it/") }.maxByOrNull { it.length } ?: return path
        return links[hit] + path.removePrefix(hit)
    }
}

class SymlinkTest {
    private val s = Agent.Settings(listOf("/home/p"))
    private fun once(env: Agent.Env, name: String, vararg kv: Pair<String, String>): Agent.Step {
        val q = ArrayDeque(listOf<Agent.Reply>(Agent.Reply.Tool(name, mapOf(*kv)), Agent.Reply.Final("x")))
        return Agent.run("t", s, env, { q.removeFirst() }).steps[0]
    }
    @Test fun linkOutOfRootDeniedForReadListWrite() {
        val env = LinkEnv(mapOf("/home/p/out" to "/etc"))
        for (st in listOf(once(env, "read_file", "path" to "/home/p/out/passwd"), once(env, "list_dir", "path" to "/home/p/out"),
            once(env, "write_file", "path" to "/home/p/out/new.txt", "content" to "a"), once(env, "write_file", "path" to "/home/p/out/sub/new.txt", "content" to "a"))) {
            assertFalse(st.ok); assertTrue(st.result.startsWith("denied"))
        }
        assertTrue(env.touched.isEmpty())
    }
    @Test fun linkInsideRootAllowed() {
        val env = LinkEnv(mapOf("/home/p/a" to "/home/p/b"))
        assertTrue(once(env, "read_file", "path" to "/home/p/a/f").ok)
        assertEquals(listOf("r:/home/p/b/f"), env.touched)
    }
    @Test fun failsClosedWhenResolutionFails() {
        val env = LinkEnv(emptyMap(), failResolve = true)
        assertFalse(once(env, "read_file", "path" to "/home/p/f").ok)
        assertTrue(env.touched.isEmpty())
    }
    @Test fun rootThatIsItselfALinkStillWorks() {
        val env = LinkEnv(mapOf("/home/p" to "/real/p"))
        assertTrue(once(env, "read_file", "path" to "/home/p/f").ok)
        assertEquals(listOf("r:/real/p/f"), env.touched)
    }
}
