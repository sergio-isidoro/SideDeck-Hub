package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// Dark Palette (primary)
val DarkBackground = Color(0xFF0B0D12)
val DarkCard = Color(0xFF14171F)
val DarkCard2 = Color(0xFF1B1F2A)
val DarkLine = Color(0xFF262B38)
val DarkText = Color(0xFFE8EBF2)
val DarkMuted = Color(0xFF8A93A6)
val DarkDim = Color(0xFF5D6578)

// Light Palette (web dashboard)
val LightBackground = Color(0xFFEEF1F6)
val LightCard = Color(0xFFFFFFFF)
val LightCard2 = Color(0xFFF4F6FA)
val LightLine = Color(0xFFDDE2EA)
val LightText = Color(0xFF141821)
val LightMuted = Color(0xFF5B6475)
val LightDim = Color(0xFF8B94A5)

// Semantic Accents
val AccentBlue = Color(0xFF3B82F6)
val AccentViolet = Color(0xFFA855F7)
val StatusOk = Color(0xFF22C55E)
val StatusWarn = Color(0xFFF59E0B)
val StatusCrit = Color(0xFFEF4444)

// Widget Palette 0..7
val WidgetAccentColors = listOf(
    Color(0xFF22C55E), // 0 Emerald
    Color(0xFFEAB308), // 1 Yellow
    Color(0xFF3B82F6), // 2 Blue
    Color(0xFFF97316), // 3 Orange
    Color(0xFF06B6D4), // 4 Cyan
    Color(0xFF8B5CF6), // 5 Violet
    Color(0xFFEC4899), // 6 Pink
    Color(0xFF14B8A6)  // 7 Teal
)

/**
 * The dashboard's five custom colours (index 10..14 of a widget's colour), made in the PC's editor or the web dashboard
 * and kept with the modes ("palette", the same in every mode). Snapshot state: changing them redraws every widget.
 */
object WidgetPalette {
    var custom by mutableStateOf<List<Color?>>(emptyList())
        private set

    fun set(hex: List<String?>) {
        val next = (0 until 5).map { i -> hex.getOrNull(i)?.let(::parseHexColor) }
        if (next != custom) custom = next
    }
}

fun parseHexColor(s: String): Color? =
    Regex("^#([0-9a-fA-F]{6})$").find(s.trim())?.let { Color(0xFF000000 or it.groupValues[1].toLong(16)) }

/** a widget's colour: 0..7 the palette, 8 black, 9 white, 10..14 the custom ones (an empty one: the first colour) */
fun widgetColorAt(index: Int): Color = when (index) {
    8 -> Color(0xFF000000)
    9 -> Color(0xFFFFFFFF)
    in 10..14 -> WidgetPalette.custom.getOrNull(index - 10) ?: WidgetAccentColors[0]
    else -> WidgetAccentColors[index.mod(WidgetAccentColors.size)]
}

/** the colour of a chart's n-th series: the widget's, then the palette's next ones (as the web dashboard does) */
fun seriesColorAt(color: Int, n: Int): Color =
    if (n == 0) widgetColorAt(color) else widgetColorAt(if (color in 0..7) color + n else n - 1)
