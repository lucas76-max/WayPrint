package dev.wayprint.client.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Material 3 Expressive with Material You colours.
 * On Android 12+ the palette comes from the wallpaper; older versions use
 * a teal fallback palette.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WayPrintTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current

    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        dark -> darkColorScheme(
            primary = Color(0xFF7FD9D4),
            secondary = Color(0xFFB2CCCA),
            tertiary = Color(0xFFB3C8E8),
        )

        else -> lightColorScheme(
            primary = Color(0xFF006A67),
            secondary = Color(0xFF4A6361),
            tertiary = Color(0xFF4B607C),
        )
    }

    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
