package com.rin.bilicacheplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFB7299),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5D1830),
    onPrimaryContainer = Color(0xFFFFD9E2),
    secondary = Color(0xFF00AEEC),
    onSecondary = Color.White,
    background = Color(0xFF111318),
    onBackground = Color(0xFFEAECEF),
    surface = Color(0xFF191C24),
    onSurface = Color(0xFFEAECEF),
    surfaceVariant = Color(0xFF232732),
    onSurfaceVariant = Color(0xFFA7AFBE),
    outline = Color(0xFF363C4B)
)

@Composable
fun BiliCachePlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        content = content
    )
}
