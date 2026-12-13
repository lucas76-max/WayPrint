package dev.wayprint.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main(args: Array<String>) {
    if (args.contains("--selftest")) {
        SelfTest.run()
        return
    }

    application {
        val scheme = lightColorScheme(
            primary = Color(0xFF006A67),
            secondary = Color(0xFF4A6361),
            tertiary = Color(0xFF4B607C),
        )
        val windowState = rememberWindowState(width = 1120.dp, height = 860.dp)
        Window(
            onCloseRequest = ::exitApplication,
            title = "WayPrint",
            state = windowState,
        ) {
            val scope = rememberCoroutineScope()
            val controller = remember { Controller(scope) }
            DisposableEffect(Unit) {
                onDispose { controller.dispose() }
            }
            MaterialTheme(colorScheme = scheme) {
                AppScreen(controller)
            }
        }
    }
}
