package com.example.model

import java.util.UUID

enum class WidgetType(val wireName: String, val category: WidgetCategory) {
    VALUE("VALUE", WidgetCategory.SENSORS),
    GAUGE("GAUGE", WidgetCategory.SENSORS),
    BAR("BAR", WidgetCategory.SENSORS),
    CHART("CHART", WidgetCategory.SENSORS),
    HARDWARE("HARDWARE", WidgetCategory.SENSORS),
    NETWORK("NETWORK", WidgetCategory.SENSORS),
    STORAGE("STORAGE", WidgetCategory.SENSORS),
    PROCESSES("PROCESSES", WidgetCategory.SENSORS),
    BUTTON("BUTTON", WidgetCategory.CONTROL),
    SLIDER("SLIDER", WidgetCategory.CONTROL),
    MEDIA("MEDIA", WidgetCategory.CONTROL),
    NOWPLAYING("NOWPLAYING", WidgetCategory.CONTROL),
    QUEUE("QUEUE", WidgetCategory.CONTROL),
    SWITCHER("SWITCHER", WidgetCategory.CONTROL),
    CLOCK("CLOCK", WidgetCategory.INFORMATION),
    MONTH("MONTH", WidgetCategory.INFORMATION),
    FOOTBALL("FOOTBALL", WidgetCategory.INFORMATION),
    WEATHER("WEATHER", WidgetCategory.INFORMATION),
    CALENDAR("CALENDAR", WidgetCategory.INFORMATION),
    AI("AI", WidgetCategory.INFORMATION),
    STATUS("STATUS", WidgetCategory.INFORMATION),
    POMODORO("POMODORO", WidgetCategory.TOOLS),
    TIMER("TIMER", WidgetCategory.TOOLS),
    CLIPBOARD("CLIPBOARD", WidgetCategory.TOOLS),
    RECENT("RECENT", WidgetCategory.TOOLS),
    CHECKLIST("CHECKLIST", WidgetCategory.TOOLS),
    REMINDER("REMINDER", WidgetCategory.TOOLS),
    IMAGE("IMAGE", WidgetCategory.TOOLS),
    EMPTY("EMPTY", WidgetCategory.TOOLS),
    MIXER("MIXER", WidgetCategory.CONTROL),
    FPS("FPS", WidgetCategory.SENSORS),
    OBS("OBS", WidgetCategory.CONTROL),
    BATTERIES("BATTERIES", WidgetCategory.SENSORS),
    PRIVACY("PRIVACY", WidgetCategory.TOOLS),
    HA("HA", WidgetCategory.CONTROL),
    DEV("DEV", WidgetCategory.TOOLS),
    NOTES("NOTES", WidgetCategory.TOOLS),
    WORLDCLOCK("WORLDCLOCK", WidgetCategory.INFORMATION),
    FEED("FEED", WidgetCategory.INFORMATION),
    TICKER("TICKER", WidgetCategory.INFORMATION),
    POWER("POWER", WidgetCategory.CONTROL);

    companion object {
        fun fromWire(name: String): WidgetType? =
            entries.firstOrNull { it.wireName.equals(name, ignoreCase = true) }
    }
}

enum class WidgetCategory {
    SENSORS, CONTROL, INFORMATION, TOOLS
}

data class WidgetAlert(
    val enabled: Boolean = false,
    val warn: Double? = null,
    val crit: Double? = null,
    val below: Boolean = false
)

data class ChecklistItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val text: String,
    val done: Boolean = false
)

/** a reminder of the REMINDER widget (added on the device): a local date and time ("2026-12-05T14:00"), a description,
 *  and the advance notice in minutes (0: none) */
data class ReminderConfig(
    val id: String = "r_" + UUID.randomUUID().toString().take(8),
    val at: String = "",
    val text: String = "",
    val before: Int = 0
)

/** IMAGE: the PC's media ids, shown one after the other every [every] s; fit cover / contain / fill; fade / slide / none */
data class ImageConfig(
    val ids: List<String> = emptyList(),
    val every: Int = 5,
    val fit: String = "cover",
    val fx: String = "fade",
    val play: Boolean = true,
    val gif: Boolean = true
)

data class PomodoroConfig(
    val work: Int = 25,
    val brk: Int = 5
)

data class GridCellPos(
    val x: Int,
    val y: Int
)

data class WidgetPos(
    val portrait: GridCellPos? = null,
    val landscape: GridCellPos? = null
) {
    fun forOrientation(isLandscape: Boolean): GridCellPos? =
        if (isLandscape) landscape else portrait

    val isEmpty: Boolean
        get() = portrait == null && landscape == null
}

data class WidgetConfig(
    val id: String = "w_" + UUID.randomUUID().toString().take(8),
    val type: WidgetType,
    val sensors: List<String> = emptyList(),
    val actions: List<String> = emptyList(),
    val title: String? = null,
    val cols: Int = 1,
    val rows: Int = 1,
    val color: Int = 0,
    val windowSec: Int = 60,
    val alert: WidgetAlert = WidgetAlert(),
    val customMax: Double? = null,
    val pos: WidgetPos? = null,
    // Per-type fields
    val text: String? = null,
    val items: List<ChecklistItem> = emptyList(),
    val work: Int? = null,
    val brk: Int? = null,
    val pomo: PomodoroConfig? = null,
    val rems: List<ReminderConfig> = emptyList(),
    val img: ImageConfig? = null,
    /** a colour chosen for some of its sensors (bar, chart): sensor id -> colour index (as [color]) */
    val sensorColors: Map<String, Int> = emptyMap(),
    /** TIMER: countdown ("down", from [TimerConfig.min]) or stopwatch ("up"), and where it is */
    val tmr: TimerConfig? = null,
    /** RECENT: what it shows: "all", "folders" (folders and files), "apps" or "files" */
    val recShow: String? = null,
    /** FOOTBALL: the tabs shown ("game", "today", "table", "next") and the one it opens on */
    val fbTabs: List<String>? = null,
    val fbTab: String? = null,
    /** Generic per-widget editor options shared with PC/web (MIXER, FPS, OBS, BATTERIES, PRIVACY, HA, DEV, NOTES, WORLDCLOCK, FEED, TICKER, POWER) */
    val cfg: Map<String, String> = emptyMap()
) {
    fun effectiveWorkMin(): Int = (pomo?.work ?: work ?: 25).coerceIn(1, 180)
    fun effectiveBreakMin(): Int = (pomo?.brk ?: brk ?: 5).coerceIn(1, 60)
}

data class DashboardMode(
    val id: String = "m_" + UUID.randomUUID().toString().take(8),
    val name: String,
    val widgets: List<WidgetConfig> = emptyList(),
    /** the five custom colours (#rrggbb or null), the same in every mode: a widget's colour 10..14 */
    val palette: List<String?> = emptyList()
)

enum class TransportKind(val wireName: String) {
    WIFI("wifi"),
    BLUETOOTH("bt"),
    NONE("none")
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

sealed class AuthState {
    data object Idle : AuthState()
    data class Pending(val message: String) : AuthState()
    data object Approved : AuthState()
    data class Denied(val message: String) : AuthState()
}

data class PairedPc(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val btAddress: String? = null,
    val wifiHost: String? = null,
    val wifiHosts: List<String> = emptyList(),
    val wifiPort: Int = 47801,
    val wifiHttps: Boolean = false,
    val certFingerprint: String? = null,
    val token: String? = null,
    val linkedLayoutId: String? = null,
    val linkedLayoutName: String? = null,
    val scrollMode: ScrollMode = ScrollMode.CONTINUOUS,
    val scrollDirection: ScrollDirection = ScrollDirection.VERTICAL,
    val gridPortraitCols: Int = 0, // 0 = auto, 1..10 = fixed in portrait
    val gridPortraitRows: Int = 0, // 0 = auto, 1..10 = fixed rows per screen in portrait
    val gridLandscapeCols: Int = 0, // 0 = auto, 1..10 = fixed in landscape
    val gridLandscapeRows: Int = 0, // 0 = auto, 1..10 = fixed rows per screen in landscape
    val zoomPercent: Int = 100, // 80|90|100|110|125|150 (set on PC via view)
    val updateIntervalMs: Int = 1000, // 250..5000 ms (set on PC via view)
    val themeMode: ThemeMode = ThemeMode.DARK // "dark"|"light" (set on PC via view)
) {
    val hasWifi: Boolean get() = !wifiHost.isNullOrBlank() || wifiHosts.isNotEmpty()
    val hasBluetooth: Boolean get() = !btAddress.isNullOrBlank()

    fun columnsFor(isLandscape: Boolean): Int =
        (if (isLandscape) gridLandscapeCols else gridPortraitCols).coerceIn(0, 10)

    fun rowsFor(isLandscape: Boolean): Int =
        (if (isLandscape) gridLandscapeRows else gridPortraitRows).coerceIn(0, 10)
}

enum class ScrollMode(val wireName: String) {
    CONTINUOUS("continuous"),
    PAGES("pages")
}

enum class ScrollDirection(val wireName: String) {
    VERTICAL("v"),
    HORIZONTAL("h")
}

enum class ThemeMode(val wireName: String) {
    DARK("dark"),
    LIGHT("light")
}

data class AppSettings(
    val languageOverride: String? = null, // null = system, or en/pt/es/fr/de/it
    val fitToScreen: Boolean = true,
    val eventAlerts: Boolean = true, // a window (and a notification) at reminders and before the calendar's events
    val keepScreenOn: Boolean = true,
    val fullscreen: Boolean = false,
    val hideStatusBar: Boolean = true, // the notification bar hidden (a swipe from the top shows it for a moment)
    val vibrateOnTouch: Boolean = true,
    val pcNotifications: Boolean = true,
    val volumeKeysSwitchModes: Boolean = true,
    val reconnectTimeoutEnabled: Boolean = true,
    val reconnectTimeoutSec: Int = 5, // 1..60 s (up to 1 min) without a connection before opening the PC list (or the chosen app)
    val timeoutAppPackage: String? = null, // null = built-in PC list (ConnectionsScreen)
    val timeoutAppLabel: String? = null,
    val autoUpdateCheck: Boolean = true
)

data class PomodoroRuntimeState(
    val running: Boolean = false,
    val isBreak: Boolean = false,
    val completedSessions: Int = 0,
    val remainingSec: Int = 25 * 60,
    val targetEpochMs: Long = 0L
)

data class HistoryPoint(
    val timeMs: Long,
    val value: Double
)

data class LinkDiagnostics(
    val rttMs: Long? = null,
    val framesPerSec: Double = 0.0,
    val bytesPerSec: Double = 0.0,
    val subscribedCount: Int = 0,
    val connectedSinceMs: Long? = null
)

/** the TIMER widget: its kind and minutes, and its state now (kept with the mode, so every device shows the same) */
data class TimerConfig(
    val mode: String = "down",
    val min: Int = 5,
    val run: TimerRun? = null
)

/** a countdown runs until [end] (epoch ms) or waits with [left] seconds; a stopwatch has run [acc] s, and runs from [since] */
data class TimerRun(
    val end: Long? = null,
    val left: Double = 0.0,
    val since: Long? = null,
    val acc: Double = 0.0
)
