package dev.karim.termuxchat.core

import org.json.JSONArray
import org.json.JSONObject

/** OpenAI-style chat JSON for the agent: request building and reply parsing. No network here. */
object AgentWire {
    private fun tool(name: String, desc: String, props: Map<String, String>): JSONObject {
        val p = JSONObject(); val req = JSONArray()
        for ((k, v) in props) { p.put(k, JSONObject().put("type", "string").put("description", v)); req.put(k) }
        return JSONObject().put("type", "function").put("function", JSONObject()
            .put("name", name).put("description", desc)
            .put("parameters", JSONObject().put("type", "object").put("properties", p).put("required", req)))
    }

    fun tools(commands: Boolean): JSONArray {
        val a = JSONArray()
        a.put(tool("read_file", "Read a text file.", mapOf("path" to "Absolute path")))
        a.put(tool("list_dir", "List a folder.", mapOf("path" to "Absolute path")))
        a.put(tool("write_file", "Create or overwrite a text file. The old file is backed up first.", mapOf("path" to "Absolute path", "content" to "Full new content")))
        if (commands) a.put(tool("run_command", "Run one shell command. The user must approve it first.", mapOf("command" to "The command")))
        return a
    }

    fun messages(turns: List<Agent.Turn>): JSONArray {
        val a = JSONArray()
        for (t in turns) {
            val m = JSONObject()
            when {
                t.role == "assistant" && t.toolName != null -> {
                    m.put("role", "assistant").put("content", JSONObject.NULL)
                    m.put("tool_calls", JSONArray().put(JSONObject().put("id", t.id ?: "call").put("type", "function")
                        .put("function", JSONObject().put("name", t.toolName).put("arguments", t.argsJson ?: "{}"))))
                }
                t.role == "tool" -> m.put("role", "tool").put("tool_call_id", t.id ?: "call").put("content", t.content)
                else -> m.put("role", t.role).put("content", t.content)
            }
            a.put(m)
        }
        return a
    }

    fun request(model: String, turns: List<Agent.Turn>, commands: Boolean, maxTokens: Int = 1500): String =
        JSONObject().put("model", model).put("messages", messages(turns)).put("tools", tools(commands))
            .put("tool_choice", "auto").put("parallel_tool_calls", false).put("max_tokens", maxTokens).toString()

    /** Turns a response body into one reply. Anything unusable becomes Bad, never a guess. */
    fun parse(body: String): Agent.Reply {
        val msg = try {
            JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        } catch (e: Exception) { return Agent.Reply.Bad("not a chat reply") }
        val calls = msg.optJSONArray("tool_calls")
        if (calls != null && calls.length() > 0) {
            val c = calls.optJSONObject(0) ?: return Agent.Reply.Bad("bad tool call")
            val f = c.optJSONObject("function") ?: return Agent.Reply.Bad("bad tool call")
            val name = f.optString("name", "")
            val raw = f.optString("arguments", "{}").ifBlank { "{}" }
            val obj = try { JSONObject(raw) } catch (e: Exception) { return Agent.Reply.Bad("tool arguments are not JSON") }
            val args = LinkedHashMap<String, String>()
            for (k in obj.keys()) args[k] = obj.opt(k)?.toString() ?: ""
            return Agent.Reply.Tool(name, args, c.optString("id", "call").ifBlank { "call" }, raw)
        }
        val text = if (msg.isNull("content")) "" else msg.optString("content", "")
        return if (text.isBlank()) Agent.Reply.Bad("empty reply") else Agent.Reply.Final(text)
    }

    /** Saves a conversation so a run can be resumed later. No secrets are stored: turns hold only task text, tool calls and results. */
    fun saveTurns(turns: List<Agent.Turn>): String {
        val a = JSONArray()
        for (t in turns) a.put(JSONObject().put("role", t.role).put("content", t.content)
            .put("id", t.id ?: JSONObject.NULL).put("toolName", t.toolName ?: JSONObject.NULL).put("argsJson", t.argsJson ?: JSONObject.NULL))
        return JSONObject().put("v", 1).put("turns", a).toString()
    }

    /** The saved conversation, or null when the text is missing, damaged or from another version. Never a guess. */
    fun loadTurns(text: String): List<Agent.Turn>? {
        return try {
            val o = JSONObject(text)
            if (o.optInt("v", 0) != 1) return null
            val a = o.getJSONArray("turns")
            val out = ArrayList<Agent.Turn>()
            for (i in 0 until a.length()) {
                val t = a.getJSONObject(i)
                val role = t.getString("role")
                if (role !in listOf("system", "user", "assistant", "tool")) return null
                out.add(Agent.Turn(role, t.getString("content"),
                    if (t.isNull("id")) null else t.getString("id"),
                    if (t.isNull("toolName")) null else t.getString("toolName"),
                    if (t.isNull("argsJson")) null else t.getString("argsJson")))
            }
            if (out.isEmpty()) null else out
        } catch (e: Exception) { null }
    }
}
