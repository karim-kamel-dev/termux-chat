package dev.karim.termuxchat

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import dev.karim.termuxchat.core.UserButton
import dev.karim.termuxchat.ui.ChatScreen
import dev.karim.termuxchat.ui.ChatState
import dev.karim.termuxchat.ui.Item
import dev.karim.termuxchat.ui.TermuxChatTheme
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.karim.termuxchat.core.Param
import dev.karim.termuxchat.ui.Pending
import dev.karim.termuxchat.ui.ParamBody
import dev.karim.termuxchat.ui.ButtonBody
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
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun state(): ChatState {
        val s = ChatState(ApplicationProvider.getApplicationContext<Application>())
        s.saveButton(UserButton("1", "Update", "pkg update && pkg upgrade", false))
        s.saveButton(UserButton("2", "Storage", "df -h", false))
        s.saveButton(UserButton("3", "Ping", "ping -c 3 {host}", false))
        s.items.add(Item.Command("a", "ls -la", false))
        s.items.add(Item.Output("b", "total 24\ndrwx------ 5 u0_a210 u0_a210 4096 Nov 23 21:10 .\n-rw------- 1 u0_a210 u0_a210  812 Nov 23 21:09 .bashrc\ndrwx------ 3 u0_a210 u0_a210 4096 Nov 22 18:02 projects", 0, false))
        s.items.add(Item.Command("c", "cat nothere.txt", false))
        s.items.add(Item.Output("d", "cat: nothere.txt: No such file or directory", 1, false))
        s.items.add(Item.Command("e", "nano notes.txt", true))
        s.items.add(Item.Notice("f", "Opened in a Termux session."))
        return s
    }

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

    @Test fun chat() {
        val s = state()
        rule.setContent { TermuxChatTheme { ChatScreen(s, {}) } }
        rule.waitForIdle(); shot("chat")
    }

    @Test fun library() {
        val s = state()
        rule.setContent { TermuxChatTheme { ChatScreen(s, {}, initialSheet = true) } }
        rule.waitForIdle(); shot("library")
    }

    @Composable
    private fun Card(title: String, content: @Composable () -> Unit) {
        Box(androidx.compose.ui.Modifier.fillMaxSize().background(dev.karim.termuxchat.ui.C.bg).padding(24.dp)) {
            Column(androidx.compose.ui.Modifier.background(dev.karim.termuxchat.ui.C.panel, RoundedCornerShape(24.dp)).padding(24.dp)) {
                Text(title, style = dev.karim.termuxchat.ui.Mono.copy(fontSize = 16.sp))
                Spacer(androidx.compose.ui.Modifier.height(16.dp))
                content()
                Row(androidx.compose.ui.Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", color = dev.karim.termuxchat.ui.C.dim); Spacer(androidx.compose.ui.Modifier.width(24.dp)); Text("Run", color = dev.karim.termuxchat.ui.C.accent)
                }
            }
        }
    }

    @Test fun paramDialog() {
        rule.mainClock.autoAdvance = false
        val p = Pending("Ping", "ping -c 3 {host}", listOf(Param("host", "host")), false, false)
        rule.setContent { TermuxChatTheme { Card("Ping") { ParamBody(p, mapOf("host" to "example.com")) {} } } }
        rule.mainClock.advanceTimeBy(500); shot("param")
    }

    @Test fun buttonDialog() {
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { Card("New button") { ButtonBody("Disk", "df -h {path}", true, {}, {}, {}) } } }
        rule.mainClock.advanceTimeBy(500); shot("newbutton")
    }

    @Test fun confirmDialog() {
        val s = state()
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { ChatScreen(s, {}) } }
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("rm -rf ~/old-project")
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Run").performClick(); rule.mainClock.advanceTimeBy(600); shot("confirm")
    }

    @Test fun detailsStates() {
        val s = state()
        s.items.add(Item.Command("c1", "ls", false))
        s.items.add(Item.Output("o1", "chat-app\njarvis\nserver.js", 0, false, startedAt = 1000, finishedAt = 1400))
        s.items.add(Item.Command("c2", "pkg update -y && pkg upgrade -y", false))
        s.items.add(Item.Output("o2", "", null, true, startedAt = System.currentTimeMillis() - 200_000,
            note = "No result yet (3 min). The app is only waiting for Termux to report back; it may still be running or may have ended. Tap the arrow for its log, or open Tasks to see what really runs.",
            live = "Get:1 https://packages.termux.dev stable InRelease\nFetched 4,812 kB in 6s\nUnpacking libandroid-support (29-1) ...", liveAge = 4))
        s.items.add(Item.Command("c3", "sleep 900", false))
        s.items.add(Item.Output("o3", "", null, true, startedAt = System.currentTimeMillis() - 400_000, liveAge = 400))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { ChatScreen(s, {}) } }
        rule.mainClock.advanceTimeBy(300); shot("details_collapsed")
        rule.onAllNodesWithText("\u203A")[2].performClick()
        rule.onAllNodesWithText("\u203A")[2].performClick()
        rule.onAllNodesWithText("\u203A")[2].performClick()
        rule.mainClock.advanceTimeBy(300); shot("details_expanded")
    }

    @Test fun foldedLongOutput() {
        val s = state()
        val long = (1..30).joinToString("\n") { if (it == 30) "E: Unable to fetch some archives, maybe run apt-get update" else "Err:$it https://mirror.example/pool/main/pkg_$it.deb Unable to connect" }
        s.items.add(Item.Command("c1", "pkg upgrade -y", false))
        s.items.add(Item.Output("o1", long, 100, false, startedAt = 1000, finishedAt = 43000))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { ChatScreen(s, {}) } }
        rule.mainClock.advanceTimeBy(300); shot("fold_collapsed")
        rule.onAllNodesWithText("\u203A").onLast().performClick()
        rule.mainClock.advanceTimeBy(300); shot("fold_expanded")
    }

    @Test fun aiProcessBox() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showForTest(dev.karim.termuxchat.core.Ai.Server.Ours("/data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf"))
        ai.messages.add(dev.karim.termuxchat.core.Ai.Msg(true, "What is a symlink?"))
        ai.messages.add(dev.karim.termuxchat.core.Ai.Msg(false, "A symlink is a file that points to another file or folder.", 3200, 9100, 11))
        val st = state()
        st.items.add(Item.Command("m1", "/data/data/com.termux/files/home/llama.cpp/build/bin/llama-server -m /data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf --host 127.0.0.1 --port 8080 -c 2048", false))
        st.items.add(Item.Output("m2", "", null, true, startedAt = System.currentTimeMillis() - 79_000,
            live = "srv  load_model: loading model '/data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf'\nsrv  load_model: initializing slots, n_slots = 4\nsrv  main: server is listening on http://127.0.0.1:8080\nslot launch_slot_: id 0 | task 0 | processing task\nerror: failed to decode token 12 (example error line)", liveAge = 2))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(st, ai, {}, dev.karim.termuxchat.ui.Page.AI) } }
        rule.mainClock.advanceTimeBy(300); shot("ai_process_collapsed")
        rule.onNodeWithText("termux", substring = true).performClick()
        rule.mainClock.advanceTimeBy(500); shot("ai_process_expanded")
    }

    @Test fun termuxProcessStrip() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        val st = state()
        st.items.add(Item.Command("m1", "/data/data/com.termux/files/home/llama.cpp/build/bin/llama-server -m /data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf --host 127.0.0.1 --port 8080 -c 2048", false))
        st.items.add(Item.Output("m2", "", null, true, startedAt = System.currentTimeMillis() - 79_000,
            live = "srv  load_model: initializing slots, n_slots = 4\nsrv  main: server is listening on http://127.0.0.1:8080\nslot launch_slot_: id 0 | task 0 | processing task\nslot print_timing: id 0 | task 0 | prompt eval time = 812 ms", liveAge = 2))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(st, ai, {}, dev.karim.termuxchat.ui.Page.TERMUX) } }
        rule.mainClock.advanceTimeBy(300); shot("termux_process_collapsed")
        rule.onNodeWithText("termux  \u00B7  sent, waiting", substring = true).performClick()
        rule.mainClock.advanceTimeBy(500); shot("termux_process_expanded")
    }

    @Test fun termuxTasksPanel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        val st = state()
        st.items.add(Item.Command("m1", "run model", false))
        st.items.add(Item.Output("m2", "", null, true, startedAt = System.currentTimeMillis() - 680 * 60_000L, liveAge = 3, live = "slot print_timing: id 0"))
        st.tasks = listOf(
            dev.karim.termuxchat.core.Tasks.Proc(9120, "100", "/data/data/com.termux/files/home/llama.cpp/build/bin/llama-server -m /data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf --host 127.0.0.1 --port 8080 -c 2048 "),
            dev.karim.termuxchat.core.Tasks.Proc(9301, "200", "sleep 900 "))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(st, ai, {}, dev.karim.termuxchat.ui.Page.TERMUX) } }
        rule.mainClock.advanceTimeBy(300); shot("termux_strip_stale_label")
        rule.onNodeWithText("Tasks").performClick()
        rule.mainClock.advanceTimeBy(300); shot("termux_tasks")
        rule.onAllNodesWithText("Stop...")[0].performClick()
        rule.mainClock.advanceTimeBy(300); shot("termux_tasks_confirm")
    }

    @Test fun linuxDesktop() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showLinuxForTest(dev.karim.termuxchat.core.Linux.parse("arch=aarch64\nandroid=16\nsdk=36\nfree_kb=11534336\nram_mb=7600\nproot_distro=yes\ninstalled=ubuntu,\n"))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.LINUX) } }
        rule.mainClock.advanceTimeBy(300); shot("linux_desktop_icons")
        rule.onNodeWithText("Update").performClick()
        rule.mainClock.advanceTimeBy(300); shot("linux_desktop_commands")
        rule.onAllNodesWithText("Run")[1].performClick()
        rule.mainClock.advanceTimeBy(300); shot("linux_desktop_confirm")
    }

    @Test fun linuxDisplayCard() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.LINUX) } }
        rule.mainClock.advanceTimeBy(300); shot("linux_display_card")
        rule.onNodeWithText("Open display").performClick()
        rule.mainClock.advanceTimeBy(300); shot("linux_display_missing")
    }

    @Test fun aiPage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showForTest(dev.karim.termuxchat.core.Ai.Server.Ours("/data/data/com.termux/files/home/llama.cpp/models/qwen1.5b.gguf"))
        ai.messages.add(dev.karim.termuxchat.core.Ai.Msg(true, "What is a symlink?"))
        ai.messages.add(dev.karim.termuxchat.core.Ai.Msg(false, "A symlink is a file that points to another file or folder.", 3200, 9100, 11))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.AI) } }
        rule.mainClock.advanceTimeBy(300); shot("ai_page")
    }

    @Test fun aiPageNotRunningAndLinux() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showForTest(dev.karim.termuxchat.core.Ai.Server.Free, "Checked at 00:25:41\n/health: connection refused")
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.AI) } }
        rule.mainClock.advanceTimeBy(300); shot("ai_free")
        rule.onNodeWithText("Linux").performClick()
        rule.mainClock.advanceTimeBy(300); shot("linux_page")
    }

    @Test fun linuxChecked() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showLinuxForTest(dev.karim.termuxchat.core.Linux.parse("arch=aarch64\nandroid=14\nsdk=34\nfree_kb=11534336\nram_mb=7600\nproot_distro=yes\ninstalled=\n"))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.LINUX) } }
        rule.mainClock.advanceTimeBy(300); shot("linux_checked")
    }

    @Test fun aiSettingsPage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showForTest(dev.karim.termuxchat.core.Ai.Server.Ours("/x/qwen1.5b.gguf"))
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.AI) } }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Settings").performClick()
        rule.mainClock.advanceTimeBy(300); shot("ai_settings")
        rule.onRoot().performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeBy(1500); shot("ai_settings_mid")
        rule.onRoot().performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeBy(1500); shot("ai_settings_bottom")
    }

    @Test fun aiSettingsValuesSet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showForTest(dev.karim.termuxchat.core.Ai.Server.Ours("/x/qwen1.5b.gguf"))
        ai.saveSettings("0.5", "0.9", "20", "0.05", "1.1", "2048", "", "", "")
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.AI) } }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Settings").performClick()
        rule.mainClock.advanceTimeBy(300); shot("ai_settings_values")
        rule.onRoot().performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeBy(1500); shot("ai_settings_values_mid")
    }

    @Test fun aiModelsPage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ai = dev.karim.termuxchat.ui.AiState(app)
        ai.showForTest(dev.karim.termuxchat.core.Ai.Server.Ours("/x/qwen1.5b.gguf"))
        ai.models = listOf("my model.gguf", "qwen1.5b.gguf")
        rule.mainClock.autoAdvance = false
        rule.setContent { TermuxChatTheme { dev.karim.termuxchat.ui.Root(state(), ai, {}, dev.karim.termuxchat.ui.Page.AI) } }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Models").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("my model.gguf", substring = true).performClick()
        rule.mainClock.advanceTimeBy(300); shot("ai_models")
    }
}
