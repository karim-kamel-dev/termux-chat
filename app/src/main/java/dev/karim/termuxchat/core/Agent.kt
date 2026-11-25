package dev.karim.termuxchat.core

/**
 * Agent loop core. Pure logic: no network, no Android, no files. The model and the tools are
 * passed in, so tests use fakes and the app wires the real ones later.
 *
 * Safety rules enforced here:
 *  - only the four named tools exist; a malformed tool name is rejected, never guessed;
 *  - file tools only touch paths under the allowed roots (checked on the normalized path);
 *  - every run_command is shown to the user and runs only after a yes (confirm is called for each one; the
 *    default confirm says no, so nothing runs unless a caller wires a real approval). The settings can also turn commands off;
 *  - the loop stops at maxSteps or when the user stops it;
 *  - a file is backed up before it is overwritten;
 *  - every result handed back to the model is clipped.
 * Allowed roots do NOT limit what a shell command can touch. That is why every command needs a yes.
 */
object Agent {
    const val MAX_RESULT_CHARS = 2000
    const val MAX_BAD_IN_A_ROW = 2
    const val DANGLING_NOTE = "error: the app stopped before the result of this call was saved. It may or may not have run. It was NOT run again. Check the current state (list or read the files) before repeating anything."

    val TOOLS = listOf("read_file", "write_file", "list_dir", "run_command")

    const val DEFAULT_SYSTEM = "You are an agent working in a Linux home folder. Use the tools to do the task, one step at a time. " +
        "Tools: read_file(path), write_file(path, content), list_dir(path), run_command(command). " +
        "Reply with plain text only when the task is finished."

    data class Settings(
        val roots: List<String>,
        val maxSteps: Int = 8,
        val commandsEnabled: Boolean = true,
        val system: String = DEFAULT_SYSTEM,
    )

    /** One message. An assistant turn with [toolName] is a tool call (with [id] and its raw arguments); a tool turn answers [id]. */
    data class Turn(val role: String, val content: String, val id: String? = null, val toolName: String? = null, val argsJson: String? = null)

    sealed class Reply {
        data class Final(val text: String) : Reply()
        data class Tool(val name: String, val args: Map<String, String>, val id: String = "call", val argsJson: String = "{}") : Reply()
        data class Bad(val why: String) : Reply()
    }

    interface Env {
        fun read(path: String): String
        fun write(path: String, text: String)
        fun list(path: String): List<String>
        fun exists(path: String): Boolean
        /** Copies the file next to itself and returns the backup path. */
        fun backup(path: String): String
        fun run(command: String): Pair<Int, String>
        /** Real path with symlinks resolved (nearest existing parent for new files), or null if it cannot be resolved. */
        fun resolve(path: String): String? = path
    }

    data class Step(val n: Int, val tool: String, val input: String, val result: String, val ok: Boolean)

    enum class End { DONE, MAX_STEPS, STOPPED, MODEL_ERROR, MODEL_FAILED }

    /** [turns] is the full conversation at the end of the run, so a run that stopped on a quota or network error can be resumed with it. */
    data class Outcome(val end: End, val text: String, val steps: List<Step>, val turns: List<Turn> = emptyList())

    /** Absolute path with "." and ".." resolved, or null when it is relative or climbs above "/". */
    fun normalize(path: String): String? {
        if (!path.startsWith("/")) return null
        val out = ArrayList<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> {}
                ".." -> { if (out.isEmpty()) return null; out.removeAt(out.size - 1) }
                else -> out.add(part)
            }
        }
        return "/" + out.joinToString("/")
    }

    fun allowed(path: String, roots: List<String>): Boolean {
        val p = normalize(path) ?: return false
        return roots.any { r ->
            val root = normalize(r) ?: return@any false
            if (root == "/") false else p == root || p.startsWith(root + "/")
        }
    }

    fun clip(s: String, max: Int = MAX_RESULT_CHARS): String =
        if (s.length <= max) s else s.take(max) + "\n[cut: " + (s.length - max) + " more characters]"

    fun describe(tool: String, args: Map<String, String>): String = when (tool) {
        "run_command" -> args["command"].orEmpty()
        "write_file" -> args["path"].orEmpty() + " (" + (args["content"]?.length ?: 0) + " chars)"
        else -> args["path"].orEmpty()
    }.take(200)

    /** Lexical check, then a symlink-resolved check on the path and on every root. Null = denied (fails closed). Not a sandbox: a race between check and use is possible. */
    private fun safe(p: String, s: Settings, env: Env): String? {
        if (!allowed(p, s.roots)) return null
        val rp = env.resolve(normalize(p)!!) ?: return null
        val rr = s.roots.mapNotNull { env.resolve(it) }
        return if (allowed(rp, rr)) rp else null
    }

    private fun exec(tool: String, a: Map<String, String>, s: Settings, env: Env, confirm: (String) -> Boolean): Pair<Boolean, String> {
        fun need(k: String): String? = a[k]?.takeIf { it.isNotEmpty() }
        try {
            when (tool) {
                "read_file" -> {
                    val p = need("path") ?: return false to "missing argument: path"
                    val rp = safe(p, s, env) ?: return false to "denied: path is outside the allowed folders or could not be checked"
                    return true to clip(env.read(rp))
                }
                "list_dir" -> {
                    val p = need("path") ?: return false to "missing argument: path"
                    val rp = safe(p, s, env) ?: return false to "denied: path is outside the allowed folders or could not be checked"
                    return true to clip(env.list(rp).joinToString("\n"))
                }
                "write_file" -> {
                    val p = need("path") ?: return false to "missing argument: path"
                    val c = a["content"] ?: return false to "missing argument: content"
                    val np = safe(p, s, env) ?: return false to "denied: path is outside the allowed folders or could not be checked"
                    val bak = if (env.exists(np)) env.backup(np) else null
                    env.write(np, c)
                    return true to "wrote " + c.length + " characters" + (if (bak != null) "; backup: $bak" else "")
                }
                "run_command" -> {
                    val c = need("command") ?: return false to "missing argument: command"
                    if (!s.commandsEnabled) return false to "denied: commands are turned off in the agent settings"
                    if (!confirm(c)) return false to "declined by the user"
                    val (code, out) = env.run(c)
                    return (code == 0) to ("exit " + code + "\n" + clip(out))
                }
            }
        } catch (e: Exception) {
            return false to "error: " + (e.message ?: e.javaClass.simpleName).take(200)
        }
        return false to "unknown tool"
    }

    fun run(
        task: String,
        s: Settings,
        env: Env,
        model: (List<Turn>) -> Reply,
        confirm: (String) -> Boolean = { false },
        stopped: () -> Boolean = { false },
        onStep: (Step) -> Unit = {},
        resume: List<Turn>? = null,
        onTurns: (List<Turn>) -> Unit = {},
    ): Outcome {
        // A resumed run continues the saved conversation. Nothing that already ran is run again; maxSteps counts this segment only.
        val turns = if (resume != null && resume.isNotEmpty()) ArrayList(resume) else arrayListOf(Turn("system", s.system), Turn("user", task))
        // Write-ahead rule: a tool call is recorded in the conversation (and handed to onTurns) BEFORE it runs, its result after.
        // If the app died in between, the saved conversation holds a call with no result. A resume never runs such a call again:
        // it adds a result saying the outcome is unknown (it may or may not have run), so the model and the user check the real state first.
        // If saving fails, nothing runs (fail closed).
        var closed = false
        run {
            var i = 0
            while (i < turns.size) {
                val t = turns[i]
                if (t.role == "assistant" && t.toolName != null) {
                    val answered = turns.drop(i + 1).any { it.role == "tool" && it.id == t.id }
                    if (!answered) { turns.add(i + 1, Turn("tool", DANGLING_NOTE, t.id)); closed = true }
                }
                i++
            }
        }
        if (closed) try { onTurns(turns.toList()) } catch (e: Exception) {
            return Outcome(End.MODEL_FAILED, "could not save progress; nothing was run", emptyList(), turns.toList())
        }
        val steps = ArrayList<Step>()
        var bad = 0
        val seen = HashMap<String, String>()
        while (true) {
            if (stopped()) return Outcome(End.STOPPED, "", steps, turns.toList())
            if (steps.size >= s.maxSteps) return Outcome(End.MAX_STEPS, "", steps, turns.toList())
            val r = try { model(turns) } catch (e: Exception) {
                return Outcome(End.MODEL_FAILED, (e.message ?: e.javaClass.simpleName).take(300), steps, turns.toList())
            }
            when (r) {
                is Reply.Final -> return Outcome(End.DONE, r.text, steps, turns.toList())
                is Reply.Bad -> {
                    bad++
                    val st = Step(steps.size + 1, "?", "", "rejected: " + r.why, false); steps.add(st); onStep(st)
                    if (bad >= MAX_BAD_IN_A_ROW) return Outcome(End.MODEL_ERROR, r.why, steps, turns.toList())
                    turns.add(Turn("user", "Your last reply could not be used: " + r.why + ". Use exactly one of: " + TOOLS.joinToString(", ") + "."))
                }
                is Reply.Tool -> {
                    if (r.name !in TOOLS) {
                        bad++
                        val st = Step(steps.size + 1, r.name.take(40), "", "rejected: unknown tool", false); steps.add(st); onStep(st)
                        if (bad >= MAX_BAD_IN_A_ROW) return Outcome(End.MODEL_ERROR, "unknown tool", steps, turns.toList())
                        turns.add(Turn("assistant", "", r.id, r.name.take(60), "{}"))
                        turns.add(Turn("tool", "error: there is no tool with that name. Use exactly one of: " + TOOLS.joinToString(", ") + ".", r.id))
                    } else {
                        bad = 0
                        turns.add(Turn("assistant", "", r.id, r.name, r.argsJson))
                        try { onTurns(turns.toList()) } catch (e: Exception) {
                            // The call could not be recorded first, so it is not run. The call is dropped from the conversation again.
                            turns.removeAt(turns.size - 1)
                            return Outcome(End.MODEL_FAILED, "could not save progress; the command was not run", steps, turns.toList())
                        }
                        val (ok, res) = exec(r.name, r.args, s, env, confirm)
                        val st = Step(steps.size + 1, r.name, describe(r.name, r.args), res, ok); steps.add(st); onStep(st)
                        // Engine r2: when the model repeats an identical call and gets an identical result, tell it so in the tool turn only.
                        val key = r.name + "\u0000" + r.argsJson
                        val repeated = seen[key] == res
                        seen[key] = res
                        turns.add(Turn("tool", if (repeated) res + "\n(Note: this is the same call with the same result as before. Do something different.)" else res, r.id))
                        try { onTurns(turns.toList()) } catch (e: Exception) {
                            return Outcome(End.MODEL_FAILED, "the step ran but its result could not be saved", steps, turns.toList())
                        }
                    }
                }
            }
        }
    }

    /** Plain-text log of a finished or stopped run, for the copy and save buttons. */
    fun logText(o: Outcome): String = buildString {
        for (st in o.steps) append(st.n).append(". ").append(st.tool).append(if (st.ok) " ok  " else " FAILED  ").append(st.input).append("\n   ").append(st.result.replace("\n", "\n   ")).append("\n")
        append("end: ").append(o.end.name.lowercase())
        if (o.text.isNotEmpty()) append("\n").append(o.text)
    }
}
