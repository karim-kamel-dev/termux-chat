package dev.karim.termuxchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

object C {
    val bg = Color(0xFF000000)
    val panel = Color(0xFF101010)
    val line = Color(0xFF2A2A2A)
    val text = Color(0xFFE6E6E6)
    val dim = Color(0xFF8A8A8A)
    val accent = Color(0xFF8DF0B5)
    val bad = Color(0xFFFF7B7B)
}

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = C.text, lineHeight = 19.sp)

@Composable
fun TermuxChatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = C.bg,
            surface = C.panel,
            onSurface = C.text,
            onBackground = C.text,
            primary = C.accent,
            onPrimary = Color.Black,
            surfaceContainerLow = C.panel,
            surfaceContainerHigh = C.panel,
            surfaceContainerHighest = C.panel,
        ),
        content = content,
    )
}
