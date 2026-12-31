package com.novelreader.app

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

val Page = Color(0xFF0C0A14)
val Ink = Color(0xFFF6EAD3)
val Muted = Color(0xFF9C93C4)
val Faded = Color(0xFF736B96)
val Accent = Color(0xFFB7A6FF)
val Bar = Color(0xFF211A3C)
val CardFill = Color(0xFF17132A)
val Selected = Color(0xFF2B2050)
val Line = Color(0xFF55467F)
val Track = Color(0xFF3A2F66)

@Composable
fun DarkTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Accent, onPrimary = Page,
        background = Page, onBackground = Ink,
        surface = Page, onSurface = Ink, onSurfaceVariant = Muted,
        surfaceContainerLow = Bar, surfaceContainer = Bar,
        surfaceContainerHigh = Bar, surfaceContainerHighest = Bar,
        outline = Line,
    ),
) {
    // Text is black by default outside a Surface or Scaffold, which most screens here don't have.
    CompositionLocalProvider(LocalContentColor provides Ink, content = content)
}
