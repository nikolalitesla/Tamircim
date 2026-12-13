package com.tamircim.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = TamircimGreen,
    onPrimary = Color.White,
    primaryContainer = TamircimLightSurface,
    onPrimaryContainer = TamircimAnthracite,
    secondary = TamircimAnthracite,
    onSecondary = Color.White,
    secondaryContainer = TamircimLightSurface,
    onSecondaryContainer = TamircimAnthracite,
    background = TamircimLightSurface,
    onBackground = TamircimAnthracite,
    surface = TamircimLightSurface,
    onSurface = TamircimAnthracite,
    surfaceVariant = Color(0xFFD3E2DA),
    onSurfaceVariant = Color(0xFF41564F),
    outline = Color(0xFF7A918A)
)

private val DarkColorScheme = darkColorScheme(
    primary = TamircimGreenLight,
    onPrimary = Color(0xFF00341F),
    primaryContainer = TamircimGreenDark,
    onPrimaryContainer = Color.White,
    secondary = TamircimLightSurface,
    onSecondary = TamircimAnthracite,
    secondaryContainer = TamircimGreenDark,
    onSecondaryContainer = Color.White,
    background = TamircimAnthracite,
    onBackground = TamircimOnSurfaceDark,
    surface = TamircimSurfaceDark,
    onSurface = TamircimOnSurfaceDark,
    surfaceVariant = Color(0xFF33463F),
    onSurfaceVariant = Color(0xFFB9CCC4),
    outline = Color(0xFF8AA39A)
)

/**
 * Tamircim uygulama teması.
 *
 * Renkler marka kimliğini korumak için sabittir; cihazın sistem ayarına göre
 * otomatik olarak açık veya koyu tema kullanılır.
 */
@Composable
fun TamircimTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
