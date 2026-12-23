package com.vela.stream.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9DB8FF),
    onPrimary = Color(0xFF0A1738),
    primaryContainer = Color(0xFF243A6B),
    onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = Color(0xFF6FE3D2),
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF124A43),
    onSecondaryContainer = Color(0xFFB2F2E7),
    tertiary = Color(0xFFFFB86B),
    onTertiary = Color(0xFF472A00),
    background = Color(0xFF090C14),
    onBackground = Color(0xFFE7EAF3),
    surface = Color(0xFF101522),
    onSurface = Color(0xFFE7EAF3),
    surfaceVariant = Color(0xFF1A2133),
    onSurfaceVariant = Color(0xFFA9B1C7),
    surfaceContainer = Color(0xFF141A29),
    surfaceContainerHigh = Color(0xFF1A2133),
    surfaceContainerHighest = Color(0xFF222A40),
    outline = Color(0xFF3A435A),
    outlineVariant = Color(0xFF2A3247),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4A0500)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF3F5C9E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E2FF),
    onPrimaryContainer = Color(0xFF0A1738),
    secondary = Color(0xFF006B62),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB2F2E7),
    onSecondaryContainer = Color(0xFF003731),
    tertiary = Color(0xFF7A4E00),
    onTertiary = Color.White,
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF141824),
    surface = Color.White,
    onSurface = Color(0xFF141824),
    surfaceVariant = Color(0xFFE4E7F0),
    onSurfaceVariant = Color(0xFF474F63),
    surfaceContainer = Color(0xFFF0F1F8),
    surfaceContainerHigh = Color(0xFFE9EBF3),
    surfaceContainerHighest = Color(0xFFE1E4EE),
    outline = Color(0xFF7A8196),
    outlineVariant = Color(0xFFCBD0DE),
    error = Color(0xFFB3261E),
    onError = Color.White
)

@Composable
fun VelaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
