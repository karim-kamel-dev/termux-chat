package dev.karim.termuxchat

import android.app.Application
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.karim.termuxchat.core.Agent
import dev.karim.termuxchat.ui.AgentScreen
import dev.karim.termuxchat.ui.AgentState
import dev.karim.termuxchat.ui.TermuxChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

/** Fake backend only: no network, no Termux. Screens made from it are illustrative of layout, not of a real run. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AgentUiTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()


    private fun shot(name: String) {
        val views = mutableListOf<android.view.View>()
        val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val f0 = g.javaClass.getDeclaredField("mViews"); f0.isAccessible = true
        @Suppress("UNCHECKED_CAST") views.addAll(f0.get(g) as List<android.view.View>)
        val w = rule.activity.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(w.width, w.height, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.BLACK)
        for (v in views) {
            if (v.width == 0) continue
            val save = c.save(); c.translate(v.left.toFloat(), v.top.toFloat()); v.draw(c); c.restoreToCount(save)
        }
        val f = java.io.File("build/screenshots/$name.png"); f.parentFile!!.mkdirs()
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private class FakeEnv : Agent.Env {
        val ran = CopyOnWriteArrayList<String>()
        override fun read(path: String) = "hello"
        override fun write(path: String, text: String) {}
        override fun list(path: String) = listOf("notes.txt", "projects/")
        override fun exists(path: String) = true
        override fun backup(path: String) = "$path.bak-1"
        override fun run(command: String): Pair<Int, String> { ran.add(command); return 0 to "ok" }
    }

    private fun waitUntil(ms: Long = 5000, c: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!c() && System.currentTimeMillis() < end) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun model(): (List<Agent.Turn>) -> Agent.Reply {
        var n = 0
        return { _ ->
            when (n++) {
                0 -> Agent.Reply.Tool("list_dir", mapOf("path" to "/data/data/com.termux/files/home"))
                1 -> Agent.Reply.Tool("run_command", mapOf("command" to "df -h"))
                else -> Agent.Reply.Final("Your home has notes.txt and a projects folder. Disk check finished.")
            }
        }
    }

    @Test fun commandDoesNotRunWithoutYes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val env = FakeEnv()
        val st = AgentState(app, env, model())
        st.start("check my phone")
        waitUntil { st.pending != null }
        assertEquals("df -h", st.pending)
        Thread.sleep(300)
        assertTrue("command ran before approval", env.ran.isEmpty())
        st.answer(false)
        waitUntil { !st.running }
        assertTrue("command ran after No", env.ran.isEmpty())
    }

    @Test fun yesRunsCommand() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val env = FakeEnv()
        val st = AgentState(app, env, model())
        st.start("check my phone")
        waitUntil { st.pending != null }
        st.answer(true)
        waitUntil { !st.running }
        assertEquals(listOf("df -h"), env.ran.toList())
        assertEquals("Done.", st.status)
    }

    @Test fun screens() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val st = AgentState(app, FakeEnv(), model())
        rule.setContent { TermuxChatTheme { AgentScreen(st) } }
        rule.waitForIdle(); shot("agent_empty")
        st.start("check my phone")
        waitUntil { st.pending != null }
        rule.waitForIdle(); shot("agent_approval")
        st.answer(true)
        waitUntil { !st.running }
        rule.waitForIdle(); shot("agent_done")
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle(); shot("agent_settings")
    }
}
