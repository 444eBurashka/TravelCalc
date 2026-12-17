package com.example.travelcalc.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import com.example.travelcalc.ui.LocalAppearance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DayColors = lightColorScheme(
    primary = Pine, onPrimary = Color.White, primaryContainer = Mint, onPrimaryContainer = Ink,
    secondary = Color(0xFF426260), secondaryContainer = Color(0xFFD5EDE5), onSecondaryContainer = Ink,
    background = Paper, onBackground = Ink, surface = Color.White, onSurface = Ink,
    surfaceContainer = Color.White, surfaceContainerLow = Paper, surfaceContainerHigh = Color.White,
    onSurfaceVariant = Color(0xFF4E6465), outline = Color(0xFF758A87), outlineVariant = Color(0xFFD5DFDA),
)

private val NightColors = darkColorScheme(
    primary = Mint, onPrimary = Ink, primaryContainer = Pine, onPrimaryContainer = Mint,
    secondary = Mint, secondaryContainer = Color(0xFF234A47), onSecondaryContainer = Mint,
    background = Night, onBackground = Paper, surface = Color(0xFF172C2F), onSurface = Paper,
    surfaceContainer = Color(0xFF172C2F), surfaceContainerLow = Night, surfaceContainerHigh = Color(0xFF203839),
    onSurfaceVariant = Color(0xFFB4C9C6), outline = Color(0xFF839D99), outlineVariant = Color(0xFF36504E),
)

@Composable
fun TravelCalcTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = LocalAppearance.current.palette
    val scheme = if (darkTheme) NightColors else DayColors
    MaterialTheme(
        colorScheme = scheme.copy(
            primary = if (darkTheme) palette.soft else palette.strong,
            primaryContainer = if (darkTheme) palette.strong else palette.soft,
            onPrimaryContainer = if (darkTheme) Color.White else palette.sky,
            secondaryContainer = if (darkTheme) palette.sky else palette.soft,
            onSecondaryContainer = if (darkTheme) palette.soft else palette.sky,
        ),
        typography = Typography,
        shapes = Shapes(
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
