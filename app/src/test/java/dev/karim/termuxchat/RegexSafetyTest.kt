package dev.karim.termuxchat

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android uses ICU regex, which rejects syntax the JVM accepts (for example a bare "}").
 * Unit tests run on the JVM, so check the pattern text directly: every brace must be escaped
 * or be part of a {n} / {n,m} quantifier.
 */
class RegexSafetyTest {
    private fun sources(): List<File> {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }
        return root.walkTopDown().filter { it.extension == "kt" }.toList()
    }

    private fun bad(pattern: String): Boolean {
        val s = pattern
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\') { i += 2; continue }
            if (c == '{' || c == '}') {
                val m = Regex("^\\{[0-9]+(,[0-9]*)?\\}").find(s.substring(i))
                if (c == '{' && m != null) { i += m.value.length; continue }
                return true
            }
            i++
        }
        return false
    }

    @Test fun noBareBracesInRegexSources() {
        val literal = Regex("Regex\\(\"\"\"(.*?)\"\"\"\\)|Regex\\(\"((?:[^\"\\\\]|\\\\.)*)\"\\)", RegexOption.DOT_MATCHES_ALL)
        var checked = 0
        for (f in sources()) {
            for (m in literal.findAll(f.readText())) {
                val raw = m.groupValues[1].ifEmpty { m.groupValues[2].replace("\\\\", "\\") }
                checked++
                assertTrue("${f.name}: unsafe brace in regex: $raw", !bad(raw))
            }
        }
        assertTrue("expected to check some regexes, got $checked", checked >= 10)
    }

    @Test fun checkerCatchesTheOldBug() {
        assertTrue(bad("\\{([a-z]+)}"))
        assertTrue(!bad("\\{([a-z]+)\\}"))
        assertTrue(!bad("a{2,3}"))
    }
}
