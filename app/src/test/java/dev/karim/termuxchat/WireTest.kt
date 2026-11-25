package dev.karim.termuxchat

import com.sun.net.httpserver.HttpServer
import dev.karim.termuxchat.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress

class WireTest {
    private fun reply(content: String?, call: String? = null, args: String = "{}", id: String = "c1"): String {
        val m = JSONObject().put("role", "assistant").put("content", content ?: JSONObject.NULL)
        if (call != null) m.put("tool_calls", org.json.JSONArray().put(JSONObject().put("id", id).put("type", "function").put("function", JSONObject().put("name", call).put("arguments", args))))
        return JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("message", m))).toString()
    }

    @Test fun parsesToolCall() {
        val r = AgentWire.parse(reply(null, "write_file", """{"path":"/a","content":"x\ny"}""")) as Agent.Reply.Tool
        assertEquals("write_file", r.name); assertEquals("/a", r.args["path"]); assertEquals("x\ny", r.args["content"]); assertEquals("c1", r.id)
    }
    @Test fun parsesFinalText() { assertEquals(Agent.Reply.Final("done"), AgentWire.parse(reply("done"))) }
    @Test fun badShapesAreBadNotGuesses() {
        assertTrue(AgentWire.parse("nope") is Agent.Reply.Bad)
        assertTrue(AgentWire.parse(reply("   ")) is Agent.Reply.Bad)
        assertTrue(AgentWire.parse(reply(null, "read_file", "{not json")) is Agent.Reply.Bad)
        assertTrue(AgentWire.parse("""{"choices":[]}""") is Agent.Reply.Bad)
    }
    @Test fun malformedToolNamePassesThroughForTheLoopToReject() {
        val r = AgentWire.parse(reply(null, "write<|channel|>commentary", """{"path":"/a"}""")) as Agent.Reply.Tool
        assertFalse(r.name in Agent.TOOLS)
    }
    @Test fun requestShapeAndNoKeyInside() {
        val turns = listOf(Agent.Turn("system", "s"), Agent.Turn("user", "u"), Agent.Turn("assistant", "", "c1", "read_file", """{"path":"/a"}"""), Agent.Turn("tool", "text", "c1"))
        val j = JSONObject(AgentWire.request("m", turns, commands = true))
        val ms = j.getJSONArray("messages")
        assertEquals("assistant", ms.getJSONObject(2).getString("role")); assertEquals("c1", ms.getJSONObject(2).getJSONArray("tool_calls").getJSONObject(0).getString("id"))
        assertEquals("tool", ms.getJSONObject(3).getString("role")); assertEquals("c1", ms.getJSONObject(3).getString("tool_call_id"))
        assertEquals(4, j.getJSONArray("tools").length()); assertFalse(j.getBoolean("parallel_tool_calls"))
        assertEquals(3, JSONObject(AgentWire.request("m", turns, commands = false)).getJSONArray("tools").length())
    }

    private fun withServer(code: Int, headers: Map<String, String> = emptyMap(), body: String = "{}", f: (String, () -> List<String>) -> Unit) {
        val seen = ArrayList<String>()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            seen.add((ex.requestHeaders.getFirst("Authorization") ?: "") + "|" + ex.requestHeaders.getFirst("User-Agent") + "|" + String(ex.requestBody.readBytes()))
            headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
            val b = body.toByteArray(); ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        s.start()
        try { GroqClient.testUrl = "http://127.0.0.1:${s.address.port}/x"; f(GroqClient.testUrl!!) { seen } } finally { GroqClient.testUrl = null; s.stop(0) }
    }

    @Test fun httpOutcomes() {
        withServer(200, body = "BODY") { _, seen -> assertEquals(Router.Outcome.Ok("BODY"), GroqClient.call("K", "{\"a\":1}")); assertEquals("Bearer K|TermuxChat/0.1|{\"a\":1}", seen()[0]) }
        withServer(429, mapOf("retry-after" to "7")) { _, _ -> assertEquals(Router.Outcome.RateLimited(7.0), GroqClient.call("K", "{}")) }
        withServer(429) { _, _ -> assertEquals(Router.Outcome.RateLimited(null), GroqClient.call("K", "{}")) }
        withServer(401) { _, _ -> assertEquals(Router.Outcome.AuthError(401), GroqClient.call("K", "{}")) }
        withServer(503) { _, _ -> assertEquals(Router.Outcome.ServerError(503), GroqClient.call("K", "{}")) }
        withServer(400) { _, _ -> assertTrue(GroqClient.call("K", "{}") is Router.Outcome.BadReply) }
    }
    @Test fun connectionRefusedIsNetworkError() {
        GroqClient.testUrl = "http://127.0.0.1:1/x"
        try { assertEquals(Router.Outcome.NetworkError, GroqClient.call("K", "{}", 2000)) } finally { GroqClient.testUrl = null }
    }
    @Test fun endToEndLoopWithRouterAndFakeServer() {
        // first provider rate limited, second answers with a tool call then a final text
        val files = FakeEnv(mutableMapOf("/home/p/a.txt" to "hello"))
        val replies = ArrayDeque(listOf(reply(null, "read_file", """{"path":"/home/p/a.txt"}"""), reply("it says hello")))
        var calls = 0; val models = ArrayList<String>()
        val router = Router(listOf("m1", "m2")) { 0L }
        val o = Agent.run("what is in a.txt", Agent.Settings(listOf("/home/p")), files, { turns ->
            val res = router.route { m -> models.add(m); calls++; if (m == "m1") Router.Outcome.RateLimited(5.0) else Router.Outcome.Ok(replies.removeFirst()) }
            when (res) { is Router.Result.Ok -> AgentWire.parse(res.text); else -> throw RuntimeException("no provider") }
        })
        assertEquals(Agent.End.DONE, o.end); assertEquals("it says hello", o.text); assertEquals(1, o.steps.size)
    }
}
