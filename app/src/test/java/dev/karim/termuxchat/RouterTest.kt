package dev.karim.termuxchat

import dev.karim.termuxchat.core.*
import org.junit.Assert.*
import org.junit.Test

class RouterTest {
    private var t = 1_000_000L
    private fun r() = Router(listOf("a", "b", "c")) { t }

    @Test fun firstAvailableWins() {
        val x = r(); val res = x.route { Router.Outcome.Ok("hi $it") }
        assertEquals(Router.Result.Ok("a", "hi a"), res)
    }
    @Test fun rateLimitCoolsDownAndFallsBack() {
        val x = r(); val calls = ArrayList<String>()
        val res = x.route { calls.add(it); if (it == "a") Router.Outcome.RateLimited(3.0) else Router.Outcome.Ok("ok") }
        assertEquals(Router.Result.Ok("b", "ok"), res); assertEquals(listOf("a", "b"), calls)
        assertEquals(t + 4000, x.cooldownUntil("a"))
        calls.clear(); x.route { calls.add(it); Router.Outcome.Ok("ok") }; assertEquals(listOf("b"), calls)
        t += 4001; calls.clear(); x.route { calls.add(it); Router.Outcome.Ok("ok") }; assertEquals(listOf("a"), calls)
    }
    @Test fun defaultsAndCaps() {
        val x = r(); x.route { if (it == "a") Router.Outcome.RateLimited(null) else Router.Outcome.ServerError(503) }
        assertEquals(t + 21_000, x.cooldownUntil("a")); assertEquals(t + 45_000, x.cooldownUntil("b"))
        val y = r(); y.route { Router.Outcome.RateLimited(99999.0) }; assertEquals(t + 3_601_000, y.cooldownUntil("a"))
        val z = r(); z.route { if (it == "a") Router.Outcome.AuthError(401) else Router.Outcome.Ok("x") }; assertEquals(t + 900_000, z.cooldownUntil("a"))
    }
    @Test fun networkErrorAndThrownExceptionCoolDown() {
        val x = r(); x.route { if (it == "a") throw RuntimeException("x") else Router.Outcome.NetworkError }
        assertEquals(t + 45_000, x.cooldownUntil("a")); assertEquals(t + 45_000, x.cooldownUntil("b"))
    }
    @Test fun allCoolingGivesWaitTimeAndNoCalls() {
        val x = r(); x.route { Router.Outcome.RateLimited(10.0) }
        val res = x.route { fail("no call expected"); Router.Outcome.NetworkError }
        assertEquals(Router.Result.Wait(t + 11_000), res)
    }
    @Test fun failedListsErrorsBadReplyNoCooldown() {
        val x = r(); val res = x.route { Router.Outcome.BadReply("empty") } as Router.Result.Failed
        assertEquals(3, res.errors.size); assertEquals(0L, x.cooldownUntil("a"))
    }
    @Test fun stateRoundTripIgnoresGarbageAndUnknownNames() {
        val x = r(); x.route { Router.Outcome.RateLimited(5.0) }
        val y = r(); y.load(x.serialize() + "\nzzz\nq=notanumber\nunknown=5\n"); assertEquals(x.cooldownUntil("a"), y.cooldownUntil("a")); assertEquals(x.cooldownUntil("c"), y.cooldownUntil("c")); y.load("a=5\nunknown=9"); assertEquals(0L, y.cooldownUntil("c")); assertEquals(5L, y.cooldownUntil("a"))
        assertFalse(x.serialize().contains("secret"))
    }
}
