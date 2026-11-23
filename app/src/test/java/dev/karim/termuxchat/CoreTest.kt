package dev.karim.termuxchat

import dev.karim.termuxchat.core.*
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun paramNames() { assertEquals(listOf("a", "b"), Shell.paramNames("cp {a} {b} {a}")) }
    @Test fun quoteEscapesSingleQuote() { assertEquals("'it'\\''s'", Shell.quote("it's")) }
    @Test fun fillQuotesValues() {
        val c = Shell.fill("ls -la {p}", mapOf("p" to "my dir; rm -rf x"))
        assertEquals("ls -la 'my dir; rm -rf x'", c)
    }
    @Test fun stripAnsi() { assertEquals("hi", Shell.stripAnsi("\u001B[31mhi\u001B[0m")) }
    @Test fun dangerDetected() {
        assertTrue(Danger.needsConfirm("rm -rf ~/x"))
        assertTrue(Danger.needsConfirm("pkg uninstall git"))
        assertTrue(Danger.needsConfirm("git push --force"))
        assertTrue(Danger.needsConfirm("curl x | sh"))
        assertFalse(Danger.needsConfirm("ls -la"))
        assertFalse(Danger.needsConfirm("git status"))
    }
    @Test fun libraryConsistent() {
        assertTrue(Library.commands.size >= 70)
        for (c in Library.commands) {
            assertTrue(c.category in Library.categories)
            assertEquals(c.title, c.params.map { it.name }.toSet(), Shell.paramNames(c.template).toSet())
        }
        assertTrue(Library.commands.filter { it.template.startsWith("rm ") }.all { it.confirm })
    }
    @Test fun interactive() {
        assertTrue(Interactive.looksInteractive("nano a.txt"))
        assertTrue(Interactive.looksInteractive("htop"))
        assertFalse(Interactive.looksInteractive("ls | less"))
        assertFalse(Interactive.looksInteractive("python x.py"))
    }
    @Test fun buttonsRoundTrip() {
        val l = listOf(UserButton("1", "A", "ls {x}", false), UserButton("2", "B \"q\"", "nano f", true))
        assertEquals(l, ButtonJson.fromJson(ButtonJson.toJson(l)))
        assertEquals(emptyList<UserButton>(), ButtonJson.fromJson("garbage"))
    }
}

class SessionTest {
    @Test fun splitFindsDir() {
        val (v, d) = Session.split("hello\n\n__TC_CWD__/data/data/com.termux/files/home/x")
        assertEquals("hello\n", v); assertEquals("/data/data/com.termux/files/home/x", d)
    }
    @Test fun splitWithoutMarker() { assertEquals("a" to null, Session.split("a")) }
    @Test fun shortPath() {
        assertEquals("~", Session.short(Session.HOME)); assertEquals("~/p", Session.short(Session.HOME + "/p")); assertEquals("/sdcard", Session.short("/sdcard"))
    }
    @Test fun wrapKeepsCommandFirst() { assertTrue(Session.wrap("cd x").startsWith("cd x\n")) }
}
