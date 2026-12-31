package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DhakaDashColorScheme = darkColorScheme(
    primary = SunsetOrange,
    onPrimary = SoftCream,
    secondary = EmeraldAccent,
    onSecondary = NightSlate,
    tertiary = GoldAccent,
    background = NightSlate,
    onBackground = SoftCream,
    surface = CardSlate,
    onSurface = SoftCream
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DhakaDashColorScheme,
        typography = Typography,
        content = content
    )
}
