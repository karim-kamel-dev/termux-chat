package dev.karim.termuxchat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.karim.termuxchat.termux.TermuxRunner
import dev.karim.termuxchat.ui.ChatScreen
import dev.karim.termuxchat.ui.ChatState
import dev.karim.termuxchat.ui.TermuxChatTheme

class MainActivity : ComponentActivity() {
    private val state: ChatState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycle.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) state.refreshPermission()
        })
        setContent {
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                state.refreshPermission()
            }
            TermuxChatTheme {
                ChatScreen(state, onRequestPermission = { launcher.launch(TermuxRunner.PERMISSION) })
            }
        }
    }
}
