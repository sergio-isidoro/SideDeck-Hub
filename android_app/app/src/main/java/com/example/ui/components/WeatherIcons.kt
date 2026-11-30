package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The web dashboard's weather icons (widgets-extra.js WXI): 24 x 24, flat colours, the same paths.
 * Generated from the same table as the web's, so both draw exactly the same icons.
 */
object WeatherIcons {
    private class E(val stroke: Boolean, val d: String, val color: Long, val s: Float, val dx: Float, val dy: Float)

    private val DATA: Map<String, List<E>> = mapOf(
        "clear" to listOf(E(false, "M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z", 0xFFFBBF24, 1f, 0f, 0f), E(true, "M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55", 0xFFFBBF24, 1f, 0f, 0f)),
        "clear_n" to listOf(E(false, "M20.5 14.2A8.5 8.5 0 1 1 9.8 3.5a6.8 6.8 0 0 0 10.7 10.7z", 0xFFFCD34D, 1f, 0f, 0f)),
        "mostly_clear" to listOf(E(false, "M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z", 0xFFFBBF24, 1f, 0f, 0f), E(true, "M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55", 0xFFFBBF24, 1f, 0f, 0f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.55f, 10.4f, 9.6f)),
        "mostly_clear_n" to listOf(E(false, "M20.5 14.2A8.5 8.5 0 1 1 9.8 3.5a6.8 6.8 0 0 0 10.7 10.7z", 0xFFFCD34D, 1f, 0f, 0f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.55f, 10.4f, 9.6f)),
        "partly" to listOf(E(false, "M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z", 0xFFFBBF24, 0.62f, 0.6f, 0.4f), E(true, "M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55", 0xFFFBBF24, 0.62f, 0.6f, 0.4f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.85f, 3.6f, 3.4f)),
        "partly_n" to listOf(E(false, "M20.5 14.2A8.5 8.5 0 1 1 9.8 3.5a6.8 6.8 0 0 0 10.7 10.7z", 0xFFFCD34D, 0.62f, 0.6f, 0.4f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.85f, 3.6f, 3.4f)),
        "cloudy" to listOf(E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFF94A3B8, 0.7f, 7.4f, 0.6f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.86f, 0.6f, 3.2f)),
        "fog" to listOf(E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFCBD5E1, 0.8f, 2.4f, -1.4f), E(true, "M4 17.5h16M6 20.6h12", 0xFF94A3B8, 1f, 0f, 0f)),
        "drizzle" to listOf(E(false, "M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z", 0xFFFBBF24, 0.55f, 0.4f, 0.2f), E(true, "M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55", 0xFFFBBF24, 0.55f, 0.4f, 0.2f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.8f, 4.2f, 1.2f), E(true, "M10 18.4l-.8 2.2M14 18.4l-.8 2.2M18 18.4l-.8 2.2", 0xFF60A5FA, 1f, 0f, 0f)),
        "rain" to listOf(E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.9f, 1.2f, -2.2f), E(true, "M8.2 17.6l-1.1 3.2M12.2 17.6l-1.1 3.2M16.2 17.6l-1.1 3.2", 0xFF60A5FA, 1f, 0f, 0f)),
        "snow" to listOf(E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.9f, 1.2f, -2.2f), E(false, "M7.1 19.3a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0zM11.1 21a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0zM15.1 19.3a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0z", 0xFFBAE6FD, 1f, 0f, 0f)),
        "storm" to listOf(E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFF94A3B8, 0.9f, 1.2f, -2.2f), E(false, "M12.6 13.6l-3.1 4.9h2.6l-1.5 4 4.6 -6h-2.7l1.7 -2.9z", 0xFFFBBF24, 1f, 0f, 0f)),
        "drop" to listOf(E(false, "M12 3.2c3.2 4.2 5.8 7.3 5.8 10.4a5.8 5.8 0 0 1 -11.6 0c0 -3.1 2.6 -6.2 5.8 -10.4z", 0xFF60A5FA, 1f, 0f, 0f)),
        "wind" to listOf(E(true, "M3 9h10.5a2.6 2.6 0 1 0 -2.6 -2.6M3 13h15a2.6 2.6 0 1 1 -2.6 2.6M3 17h7", 0xFF94A3B8, 1f, 0f, 0f)),
        "showers" to listOf(E(false, "M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z", 0xFFFBBF24, 0.55f, 0.4f, 0.2f), E(true, "M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55", 0xFFFBBF24, 0.55f, 0.4f, 0.2f), E(false, "M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z", 0xFFE2E8F0, 0.8f, 4.2f, 1.2f), E(true, "M10 18.4l-.8 2.2M14 18.4l-.8 2.2M18 18.4l-.8 2.2", 0xFF60A5FA, 1f, 0f, 0f))
    )
    private val cache = HashMap<String, ImageVector>()

    /** the icon for a key of the web's table (clear, partly, rain..., `_n` for the night ones, drop, wind) */
    fun icon(key: String): ImageVector = cache.getOrPut(key) {
        val els = DATA[key] ?: DATA.getValue("cloudy")
        val b = ImageVector.Builder(name = "wx_$key", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        els.forEach { e ->
            b.group(scaleX = e.s, scaleY = e.s, translationX = e.dx, translationY = e.dy) {
                val nodes = PathParser().parsePathString(e.d).toNodes()
                if (e.stroke) addPath(nodes, fill = null, stroke = SolidColor(Color(e.color)), strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
                else addPath(nodes, fill = SolidColor(Color(e.color)))
            }
        }
        b.build()
    }

    /** a WMO weather code's icon, by day or by night, as the web's wmo() */
    fun forCode(code: Int, isDay: Boolean): ImageVector {
        val k = when (code) {
            0 -> "clear"; 1 -> "mostly_clear"; 2 -> "partly"; 3 -> "cloudy"; 45, 48 -> "fog"
            51, 53, 55, 56, 57 -> "drizzle"; 61, 63, 65, 66, 67 -> "rain"; 71, 73, 75, 77, 85, 86 -> "snow"
            80, 81, 82 -> "showers"; 95, 96, 99 -> "storm"; else -> "cloudy"
        }
        val key = when {
            isDay -> k
            DATA.containsKey(k + "_n") -> k + "_n"
            k == "drizzle" || k == "showers" -> "rain"
            else -> k
        }
        return icon(key)
    }
}
