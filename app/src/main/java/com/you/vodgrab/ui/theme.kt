package com.you.vodgrab.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0F1115)
val Card = Color(0xFF1A1D24)
val TextLight = Color(0xFFF2F4F8)
val Accent = Color(0xFF4C8DFF)

private val Scheme = darkColorScheme(
    primary = Accent,
    background = Bg,
    surface = Card,
    onPrimary = Color.White,
    onBackground = TextLight,
    onSurface = TextLight
)

@Composable
fun VodGrabTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
