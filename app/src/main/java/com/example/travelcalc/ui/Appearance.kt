package com.example.travelcalc.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.travelcalc.ui.theme.*

internal enum class Palette(val title: String, val strong: Color, val soft: Color, val sky: Color) {
    FOREST("Лес", Pine, Mint, Ink),
    SEA("Океан", Color(0xFF1557A0), Color(0xFFBCDFFF), Color(0xFF102D51)),
    SUNSET("Терракота", Color(0xFF9A3D25), Color(0xFFFFD6BE), Color(0xFF50251E)),
    LILAC("Лаванда", Color(0xFF674397), Color(0xFFE6D4FF), Color(0xFF37244D)),
}

internal enum class DisplayMode(val title: String) {
    SYSTEM("Как на устройстве"), LIGHT("Светлая"), DARK("Тёмная")
}

internal data class Appearance(
    val palette: Palette = Palette.FOREST,
    val mode: DisplayMode = DisplayMode.SYSTEM,
    val landscape: Boolean = true,
)

internal val LocalAppearance = staticCompositionLocalOf { Appearance() }

@Composable
internal fun PersonalizedTheme(content: @Composable ((Appearance) -> Unit) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var current by remember {
        mutableStateOf(Appearance(
            Palette.entries.find { it.name == prefs.getString("palette", null) } ?: Palette.FOREST,
            DisplayMode.entries.find { it.name == prefs.getString("mode", null) } ?: DisplayMode.SYSTEM,
            prefs.getBoolean("landscape", true),
        ))
    }
    val dark = when (current.mode) {
        DisplayMode.SYSTEM -> isSystemInDarkTheme()
        DisplayMode.DARK -> true
        DisplayMode.LIGHT -> false
    }
    CompositionLocalProvider(LocalAppearance provides current) {
        TravelCalcTheme(darkTheme = dark) {
            content { next ->
                prefs.edit().putString("palette", next.palette.name).putString("mode", next.mode.name)
                    .putBoolean("landscape", next.landscape).apply()
                current = next
            }
        }
    }
}

@Composable
internal fun AppearanceButton(change: (Appearance) -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    val current = LocalAppearance.current
    TextButton({ visible = true }) { Text("Оформление") }
    if (!visible) return
    AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text("Оформление") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Цвет приложения", style = MaterialTheme.typography.titleMedium)
                Palette.entries.forEach { palette ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp).background(palette.strong, CircleShape))
                        Choice(palette.title, current.palette == palette) { change(current.copy(palette = palette)) }
                    }
                }
                Text("Тема", style = MaterialTheme.typography.titleMedium)
                DisplayMode.entries.forEach { mode ->
                    Choice(mode.title, current.mode == mode) { change(current.copy(mode = mode)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Пейзаж в шапке", Modifier.weight(1f))
                    Switch(current.landscape, { change(current.copy(landscape = it)) })
                }
            }
        },
        confirmButton = { TextButton({ visible = false }) { Text("Готово") } },
        dismissButton = { TextButton({ change(Appearance()) }) { Text("Сбросить") } },
    )
}
