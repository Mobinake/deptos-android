package com.deptos.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E6B4F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB4F1CE),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF4F6355),
    tertiary = Color(0xFF3D6473),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF98D5B3),
    onPrimary = Color(0xFF003825),
    primaryContainer = Color(0xFF14513A),
    onPrimaryContainer = Color(0xFFB4F1CE),
    secondary = Color(0xFFB6CCBB),
    tertiary = Color(0xFFA5CDDD),
    error = Color(0xFFFFB4AB),
)

@Composable
fun DeptosTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
