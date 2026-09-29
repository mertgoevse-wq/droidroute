package com.droidroute.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Graphite instrument panel + brass accent (per docs/14-design-system.md)
private val Graphite900 = Tokens.graphite900
private val Graphite800 = Tokens.graphite800
private val Graphite700 = Tokens.graphite700
private val Graphite600 = Tokens.graphite600
private val Graphite500 = Tokens.graphite500
private val Graphite400 = Tokens.graphite400
private val Graphite300 = Tokens.graphite300
private val Graphite200 = Tokens.graphite200
private val Graphite100 = Tokens.graphite100
private val Graphite50 = Tokens.graphite50

private val Brass500 = Tokens.brass500
private val Brass400 = Tokens.brass400
private val Brass300 = Tokens.brass300
private val Brass600 = Tokens.brass600
private val Brass700 = Tokens.brass700
private val Brass200 = Tokens.brass200
private val Brass100 = Tokens.brass100
private val Brass50 = Tokens.brass50

private val Red500 = Tokens.red500
private val Red600 = Tokens.red600
private val Green500 = Tokens.green500
private val Green600 = Tokens.green600
private val Amber500 = Tokens.amber500
private val Amber600 = Tokens.amber600
private val Blue500 = Tokens.blue500
private val Blue600 = Tokens.blue600
private val Blue100 = Tokens.blue100
private val Red100 = Tokens.red100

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
    inversePrimary = Brass600,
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
    inversePrimary = Brass400,
)
