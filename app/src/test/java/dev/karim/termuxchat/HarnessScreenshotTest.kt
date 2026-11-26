package dev.karim.termuxchat

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.karim.termuxchat.ui.ChatState
import dev.karim.termuxchat.ui.Page
import dev.karim.termuxchat.ui.TermuxChatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.GraphicsMode.Mode.NATIVE
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class HarnessScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun shot(name: String) {
        val views = mutableListOf<android.view.View>()
        val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val f0 = g.javaClass.getDeclaredField("mViews"); f0.isAccessible = true
        @Suppress("UNCHECKED_CAST") views.addAll(f0.get(g) as List<android.view.View>)
        val w = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.BLACK)
        for (v in views) {
            if (v.width == 0) continue
            val save = c.save(); c.translate(v.left.toFloat(), v.top.toFloat()); v.draw(c); c.restoreToCount(save)
        }
        val f = File("build/screenshots/$name.png"); f.parentFile!!.mkdirs()
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun setPage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(ChatState(app), ai, {}, Page.HARNESS) } }
        rule.mainClock.advanceTimeBy(300)
    }

    @Test fun harnessEmptyAndMasked() {
        setPage(); shot("harness_empty")
        rule.onNodeWithText("Open").performClick()
        rule.mainClock.advanceTimeBy(300)
        // Nothing typed: Open is disabled and the page does not leave the entry form.
        assertEquals(0, rule.onAllNodesWithText("Close").fetchSemanticsNodes().size)
    }

    @Test fun harnessRejectsForeignLink() {
        setPage()
        rule.onNode(hasSetTextAction()).performTextInput("https://example.com/?token=SECRETVALUE")
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Open").performClick()
        rule.mainClock.advanceTimeBy(300); shot("harness_rejected")
        assertEquals(1, rule.onAllNodesWithText("That is not a link to this phone", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("SECRETVALUE", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun harnessOpensLocalLinkWithoutShowingToken() {
        setPage()
        rule.onNode(hasSetTextAction()).performTextInput("http://127.0.0.1:8080/?token=SECRETVALUE")
        rule.mainClock.advanceTimeBy(300); shot("harness_typed_masked")
        assertEquals(0, rule.onAllNodesWithText("SECRETVALUE", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("Open").performClick()
        rule.mainClock.advanceTimeBy(300); shot("harness_opened")
        assertEquals(1, rule.onAllNodesWithText("127.0.0.1:8080", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("SECRETVALUE", substring = true).fetchSemanticsNodes().size)
    }
}
