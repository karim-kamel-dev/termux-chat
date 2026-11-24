package dev.karim.termuxchat

import dev.karim.termuxchat.core.Ai
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiTest {
    private val okHealth = Ai.Probe(200, "{\"status\":\"ok\"}")
    private fun props(path: String) = Ai.Probe(200, "{\"total_slots\":1,\"model_path\":\"$path\",\"build_info\":\"b1\"}")

    @Test fun classifyCoversEachPortState() {
        assertEquals(Ai.Server.Free, Ai.classify(Ai.Probe(null, refused = true), null))
        assertTrue(Ai.classify(Ai.Probe(null, error = "SocketTimeoutException"), null) is Ai.Server.Unknown)
        assertEquals(Ai.Server.Loading, Ai.classify(Ai.Probe(503, "{\"error\":{\"code\":503,\"message\":\"Loading model\"}}"), null))
        assertTrue(Ai.classify(okHealth, props("/data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf")) is Ai.Server.Ours)
        assertTrue(Ai.classify(okHealth, props("/x/other.gguf")) is Ai.Server.OtherModel)
        assertTrue(Ai.classify(okHealth, Ai.Probe(404, "nope")) is Ai.Server.Foreign)
        assertTrue(Ai.classify(okHealth, Ai.Probe(200, "{\"hello\":1}")) is Ai.Server.Foreign)
        assertTrue(Ai.classify(Ai.Probe(200, "<html>hi</html>"), null) is Ai.Server.Foreign)
        assertTrue(Ai.classify(Ai.Probe(500, "boom"), null) is Ai.Server.Foreign)
    }

    @Test fun detailShowsRawResults() {
        assertEquals("/health: connection refused", Ai.detail(Ai.Probe(null, refused = true), null))
        assertTrue(Ai.detail(Ai.Probe(null, error = "IOException: Cleartext HTTP traffic to 127.0.0.1 not permitted"), null).contains("Cleartext"))
        val d = Ai.detail(okHealth, Ai.Probe(404, "nope"))
        assertTrue(d, d.contains("/health: HTTP 200") && d.contains("/props: HTTP 404"))
    }

    @Test fun onlyFreePortAllowsStartingAndNothingElseIsFree() {
        val states = listOf(Ai.Server.Loading, Ai.Server.Ours("a"), Ai.Server.OtherModel("a"), Ai.Server.Foreign("a"), Ai.Server.Unknown("a"))
        states.forEach { assertNotEquals(Ai.Server.Free, it) }
    }

    @Test fun sseParsing() {
        assertEquals(Ai.Sse.Text("Hel"), Ai.parseSse("data: {\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}"))
        assertEquals(Ai.Sse.Done, Ai.parseSse("data: [DONE]"))
        assertEquals(Ai.Sse.Skip, Ai.parseSse("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}"))
        assertEquals(Ai.Sse.Skip, Ai.parseSse(": keepalive"))
        assertEquals(Ai.Sse.Skip, Ai.parseSse("data: {broken"))
        assertEquals(Ai.Sse.Skip, Ai.parseSse(""))
    }

    @Test fun nullContentIsNeverShownAsText() {
        // First chunk from llama-server carries "content": null; org.json would turn that into the word "null".
        assertEquals(Ai.Sse.Skip, Ai.parseSse("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":null}}]}"))
        assertEquals(Ai.Sse.Skip, Ai.parseSse("data: {\"choices\":[{\"delta\":{\"content\":\"\"}}]}"))
        assertEquals(Ai.Sse.Text("null"), Ai.parseSse("data: {\"choices\":[{\"delta\":{\"content\":\"null\"}}]}"))
    }

    @Test fun settingsDefaultsMatchOldRequestAndCustomOnesAreSent() {
        val o = org.json.JSONObject(Ai.requestJson(listOf(Ai.Msg(true, "hi"))))
        assertEquals(400, o.getInt("max_tokens")); assertFalse(o.has("temperature")); assertFalse(o.has("top_k")); assertEquals(2, o.getJSONArray("messages").length()); assertEquals("system", o.getJSONArray("messages").getJSONObject(0).getString("role")); assertEquals(Ai.DEFAULT_SYSTEM, o.getJSONArray("messages").getJSONObject(0).getString("content"))
        val (st, err) = Ai.parseSettings("0.5", "0.9", "20", "0.05", "1.1", "128", "Answer in Arabic.", "4", "1024")
        assertNull(err)
        val o2 = org.json.JSONObject(Ai.requestJson(listOf(Ai.Msg(true, "hi")), st!!))
        assertEquals(0.5, o2.getDouble("temperature"), 0.0); assertEquals(20, o2.getInt("top_k")); assertEquals(128, o2.getInt("max_tokens"))
        assertEquals("system", o2.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals(st, Ai.settingsFromJson(Ai.settingsToJson(st)))
        assertEquals(Ai.Settings(), Ai.settingsFromJson(null))
    }

    @Test fun settingsRejectBadValues() {
        assertNotNull(Ai.parseSettings("abc", "", "", "", "", "400", "", "", "").second)
        assertNotNull(Ai.parseSettings("", "2", "", "", "", "400", "", "", "").second)
        assertNotNull(Ai.parseSettings("", "", "", "", "", "0", "", "", "").second)
        assertNotNull(Ai.parseSettings("", "", "", "", "", "400", "", "99", "").second)
        assertNotNull(Ai.parseSettings("", "", "", "", "", "400", "", "", "10").second)
        assertNull(Ai.parseSettings("", "", "", "", "", "", "", "", "").second)
    }

    @Test fun defaultLaunchIsHisOriginalCommand() {
        assertEquals("-c 2048", Ai.launchArgs(null, null))
        assertEquals("-c 1024 -t 4", Ai.launchArgs(1024, 4))
        assertTrue(Ai.startScript().contains("--host 127.0.0.1 --port 8080 -c 2048"))
        assertFalse(Ai.startScript().contains(" -t "))
    }

    @Test fun trimKeepsNewestAndAlwaysLast() {
        val h = (1..10).map { Ai.Msg(it % 2 == 1, "x".repeat(900)) }
        val t = Ai.trim(h)
        assertTrue(t.size in 2..4)
        assertSame(h.last(), t.last())
        val huge = listOf(Ai.Msg(true, "y".repeat(9000)))
        assertEquals(1, Ai.trim(huge).size)
    }

    @Test fun requestIsStreamingAndLocalOnly() {
        val j = Ai.requestJson(listOf(Ai.Msg(true, "hi \"there\"")))
        val o = org.json.JSONObject(j)
        assertTrue(o.getBoolean("stream"))
        assertEquals("user", o.getJSONArray("messages").getJSONObject(o.getJSONArray("messages").length() - 1).getString("role"))
        assertEquals("http://127.0.0.1:8080", Ai.BASE)
    }

    @Test fun scriptsUseExactCommandAndLoopbackOnly() {
        val s = Ai.startScript()
        assertTrue(s.contains("--host 127.0.0.1 --port 8080 -c 2048"))
        assertFalse(s.contains("0.0.0.0"))
        assertFalse(s.contains("pkill")); assertFalse(s.contains("killall")); assertFalse(s.contains("curl")); assertFalse(s.contains("wget"))
        assertFalse(Ai.stopScript().contains("pkill")); assertFalse(Ai.stopScript().contains("killall"))
    }

    // ---- real bash, with a small real executable standing in for llama-server ----
    private fun sh(home: File, script: String): Pair<Int, String> {
        val p = ProcessBuilder("bash", "-c", script).apply { environment()["HOME"] = home.path; redirectErrorStream(true) }.start()
        val out = p.inputStream.bufferedReader().readText()
        return p.waitFor() to out.trim()
    }

    private fun fakeHome(): File? {
        val home = Files.createTempDirectory("aih").toFile()
        File(home, "llama.cpp/build/bin").mkdirs(); File(home, "llama.cpp/models").mkdirs()
        File(home, "llama.cpp/models/qwen1.5b.gguf").writeText("x")
        val c = File(home, "f.c"); c.writeText("#include <unistd.h>\nint main(){sleep(120);return 0;}")
        val r = ProcessBuilder("gcc", c.path, "-o", File(home, "llama.cpp/build/bin/llama-server").path).start().waitFor()
        return if (r == 0) home else null
    }

    @Test fun startIsOnceStopOnlyStopsOurs() {
        val home = fakeHome(); assumeTrue(home != null); home!!
        val (c1, o1) = sh(home, Ai.startScript())
        assertEquals(o1, 0, c1); assertTrue(o1, o1.startsWith("started pid"))
        val pid = o1.substringAfter("started pid ").substringBefore(" ").toInt()
        assertTrue(File("/proc/$pid").exists())
        // second start refuses, no second process
        val (c2, o2) = sh(home, Ai.startScript())
        assertEquals(3, c2); assertTrue(o2, o2.contains("already started"))
        // stop kills exactly that pid
        val (c3, o3) = sh(home, Ai.stopScript())
        assertEquals(o3, 0, c3); assertTrue(o3, o3.startsWith("stopped"))
        Thread.sleep(300)
        assertFalse(File("/proc/$pid/stat").exists() && File("/proc/$pid/stat").readText().split(" ")[2] != "Z")
        assertFalse(File(home, ".cache/termux-chat/llama.pid").exists())
    }

    @Test fun customLaunchOptionsStartAndStopOwnProcessOnly() {
        val home = fakeHome(); assumeTrue(home != null); home!!
        val (c1, o1) = sh(home, Ai.startScript(1024, 4))
        assertEquals(o1, 0, c1); assertTrue(o1, o1.contains("-c 1024 -t 4"))
        val pid = o1.substringAfter("started pid ").substringBefore(" ").toInt()
        assertTrue(File("/proc/$pid/cmdline").readText().replace('\u0000', ' ').endsWith("--port 8080 -c 1024 -t 4 "))
        val (c2, o2) = sh(home, Ai.startScript()); assertEquals(o2, 3, c2)
        val (c3, o3) = sh(home, Ai.stopScript()); assertEquals(o3, 0, c3); assertTrue(o3, o3.startsWith("stopped"))
        assertFalse(File(home, ".cache/termux-chat/llama.cmd").exists())
    }

    @Test fun stopRefusesWithoutRecordAndForForeignOrReusedPid() {
        val home = fakeHome(); assumeTrue(home != null); home!!
        // no record: refuse
        val (c0, o0) = sh(home, Ai.stopScript()); assertEquals(3, c0); assertTrue(o0, o0.contains("no record"))
        // a foreign process with a forged record (wrong command line)
        val foreign = ProcessBuilder("sleep", "60").start()
        try {
            val pid = (Process::class.java.getMethod("pid").invoke(foreign) as Long)
            val st = File("/proc/$pid/stat").readText().substringAfterLast(')').trim().split(" ")[19]
            File(home, ".cache/termux-chat").mkdirs()
            File(home, ".cache/termux-chat/llama.pid").writeText("$pid $st\n")
            val (c1, o1) = sh(home, Ai.stopScript())
            assertEquals(o1, 3, c1); assertTrue(foreign.isAlive)
            // reused pid: right command line is not enough, start time must match too
            File(home, ".cache/termux-chat/llama.pid").writeText("$pid 1\n")
            val (c2, _) = sh(home, Ai.stopScript()); assertEquals(3, c2); assertTrue(foreign.isAlive)
        } finally { foreign.destroyForcibly() }
    }

    @Test fun startRefusesMissingFiles() {
        val home = Files.createTempDirectory("aih2").toFile()
        val (c, o) = sh(home, Ai.startScript())
        assertEquals(3, c); assertTrue(o, o.contains("not found"))
    }

    @Test fun modelListKeepsSpacesAndLaunchCommandQuotesThem() {
        val l = Ai.parseModelList("qwen1.5b.gguf\nmy model.gguf\nit's here.gguf\nsmall-0.5b.Q4_K_M.gguf\nnotes.txt\nqwen1.5b.gguf\n.hidden.gguf\n")
        assertEquals(listOf("it's here.gguf", "my model.gguf", "qwen1.5b.gguf", "small-0.5b.Q4_K_M.gguf"), l)
        assertEquals("\$HOME/llama.cpp/build/bin/llama-server -m \"\$HOME\"/llama.cpp/models/'qwen1.5b.gguf' --host 127.0.0.1 --port 8080 -c 2048", Ai.launchCommand("qwen1.5b.gguf"))
        assertTrue(Ai.launchCommand("my model.gguf")!!.contains("'my model.gguf'"))
        assertTrue(Ai.launchCommand("it's here.gguf")!!.contains("'it'\\''s here.gguf'"))
        assertNull(Ai.launchCommand("../x.gguf")); assertNull(Ai.launchCommand("x.txt")); assertNull(Ai.launchCommand("a\nb.gguf"))
        assertFalse(Ai.listModelsScript().contains("kill")); assertFalse(Ai.listModelsScript().contains("rm "))
    }

    @Test fun listingAndLaunchCommandWorkInARealShellWithSpaces() {
        val dir = java.nio.file.Files.createTempDirectory("tc").toFile()
        val m = java.io.File(dir, "llama.cpp/models").apply { mkdirs() }
        java.io.File(m, "my model.gguf").writeText("x"); java.io.File(m, "it's here.gguf").writeText("x"); java.io.File(m, "plain.gguf").writeText("x"); java.io.File(m, "n.txt").writeText("x")
        fun sh(script: String): String { val p = ProcessBuilder("bash", "-c", script).also { it.environment()["HOME"] = dir.path }.redirectErrorStream(true).start(); val o = p.inputStream.bufferedReader().readText(); p.waitFor(); return o }
        assertEquals(listOf("it's here.gguf", "my model.gguf", "plain.gguf"), Ai.parseModelList(sh(Ai.listModelsScript())))
        // the quoted model argument reaches a program as exactly one argument that names the real file
        for (f in listOf("my model.gguf", "it's here.gguf")) {
            val c = Ai.launchCommand(f)!!.substringAfter("-m ").substringBefore(" --host")
            assertEquals(java.io.File(m, f).path, sh("printf '%s' $c"))
        }
    }

    @Test fun templateInfoIsReadOnlyAndHonest() {
        assertTrue(Ai.templateInfo(Ai.Probe(200, "{\"chat_template\":\"{% for m in messages %}x{% endfor %}\",\"eos_token\":\"<|im_end|>\"}")).contains("starts: {% for"))
        assertTrue(Ai.templateInfo(Ai.Probe(200, "{\"total_slots\":1}")).contains("not shown by /props"))
        assertTrue(Ai.templateInfo(null).contains("not available"))
    }

    @Test fun friendlyStatusHasNoTechnicalText() {
        assertEquals("Ready.", Ai.friendly(Ai.Server.Ours("/x/qwen1.5b.gguf"), false))
        assertFalse(Ai.friendly(Ai.Server.Unknown("HTTP 500 {\"x\":1}"), false).contains("500"))
        assertTrue(Ai.friendly(Ai.Server.Free, false).contains("Termux"))
    }
}
