package com.droidroute.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Graphite instrument panel + brass accent (per docs/14-design-system.md)
private val Graphite900 = Color(0xFF0C0A09)
private val Graphite800 = Color(0xFF1C1917)
private val Graphite700 = Color(0xFF292524)
private val Graphite600 = Color(0xFF44403C)
private val Graphite500 = Color(0xFF57534E)
private val Graphite400 = Color(0xFF78716C)
private val Graphite300 = Color(0xFFA8A29E)
private val Graphite200 = Color(0xFFD6D3D1)
private val Graphite100 = Color(0xFFE7E5E4)
private val Graphite50 = Color(0xFFF5F5F4)

private val Brass500 = Color(0xFFFF9900)
private val Brass400 = Color(0xFFFFB040)
private val Brass300 = Color(0xFFFFC878)
private val Brass600 = Color(0xFFE08600)
private val Brass700 = Color(0xFFB86D00)
private val Brass200 = Color(0xFFFFDDAC)
private val Brass100 = Color(0xFFFFEFD3)
private val Brass50 = Color(0xFFFFF8ED)

private val Red500 = Color(0xFFEF4444)
private val Red600 = Color(0xFFDC2626)
private val Green500 = Color(0xFF22C55E)
private val Green600 = Color(0xFF16A34A)
private val Amber500 = Color(0xFFF59E0B)
private val Amber600 = Color(0xFFD97706)
private val Blue500 = Color(0xFF3B82F6)
private val Blue600 = Color(0xFF2563EB)
private val Blue100 = Color(0xFFDBEAFE)
private val Red100 = Color(0xFFFEF2F2)

val DarkColorScheme = darkColorScheme(
    primary = Brass500,
    onPrimary = Color.Black,
    primaryContainer = Brass700,
    onPrimaryContainer = Color.White,
    secondary = Brass300,
    onSecondary = Color.Black,
    secondaryContainer = Brass600,
    onSecondaryContainer = Color.White,
    tertiary = Blue500,
    onTertiary = Color.White,
    tertiaryContainer = Blue600,
    onTertiaryContainer = Color.White,
    error = Red500,
    onError = Color.White,
    errorContainer = Red600,
    onErrorContainer = Color.White,
    background = Graphite900,
    onBackground = Color.White,
    surface = Graphite800,
    onSurface = Color.White,
    surfaceVariant = Graphite700,
    onSurfaceVariant = Graphite300,
    outline = Graphite600,
    outlineVariant = Graphite700,
    scrim = Color.Black,
    inverseSurface = Graphite100,
    inverseOnSurface = Graphite900,
    inversePrimary = Brass600
)

val LightColorScheme = lightColorScheme(
    primary = Brass600,
    onPrimary = Color.White,
    primaryContainer = Brass200,
    onPrimaryContainer = Graphite900,
    secondary = Brass400,
    onSecondary = Color.White,
    secondaryContainer = Brass100,
    onSecondaryContainer = Graphite900,
    tertiary = Blue600,
    onTertiary = Color.White,
    tertiaryContainer = Blue100,
    onTertiaryContainer = Graphite900,
    error = Red600,
    onError = Color.White,
    errorContainer = Red100,
    onErrorContainer = Graphite900,
    background = Graphite50,
    onBackground = Graphite900,
    surface = Color.White,
    onSurface = Graphite900,
    surfaceVariant = Graphite100,
    onSurfaceVariant = Graphite600,
    outline = Graphite400,
    outlineVariant = Graphite300,
    scrim = Color.Black,
    inverseSurface = Graphite800,
    inverseOnSurface = Graphite50,
    inversePrimary = Brass400
)