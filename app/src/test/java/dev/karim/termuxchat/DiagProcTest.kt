package dev.karim.termuxchat

import dev.karim.termuxchat.core.Tasks
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Temporary CI probe on agent-ui: the case name carries the numbers. Always fails on purpose so the name shows in the log. Delete after reading. */
@RunWith(Parameterized::class)
class DiagProcTest(private val label: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun p(): List<String> {
            val sleeper = ProcessBuilder("bash", "-c", "echo \$\$; exec sleep 733").redirectErrorStream(true).start()
            val spid = sleeper.inputStream.bufferedReader().readLine().trim().toLong()
            try {
                val pr = ProcessBuilder("bash", "-c", Tasks.listScript()).redirectErrorStream(true).start()
                val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
                val rawLines = out.lines().count { it.contains('\t') }
                val l = Tasks.parse(out)
                val first = out.lines().firstOrNull { it.startsWith("$spid\t") }?.split('\t')?.getOrNull(2)?.take(30) ?: "absent"
                return listOf("raw=$rawLines parsed=${l.size} found=${l.any { it.pid == spid }} spid=$spid entry=" + first.replace(' ', '_'))
            } finally { sleeper.destroyForcibly() }
        }
    }
    @Test fun probe() { throw AssertionError("probe") }
}
