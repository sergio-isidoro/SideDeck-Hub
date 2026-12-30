package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.i18n.AppStrings
import com.example.model.ActionItem
import com.example.model.SensorCatalogItem
import com.example.model.WidgetAlert
import com.example.model.WidgetType
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AlertLevel {
    NONE, WARN, CRIT
}

object Formatters {

    data class FormattedValue(val number: String, val unit: String) {
        val full: String get() = if (unit.isEmpty()) number else "$number $unit"
    }

    /**
     * Web dashboard formatting rules:
     * - B/s and B in KB/MB/GB (or TB)
     * - MHz -> GHz above 1000
     * - °C / % with one decimal under 100
     * - "—" when there is no value
     */
    fun formatSensorValue(value: Double?, unit: String): FormattedValue {
        if (value == null || value.isNaN() || value.isInfinite()) {
            return FormattedValue("—", "")
        }
        return when (unit) {
            "B/s" -> formatBytes(value, perSec = true)
            "B" -> formatBytes(value, perSec = false)
            "MHz" -> {
                if (abs(value) >= 1000.0) {
                    FormattedValue(String.format(Locale.US, "%.2f", value / 1000.0), "GHz")
                } else {
                    FormattedValue(value.roundToInt().toString(), "MHz")
                }
            }
            "°C", "°F", "%" -> {
                val str = if (abs(value) < 100.0) {
                    String.format(Locale.US, "%.1f", value)
                } else {
                    value.roundToInt().toString()
                }
                FormattedValue(str, unit)
            }
            "bool" -> FormattedValue(if (value != 0.0) "ON" else "OFF", "")
            "s" -> FormattedValue(formatDurationSeconds(value.toLong()), "")
            "ms" -> {
                val str = if (abs(value) < 100.0) {
                    String.format(Locale.US, "%.1f", value)
                } else {
                    value.roundToInt().toString()
                }
                FormattedValue(str, unit)
            }
            "FPS", "RPM", "Hz", "W", "dBm" -> {
                val str = if (abs(value) < 10.0 && value != value.roundToInt().toDouble()) {
                    String.format(Locale.US, "%.1f", value)
                } else {
                    value.roundToInt().toString()
                }
                FormattedValue(str, unit)
            }
            "V", "A" -> FormattedValue(String.format(Locale.US, "%.2f", value), unit)
            "GB" -> {
                val str = if (abs(value) >= 100.0) {
                    value.roundToInt().toString()
                } else {
                    String.format(Locale.US, "%.1f", value)
                }
                FormattedValue(str, unit)
            }
            "MB" -> {
                if (abs(value) >= 1024.0) {
                    val gb = value / 1024.0
                    val str = if (abs(gb) >= 100.0) gb.roundToInt().toString() else String.format(Locale.US, "%.1f", gb)
                    FormattedValue(str, "GB")
                } else {
                    FormattedValue(value.roundToInt().toString(), "MB")
                }
            }
            "Mbps" -> {
                if (abs(value) >= 1000.0) {
                    FormattedValue(String.format(Locale.US, "%.2f", value / 1000.0), "Gbps")
                } else {
                    FormattedValue(String.format(Locale.US, "%.1f", value), "Mbps")
                }
            }
            else -> {
                val str = if (abs(value) >= 100.0 || value == value.roundToInt().toDouble()) {
                    value.roundToInt().toString()
                } else {
                    String.format(Locale.US, "%.1f", value)
                }
                FormattedValue(str, unit)
            }
        }
    }

    fun formatBytes(bytes: Double, perSec: Boolean): FormattedValue {
        val suffix = if (perSec) "/s" else ""
        val a = abs(bytes)
        return when {
            a >= 1024.0 * 1024.0 * 1024.0 * 1024.0 -> {
                val tb = bytes / (1024.0 * 1024.0 * 1024.0 * 1024.0)
                val fmt = if (abs(tb) >= 100.0) "%.0f" else "%.1f"
                FormattedValue(String.format(Locale.US, fmt, tb), "TB$suffix")
            }
            a >= 1024.0 * 1024.0 * 1024.0 -> {
                val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                val fmt = if (abs(gb) >= 100.0) "%.0f" else "%.1f"
                FormattedValue(String.format(Locale.US, fmt, gb), "GB$suffix")
            }
            a >= 1024.0 * 1024.0 -> {
                val mb = bytes / (1024.0 * 1024.0)
                val fmt = if (abs(mb) >= 100.0) "%.0f" else "%.1f"
                FormattedValue(String.format(Locale.US, fmt, mb), "MB$suffix")
            }
            a >= 1024.0 -> {
                val kb = bytes / 1024.0
                val fmt = if (abs(kb) >= 100.0) "%.0f" else "%.1f"
                FormattedValue(String.format(Locale.US, fmt, kb), "KB$suffix")
            }
            else ->
                FormattedValue(bytes.roundToInt().toString(), "B$suffix")
        }
    }

    fun formatDurationSeconds(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0L)
        val days = s / 86400
        val hrs = (s % 86400) / 3600
        val mins = (s % 3600) / 60
        val secs = s % 60
        return when {
            days > 0 -> "${days}d ${hrs}h"
            hrs > 0 -> "${hrs}h ${mins}m"
            else -> "${mins}m ${secs}s"   // the web's dur()
        }
    }

    /** the web's bigNum: 1.24M, 12.3M, 1.20B, 9200, 12k */
    fun formatCompactTokens(tokens: Long): String = when {
        tokens >= 1_000_000_000 -> String.format(Locale.US, "%.2fB", tokens / 1e9)
        tokens >= 10_000_000 -> String.format(Locale.US, "%.1fM", tokens / 1e6)
        tokens >= 1_000_000 -> String.format(Locale.US, "%.2fM", tokens / 1e6)
        tokens >= 10_000 -> "${(tokens / 1e3).roundToInt()}k"
        else -> tokens.toString()
    }

    fun evaluateAlert(value: Double?, alert: WidgetAlert): AlertLevel {
        if (!alert.enabled || value == null) return AlertLevel.NONE
        return if (alert.below) {
            when {
                alert.crit != null && value <= alert.crit -> AlertLevel.CRIT
                alert.warn != null && value <= alert.warn -> AlertLevel.WARN
                else -> AlertLevel.NONE
            }
        } else {
            when {
                alert.crit != null && value >= alert.crit -> AlertLevel.CRIT
                alert.warn != null && value >= alert.warn -> AlertLevel.WARN
                else -> AlertLevel.NONE
            }
        }
    }

    fun sensorMax(item: SensorCatalogItem?, customMax: Double?): Double {
        if (customMax != null && customMax > 0.0) return customMax
        if (item?.max != null && item.max > 0.0) return item.max
        return when (item?.unit) {
            "%" -> 100.0
            "°C" -> 100.0
            "°F" -> 212.0
            "FPS" -> 240.0
            "W" -> 400.0
            "RPM" -> 3000.0
            else -> 100.0
        }
    }

    /**
     * Complete Material icon map matching PROTOCOL.md section 5 icon table.
     */
    fun actionIcon(name: String?, isPlaying: Boolean = false): ImageVector =
        if (WebIcons.has(name?.lowercase())) WebIcons.get(name!!.lowercase()) else materialActionIcon(name, isPlaying)

    /** names the web has no drawing for (it draws "bolt" then): kept as Material icons */
    private fun materialActionIcon(name: String?, isPlaying: Boolean): ImageVector = when (name?.lowercase()) {
        "bolt" -> Icons.Filled.Bolt
        "play_pause" -> if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow
        "skip_next" -> Icons.Filled.SkipNext
        "skip_previous" -> Icons.Filled.SkipPrevious
        "stop" -> Icons.Filled.Stop
        "volume_up" -> Icons.AutoMirrored.Filled.VolumeUp
        "volume_down" -> Icons.AutoMirrored.Filled.VolumeDown
        "volume_off" -> Icons.AutoMirrored.Filled.VolumeOff
        "mic_off" -> Icons.Filled.MicOff
        "lock" -> Icons.Filled.Lock
        "monitor_off" -> Icons.Filled.DesktopAccessDisabled
        "desktop" -> Icons.Filled.DesktopWindows
        "apps" -> Icons.Filled.Apps
        "screenshot" -> Icons.Filled.Screenshot
        "crop" -> Icons.Filled.Crop
        "bedtime" -> Icons.Filled.Bedtime
        "logout" -> Icons.AutoMirrored.Filled.Logout
        "restart" -> Icons.Filled.RestartAlt
        "power" -> Icons.Filled.PowerSettingsNew
        "keyboard" -> Icons.Filled.Keyboard
        "terminal" -> Icons.Filled.Terminal
        "launch" -> Icons.AutoMirrored.Filled.OpenInNew
        "web" -> Icons.Filled.Language
        "folder" -> Icons.Filled.Folder
        "music" -> Icons.Filled.MusicNote
        "videocam" -> Icons.Filled.Videocam
        "record" -> Icons.Filled.FiberManualRecord
        "game" -> Icons.Filled.SportsEsports
        "chat" -> Icons.AutoMirrored.Filled.Chat
        "code" -> Icons.Filled.Code
        "mail" -> Icons.Filled.Mail
        "star" -> Icons.Filled.Star
        "lightbulb" -> Icons.Filled.Lightbulb
        "home" -> Icons.Filled.Home
        "refresh" -> Icons.Filled.Refresh
        "repeat" -> Icons.Filled.Repeat
        "calculate" -> Icons.Filled.Calculate
        "book" -> Icons.AutoMirrored.Filled.MenuBook
        "map" -> Icons.Filled.Map
        "camera" -> Icons.Filled.PhotoCamera
        "image" -> Icons.Filled.Image
        "mic" -> Icons.Filled.Mic
        "headset" -> Icons.Filled.Headset
        "speaker" -> Icons.Filled.Speaker
        "tv" -> Icons.Filled.Tv
        "smartphone" -> Icons.Filled.Smartphone
        "laptop" -> Icons.Filled.Laptop
        "print" -> Icons.Filled.Print
        "wifi" -> Icons.Filled.Wifi
        "bluetooth" -> Icons.Filled.Bluetooth
        "usb" -> Icons.Filled.Usb
        "download" -> Icons.Filled.Download
        "upload" -> Icons.Filled.Upload
        "cloud" -> Icons.Filled.Cloud
        "save" -> Icons.Filled.Save
        "search" -> Icons.Filled.Search
        "settings" -> Icons.Filled.Settings
        "tune" -> Icons.Filled.Tune
        "calendar" -> Icons.Filled.CalendarMonth
        "schedule" -> Icons.Filled.Schedule
        "timer" -> Icons.Filled.Timer
        "notifications" -> Icons.Filled.Notifications
        "bookmark" -> Icons.Filled.Bookmark
        "favorite" -> Icons.Filled.Favorite
        "flag" -> Icons.Filled.Flag
        "person" -> Icons.Filled.Person
        "group" -> Icons.Filled.Group
        "shield" -> Icons.Filled.Shield
        "key" -> Icons.Filled.Key
        "bug" -> Icons.Filled.BugReport
        "brush" -> Icons.Filled.Brush
        "edit" -> Icons.Filled.Edit
        "delete" -> Icons.Filled.Delete
        "shuffle" -> Icons.Filled.Shuffle
        "fullscreen" -> Icons.Filled.Fullscreen
        "note" -> Icons.Filled.Description
        "cart" -> Icons.Filled.ShoppingCart
        "rocket" -> Icons.Filled.RocketLaunch
        else -> Icons.Filled.Bolt
    }

    /**
     * Header icon from the first sensor (temperature, CPU, GPU, RAM, network, disk) or widget type.
     */
    /**
     * The icon in a card's header, as the web picks it (widgets-extra.js widgetIcon): from its first sensor
     * (a temperature, FPS, or its category), a button's action, a volume slider, or else its type.
     */
    fun widgetHeaderIcon(
        type: WidgetType,
        firstSensor: SensorCatalogItem?,
        firstAction: ActionItem? = null,
        actionId: String? = null
    ): ImageVector {
        val name = when {
            firstSensor != null -> when {
                firstSensor.unit == "°C" -> "temp"
                firstSensor.unit == "FPS" -> "game"
                else -> CAT_ICON[firstSensor.cat] ?: "sensors"
            }
            type == WidgetType.BUTTON && firstAction != null && firstAction.image.isNullOrEmpty() -> firstAction.icon.ifBlank { "bolt" }
            type == WidgetType.SLIDER && (actionId ?: firstAction?.id)?.contains("volume") == true -> "volume_up"
            else -> TYPE_ICON[type] ?: "bolt"
        }
        return WebIcons.get(name, stroke = 2f)
    }

    private val CAT_ICON = mapOf(
        "CPU" to "cpu", "GPU" to "gpu", "RAM" to "memory", "Network" to "web", "Disk" to "save", "Board" to "cpu",
        "System" to "bolt", "Weather" to "cloud", "AI" to "code", "Home" to "home", "Custom" to "tune"
    )
    private val TYPE_ICON = mapOf(
        WidgetType.PROCESSES to "apps", WidgetType.BUTTON to "bolt", WidgetType.SLIDER to "tune", WidgetType.MEDIA to "music",
        WidgetType.NOWPLAYING to "headset", WidgetType.CLOCK to "schedule", WidgetType.HARDWARE to "cpu",
        WidgetType.NETWORK to "wifi", WidgetType.STORAGE to "save", WidgetType.STATUS to "sensors", WidgetType.EMPTY to "note",
        WidgetType.WEATHER to "cloud", WidgetType.CALENDAR to "calendar", WidgetType.AI to "code", WidgetType.POMODORO to "timer",
        WidgetType.CHECKLIST to "bookmark", WidgetType.REMINDER to "bell", WidgetType.IMAGE to "image",
        WidgetType.MONTH to "calendar", WidgetType.TIMER to "hourglass", WidgetType.QUEUE to "queue",
        WidgetType.CLIPBOARD to "clipboard", WidgetType.RECENT to "history", WidgetType.SWITCHER to "layers", WidgetType.FOOTBALL to "ball",
        WidgetType.MIXER to "volume_up", WidgetType.FPS to "game", WidgetType.OBS to "videocam",
        WidgetType.BATTERIES to "bolt", WidgetType.PRIVACY to "shield", WidgetType.HA to "home",
        WidgetType.DEV to "terminal", WidgetType.NOTES to "note", WidgetType.WORLDCLOCK to "schedule",
        WidgetType.FEED to "web", WidgetType.TICKER to "bolt", WidgetType.POWER to "power"
    )

    /**
     * WMO Weather code to Material icon (day/night aware).
     */
    fun weatherIcon(code: Int, isDay: Boolean): ImageVector = when (code) {
        0 -> if (isDay) Icons.Filled.WbSunny else Icons.Filled.NightsStay
        1, 2 -> if (isDay) Icons.Filled.WbCloudy else Icons.Filled.NightsStay
        3 -> Icons.Filled.Cloud
        45, 48 -> Icons.Filled.FilterDrama
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> Icons.Filled.WaterDrop
        71, 73, 75, 77, 85, 86 -> Icons.Filled.AcUnit
        95, 96, 99 -> Icons.Filled.Thunderstorm
        else -> if (isDay) Icons.Filled.WbSunny else Icons.Filled.Cloud
    }

    fun weatherCondition(code: Int, strings: AppStrings): String = when (code) {
        // (the web's WMO table: widgets-extra.js)
        0 -> strings.weatherClear
        1 -> strings.weatherMostlyClear
        2 -> strings.weatherPartlyCloudy
        3 -> strings.weatherOvercast
        45, 48 -> strings.weatherFog
        51, 53, 55, 56, 57 -> strings.weatherDrizzle
        61, 63, 65, 66, 67 -> strings.weatherRain
        80, 81, 82 -> strings.weatherShowers
        71, 73, 75, 77, 85, 86 -> strings.weatherSnow
        95, 96, 99 -> strings.weatherStorm
        else -> strings.weatherClear
    }
}
