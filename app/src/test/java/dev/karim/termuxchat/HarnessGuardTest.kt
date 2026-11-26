package dev.karim.termuxchat

import dev.karim.termuxchat.ui.HarnessGuard
import org.junit.Assert.*
import org.junit.Test

class HarnessGuardTest {
    @Test fun acceptsLocalLinkAndShowsOnlyHostAndPort() {
        val t = HarnessGuard.parse("http://127.0.0.1:8080/?token=SECRETVALUE")!!
        assertEquals("127.0.0.1:8080", t.label)
        assertFalse(t.label.contains("SECRET"))
        assertEquals("http://127.0.0.1:8080/?token=SECRETVALUE", t.url)
    }
    @Test fun acceptsLocalhostAndTrimsSpaces() {
        assertEquals("localhost:3000", HarnessGuard.parse("  http://localhost:3000/x  ")!!.label)
    }
    @Test fun rejectsOtherHostsAndSchemes() {
        assertNull(HarnessGuard.parse("http://example.com/"))
        assertNull(HarnessGuard.parse("https://127.0.0.1:8080/"))
        assertNull(HarnessGuard.parse("http://192.168.1.5:8080/"))
        assertNull(HarnessGuard.parse("http://127.0.0.1.evil.com/"))
        assertNull(HarnessGuard.parse("http://127.0.0.1@evil.com/"))
        assertNull(HarnessGuard.parse("http://user:pw@127.0.0.1:8080/"))
        assertNull(HarnessGuard.parse("file:///sdcard/x"))
        assertNull(HarnessGuard.parse("javascript:alert(1)"))
        assertNull(HarnessGuard.parse(""))
        assertNull(HarnessGuard.parse("not a link"))
    }
    @Test fun navigationStaysOnThisPhone() {
        assertTrue(HarnessGuard.allowedNavigation("http://127.0.0.1:8080/app"))
        assertTrue(HarnessGuard.allowedNavigation("about:blank"))
        assertFalse(HarnessGuard.allowedNavigation("https://evil.example/"))
        assertFalse(HarnessGuard.allowedNavigation("intent://x"))
    }
}
