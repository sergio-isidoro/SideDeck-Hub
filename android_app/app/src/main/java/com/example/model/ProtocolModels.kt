package com.example.model

data class SensorCatalogItem(
    val id: String,
    val name: String,
    val unit: String = "",
    val cat: String = "System",
    val group: String = "",
    val min: Double? = null,
    val max: Double? = null
)

data class ActionParam(
    val min: Double = 0.0,
    val max: Double = 100.0,
    val step: Double = 1.0,
    val unit: String = "%"
)

data class ActionItem(
    val id: String,
    val name: String,
    val group: String = "",
    val icon: String = "bolt",
    val confirm: Boolean = false,
    val builtin: Boolean = true,
    val param: ActionParam? = null,
    val state: String? = null,
    val image: String? = null
)

data class ProfileInfo(
    val id: String?,
    val name: String = "",
    val app: String = "",
    val actions: List<String> = emptyList()
)

data class ProcEntry(
    val name: String,
    val pid: Int = 0,
    val cpu: Double = 0.0,
    val mem: Double = 0.0
)

data class ProcsData(
    val cpu: List<ProcEntry> = emptyList(),
    val mem: List<ProcEntry> = emptyList()
)

data class MediaInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val app: String = "",
    val playing: Boolean = false,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val art: String? = null,
    val t: Long = 0L
)

data class DailyForecast(
    val date: String,
    val code: Int,
    val max: Double,
    val min: Double,
    val rain: Double = 0.0
)

data class WeatherInfo(
    val place: String = "",
    val code: Int = 0,
    val day: Boolean = true,
    val temp: Double = 0.0,
    val feels: Double = 0.0,
    val humidity: Double = 0.0,
    val wind: Double = 0.0,
    val unit: String = "°C",
    val windUnit: String = "km/h",
    val sunrise: String = "",
    val sunset: String = "",
    val daily: List<DailyForecast> = emptyList(),
    val t: Long = 0L
)

data class CalendarEvent(
    val title: String,
    val location: String = "",
    val start: String,
    val end: String = "",
    val allDay: Boolean = false
)

data class CalendarInfo(
    val events: List<CalendarEvent> = emptyList(),
    val notice: Int = 0,          // minutes before an event at which the device shows a notice (the PC sets it)
    val t: Long = 0L
)

data class ClaudeBlock(
    val start: Long,
    val end: Long,
    val tokens: Long,
    val output: Long,
    val msgs: Int
)

data class ClaudeSession(
    val project: String,
    val title: String,
    val model: String = "",
    val tokens: Long = 0L,
    val last: Long = 0L,
    val active: Boolean = false,
    val working: Boolean = false
)

data class ClaudeInfo(
    val block: ClaudeBlock? = null,
    val burn: Double = 0.0,
    val sessions: List<ClaudeSession> = emptyList()
)

data class CodexLimit(
    val used: Double = 0.0,
    val window: Int = 0
)

data class CodexInfo(
    val tokens: Long = 0L,
    val primary: CodexLimit? = null,
    val secondary: CodexLimit? = null
)

data class AiProviderSession(
    val project: String,
    val title: String,
    val model: String = "",
    val tokens: Long = 0L,
    val last: Long = 0L,
    val active: Boolean = false,
    val working: Boolean = false
)

data class AiProviderInfo(
    val id: String,
    val name: String,
    val status: String = "idle",
    val detail: String = "",
    val tokens: Long = 0L,
    val msgs: Int = 0,
    val sessions: List<AiProviderSession> = emptyList()
)

data class AiInfo(
    val claude: ClaudeInfo? = null,
    val codex: CodexInfo? = null,
    val providers: List<AiProviderInfo> = emptyList(),
    val t: Long = 0L
)

data class GameInfo(
    val appid: String = "",
    val name: String = "",
    val since: Long = 0L
)

data class AskOption(
    val id: String,
    val label: String,
    val style: String = ""
)

data class AskPrompt(
    val id: String,
    val title: String,
    val text: String,
    val options: List<AskOption>,
    val timeout: Int = 60,
    val receivedAtMs: Long = System.currentTimeMillis()
)

data class NotifyEvent(
    val title: String,
    val text: String,
    val level: String = "info",
    val t: Long = System.currentTimeMillis()
)

data class LayoutSummary(
    val id: String,
    val name: String,
    val updated: Long = 0L,
    val by: String = "",
    val modes: Int = 0
)

data class PcHelloInfo(
    val proto: Int = 2,
    val agent: String = "",
    val host: String = "",
    val os: String = "",
    val admin: Boolean = false,
    val transport: String = "",
    val features: Set<String> = emptySet(),
    val t: Long = 0L,
    val minAppVersion: String = ""
)

sealed class CompatibilityWarning {
    data class UpdateApp(val requiredVersion: String) : CompatibilityWarning()
    data class UpdatePc(val requiredVersion: String, val currentPcVersion: String) : CompatibilityWarning()
}

data class OrientationGridConfig(
    val cols: Int = 0,
    val rows: Int = 0
)

data class ScreenGridPayload(
    val portrait: OrientationGridConfig = OrientationGridConfig(),
    val landscape: OrientationGridConfig = OrientationGridConfig()
)

data class OrientationGridPatch(
    val cols: Int? = null,
    val rows: Int? = null
)

data class ViewGridPatch(
    val portrait: OrientationGridPatch? = null,
    val landscape: OrientationGridPatch? = null
)

data class ScreenMetricsPayload(
    val w: Int,
    val h: Int,
    val bar: Int = 0,
    val cols: Int,
    val row: Double,
    val gap: Int,
    val fit: Boolean,
    val base: Int,
    val rows: Int,
    val fixed: Boolean = false,
    val dpr: Double,
    val orientation: String,
    val scroll: String,
    val dir: String,
    val grid: ScreenGridPayload = ScreenGridPayload(),
    val zoom: Int = 100,
    val interval: Int = 1000,
    val theme: String = "dark",
    val alt: ScreenAltMetricsPayload? = null
)

data class ScreenAltMetricsPayload(
    val w: Int,
    val h: Int,
    val bar: Int = 0,
    val cols: Int,
    val row: Double,
    val gap: Int,
    val fit: Boolean,
    val base: Int,
    val rows: Int,
    val fixed: Boolean = false,
    val orientation: String
)

/** "clip": the texts last copied on the PC (only when the PC shares its clipboard) */
data class ClipItem(val id: String, val text: String, val t: Long = 0L)
data class ClipInfo(val items: List<ClipItem> = emptyList())

/** "recent": the PC's Quick access folders, recent files and programs; a device opens one by its id */
data class RecentItem(val id: String, val name: String, val kind: String = "file", val where: String = "", val icon: String? = null)
data class RecentInfo(val folders: List<RecentItem> = emptyList(), val files: List<RecentItem> = emptyList(), val apps: List<RecentItem> = emptyList())

/** "football": the chosen league and team (Settings > Data > Football on the PC), from ESPN */
data class FbSide(val id: String = "", val name: String = "", val abbr: String = "", val score: String? = null, val logo: String? = null)
data class FbGoal(val home: Boolean, val player: String, val min: String, val pen: Boolean = false, val og: Boolean = false)
data class FbEvent(val id: String = "", val date: String = "", val state: String = "pre", val clock: String = "", val detail: String = "",
                   val home: FbSide = FbSide(), val away: FbSide = FbSide(), val goals: List<FbGoal> = emptyList(), val comp: String = "")
data class FbRow(val id: String, val name: String, val abbr: String, val group: String?, val rank: Int, val p: Int, val gd: Int, val pts: Int)
data class FootballInfo(val league: String = "", val teamId: String? = null, val teamName: String = "", val game: FbEvent? = null,
                        val today: List<FbEvent> = emptyList(), val table: List<FbRow> = emptyList(),
                        val next: List<FbEvent> = emptyList(), val last: List<FbEvent> = emptyList(), val stale: Boolean = false,
                        val src: String = "")

data class MixerSession(val name: String, val vol: Int = 0, val muted: Boolean = false)
data class MixerInfo(val masterVol: Int = 0, val masterMuted: Boolean = false, val sessions: List<MixerSession> = emptyList())

data class ObsInput(val name: String, val muted: Boolean = false)
data class ObsInfo(
    val connected: Boolean = true,
    val recording: Boolean = false,
    val recTime: String = "",
    val streaming: Boolean = false,
    val streamTime: String = "",
    val scene: String = "",
    val scenes: List<String> = emptyList(),
    val inputs: List<ObsInput> = emptyList()
)

data class HaEntity(
    val id: String,
    val name: String,
    val state: String,
    val on: Boolean? = null,
    val unit: String = "",
    val domain: String = "",
    val brightness: Int? = null
)
data class HaInfo(val entities: List<HaEntity> = emptyList())

data class DevRepo(val name: String, val path: String = "", val branch: String = "", val dirty: Int = 0, val ok: Boolean = true)
data class DevPort(val port: Int, val label: String = "", val up: Boolean = false, val url: String = "")
data class DevContainer(val name: String, val state: String = "", val status: String = "")
data class DevInfo(
    val repos: List<DevRepo> = emptyList(),
    val ports: List<DevPort> = emptyList(),
    val docker: List<DevContainer> = emptyList()
)

data class NotesInfo(val file: String = "notes.md", val text: String = "", val updated: Long = 0L)

data class FeedItem(val title: String, val link: String = "", val source: String = "", val date: String = "")
data class FeedInfo(val items: List<FeedItem> = emptyList())

data class TickerItem(val symbol: String, val label: String = "", val price: Double = 0.0, val change: Double? = null, val currency: String = "USD")
data class TickerInfo(val items: List<TickerItem> = emptyList())
