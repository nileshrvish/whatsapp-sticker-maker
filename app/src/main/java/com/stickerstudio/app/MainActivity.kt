package com.stickerstudio.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.stickerstudio.app.editor.EditorArgs
import com.stickerstudio.app.ui.EditorScreen
import com.stickerstudio.app.ui.HomeScreen
import com.stickerstudio.app.ui.PackScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { StickerTheme { AppRoot() } }
    }
}

private sealed interface Route {
    data object Home : Route
    data class Pack(val id: String) : Route
    data class Editor(val args: EditorArgs) : Route
}

@Composable
private fun AppRoot() {
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
    var flash by remember { mutableStateOf<String?>(null) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.size > 1 && stack.last() !is Route.Editor) { pop() }
    Surface(color = MaterialTheme.colorScheme.background) {
        when (val r = stack.last()) {
            Route.Home -> HomeScreen(onOpen = { stack.add(Route.Pack(it)) })
            is Route.Pack -> PackScreen(
                packId = r.id,
                flash = flash,
                onFlashShown = { flash = null },
                onBack = ::pop,
                onCreate = { stack.add(Route.Editor(it)) }
            )
            is Route.Editor -> EditorScreen(r.args) { msg ->
                if (msg != null) flash = msg
                pop()
            }
        }
    }
}

@Composable
fun StickerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF25D366), secondary = Color(0xFF34B7F1), tertiary = Color(0xFFFFB74D))
        else -> lightColorScheme(primary = Color(0xFF0B6E4F), secondary = Color(0xFF128C7E), tertiary = Color(0xFFE65100))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
