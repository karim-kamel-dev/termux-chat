package dev.karim.termuxchat

import dev.karim.termuxchat.core.Tasks
import org.junit.Assert.fail
import org.junit.Test

/** Temporary probe, to be deleted. Same steps as TasksTest.realBashListsAndHidesItself, but prints where the sleeper ranks. */
class ZDiagProcTest {
    @Test fun probe() {
        val sleeper = ProcessBuilder("bash", "-c", "echo \$\$; exec sleep 733").redirectErrorStream(true).start()
        val spid = sleeper.inputStream.bufferedReader().readLine().trim().toLong()
        try {
            val pr = ProcessBuilder("bash", "-c", Tasks.listScript()).redirectErrorStream(true).start()
            val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
            val rows = out.lines().mapNotNull { it.trim('\r').split('\t', limit = 3).takeIf { p -> p.size == 3 && p[0].toLongOrNull() != null } }
            val kept = rows.filter { it[0].toLong() > 1 && it[1].isNotBlank() && it[2].isNotBlank() && !it[2].contains("TC_TASKS_LIST") && !it[2].startsWith("com.termux") }
            val sortedPids = kept.map { it[0].toLong() }.sorted()
            val rank = sortedPids.indexOf(spid)
            val parsed = Tasks.parse(out)
            val hit = parsed.any { it.pid == spid }
            val hides = parsed.none { it.raw.contains("TC_TASKS_LIST") }
            val sample = kept.sortedBy { it[0].toLong() }.takeLast(6).joinToString(" || ") { it[0] + ":" + it[2].take(40) }
            fail("DIAG rawRows=" + rows.size + " kept=" + kept.size + " parsed=" + parsed.size + " spid=" + spid + " rankAmongKept=" + rank + " hit=" + hit + " hides=" + hides + " maxPidsTail=" + sample)
        } finally { sleeper.destroyForcibly() }
    }
}
