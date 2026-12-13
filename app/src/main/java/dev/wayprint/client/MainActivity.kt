package dev.wayprint.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.wayprint.client.ui.WayPrintApp
import dev.wayprint.client.ui.theme.WayPrintTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WayPrintTheme {
                WayPrintApp()
            }
        }
    }
}
