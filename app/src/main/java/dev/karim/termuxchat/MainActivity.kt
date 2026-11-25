package dev.karim.termuxchat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.karim.termuxchat.termux.TermuxRunner
import dev.karim.termuxchat.ui.ChatScreen
import dev.karim.termuxchat.ui.ChatState
import dev.karim.termuxchat.ui.TermuxChatTheme

class MainActivity : ComponentActivity() {
    private val state: ChatState by viewModels()
    private val ai: dev.karim.termuxchat.ui.AiState by viewModels()
    private val agent: dev.karim.termuxchat.ui.AgentState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashLog.install(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycle.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) state.refreshPermission()
        })
        setContent {
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                state.refreshPermission()
            }
            var crash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(CrashLog.read(this@MainActivity)) }
            TermuxChatTheme {
                dev.karim.termuxchat.ui.Root(state, ai, onRequestPermission = { launcher.launch(TermuxRunner.PERMISSION) }, agent = agent)
                crash?.let { text ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { CrashLog.clear(this@MainActivity); crash = null },
                        containerColor = dev.karim.termuxchat.ui.C.panel,
                        title = { androidx.compose.material3.Text("Last crash", style = dev.karim.termuxchat.ui.Mono.copy(color = dev.karim.termuxchat.ui.C.bad)) },
                        text = {
                            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    androidx.compose.material3.Text(text.take(1800), style = dev.karim.termuxchat.ui.Mono.copy(fontSize = 10.sp, lineHeight = 13.sp))
                                }
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton({ CrashLog.clear(this@MainActivity); crash = null }) {
                                androidx.compose.material3.Text("Close", color = dev.karim.termuxchat.ui.C.accent)
                            }
                        },
                    )
                }
            }
        }
    }
}
