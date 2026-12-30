package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.i18n.AppStrings
import com.example.i18n.LocalStrings
import com.example.model.*
import com.example.ui.theme.widgetColorAt
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.min

@Immutable
data class WidgetLiveData(
    val catalog: List<SensorCatalogItem> = emptyList(),
    val catalogMap: Map<String, SensorCatalogItem> = emptyMap(),
    val actionsMap: Map<String, ActionItem> = emptyMap(),
    val sensorValues: Map<String, Double?> = emptyMap(),
    val histories: Map<String, List<HistoryPoint>> = emptyMap(),
    val procs: ProcsData = ProcsData(),
    val mediaInfo: MediaInfo? = null,
    val weatherInfo: WeatherInfo? = null,
    val calendarInfo: CalendarInfo? = null,
    val aiInfo: AiInfo? = null,
    val gameInfo: GameInfo? = null,
    val pcHello: PcHelloInfo? = null,
    val diagnostics: LinkDiagnostics = LinkDiagnostics(),
    val pomodoroState: PomodoroRuntimeState = PomodoroRuntimeState(),
    val mediaReady: Set<String> = emptySet(),         // the IMAGE widget's pictures already on the phone
    val clipInfo: ClipInfo? = null,
    val recentInfo: RecentInfo? = null,
    val queueInfo: QueueInfo? = null,
    val desktopsInfo: DesktopsInfo? = null,
    val footballInfo: FootballInfo? = null,
    val mixerInfo: MixerInfo? = null,
    val obsInfo: ObsInfo? = null,
    val haInfo: HaInfo? = null,
    val devInfo: DevInfo? = null,
    val notesInfo: NotesInfo? = null,
    val feedInfo: FeedInfo? = null,
    val tickerInfo: TickerInfo? = null
)

@Immutable
data class WidgetCallbacks(
    val enabled: Boolean = true,
    val onRunAction: (actionId: String, value: Double?, isSliderDrag: Boolean) -> Unit = { _, _, _ -> },
    val onTogglePomodoro: (workMin: Int, breakMin: Int) -> Unit = { _, _ -> },
    val onResetPomodoro: (workMin: Int) -> Unit = {},
    val onSkipPomodoro: (workMin: Int, breakMin: Int) -> Unit = { _, _ -> },
    val onUpdateChecklist: (widgetId: String, items: List<ChecklistItem>) -> Unit = { _, _ -> },
    val onNeedMedia: (ids: List<String>) -> Unit = {},
    val onUpdateReminders: (widgetId: String, rems: List<ReminderConfig>) -> Unit = { _, _ -> },
    val mediaFile: (id: String) -> java.io.File? = { null },
    val onPcRequest: (id: String, value: String, label: String) -> Unit = { _, _, _ -> },
    val onUpdateTimer: (widgetId: String, tmr: TimerConfig) -> Unit = { _, _ -> },
    val onTimerDone: (widgetId: String) -> Unit = {}
)

fun widgetTypeDisplayName(type: WidgetType, strings: AppStrings): String = when (type) {
    WidgetType.VALUE -> strings.wtValue
    WidgetType.GAUGE -> strings.wtGauge
    WidgetType.BAR -> strings.wtBar
    WidgetType.CHART -> strings.wtChart
    WidgetType.HARDWARE -> strings.wtHardware
    WidgetType.NETWORK -> strings.wtNetwork
    WidgetType.STORAGE -> strings.wtStorage
    WidgetType.PROCESSES -> strings.wtProcesses
    WidgetType.BUTTON -> strings.wtButton
    WidgetType.SLIDER -> strings.wtSlider
    WidgetType.MEDIA -> strings.wtMedia
    WidgetType.NOWPLAYING -> strings.wtNowPlaying
    WidgetType.CLOCK -> strings.wtClock
    WidgetType.WEATHER -> strings.wtWeather
    WidgetType.CALENDAR -> strings.wtCalendar
    WidgetType.AI -> strings.wtAi
    WidgetType.STATUS -> strings.wtStatus
    WidgetType.POMODORO -> strings.wtPomodoro
    WidgetType.CHECKLIST -> strings.wtChecklist
    WidgetType.REMINDER -> strings.wtReminder
    WidgetType.IMAGE -> strings.wtImage
    WidgetType.EMPTY -> strings.wtEmpty
    WidgetType.MONTH -> strings.wtMonth
    WidgetType.TIMER -> strings.wtTimer
    WidgetType.QUEUE -> strings.wtQueue
    WidgetType.CLIPBOARD -> strings.wtClipboard
    WidgetType.RECENT -> strings.wtRecent
    WidgetType.SWITCHER -> strings.wtSwitcher
    WidgetType.FOOTBALL -> strings.wtFootball
    WidgetType.MIXER -> strings.wtMixer
    WidgetType.FPS -> strings.wtFps
    WidgetType.OBS -> strings.wtObs
    WidgetType.BATTERIES -> strings.wtBatteries
    WidgetType.PRIVACY -> strings.wtPrivacy
    WidgetType.HA -> strings.wtHa
    WidgetType.DEV -> strings.wtDev
    WidgetType.NOTES -> strings.wtNotes
    WidgetType.WORLDCLOCK -> strings.wtWorldClock
    WidgetType.FEED -> strings.wtFeed
    WidgetType.TICKER -> strings.wtTicker
    WidgetType.POWER -> strings.wtPower
}

@Composable
fun WidgetRenderer(
    widget: WidgetConfig,
    data: WidgetLiveData,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    reduceMotion: Boolean,
    callbacks: WidgetCallbacks,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val accent = widgetColorAt(widget.color)

    // BUTTON has no header and uses its specialized tile inside the card chrome
    if (widget.type == WidgetType.BUTTON) {
        ButtonWidgetCard(
            widget = widget,
            data = data,
            accent = accent,
            widthDp = widthDp,
            heightDp = heightDp,
            textScale = textScale,
            reduceMotion = reduceMotion,
            onTriggerAction = callbacks.onRunAction,
            enabled = callbacks.enabled,
            modifier = modifier
        )
        return
    }

    val firstSensor = widget.sensors.firstOrNull()?.let { data.catalogMap[it] }
    val primaryVal = widget.sensors.firstOrNull()?.let { data.sensorValues[it] }
    // (a reminder: yellow from its advance notice, red when due)
    val alertLevel = if (widget.type == WidgetType.REMINDER) {
        val now = System.currentTimeMillis()
        val st = widget.rems.map { ReminderTime.state(it, now) }
        if ("due" in st) AlertLevel.CRIT else if ("soon" in st) AlertLevel.WARN else AlertLevel.NONE
    } else Formatters.evaluateAlert(primaryVal, widget.alert)
    // the web's title (app.js widgetTitle): its own, its first sensor's name, its one action's name, its type's name
    val defaultTitle = firstSensor?.name
        ?: widget.actions.singleOrNull()?.let { data.actionsMap[it]?.name?.takeIf { n -> n.isNotBlank() } }
        ?: widgetTypeDisplayName(widget.type, strings)
    val title = widget.title?.takeIf { it.isNotBlank() } ?: defaultTitle
    val firstActionId = widget.actions.firstOrNull()
    val headerIcon = Formatters.widgetHeaderIcon(widget.type, firstSensor, firstActionId?.let { data.actionsMap[it] }, firstActionId)
    val metrics = CardLayoutMetrics.compute(widthDp, heightDp)
    val compactHeader = metrics.isCompact
    // a gauge in a low, wide card: its header in the empty corner beside the dial, which then gets the whole
    // height (web: g-float, when the dial at full height leaves the header's width free on its side)
    val headTextW = rememberTextWidthDp(title, 12.5f, FontWeight.SemiBold)
    // (a dial under 44 dp even at full height still loses its header, as the web)
    val floatHeader = widget.type == WidgetType.GAUGE && metrics.isCompact && metrics.innerHDp >= 44f && run {
        val headW = (22f + 9f + headTextW) * metrics.scaleK
        val dialW = min(metrics.innerWDp, metrics.innerHDp * 120f / 84f)
        (metrics.innerWDp - dialW) / 2f >= headW + 6f
    }
    val showHeader = when {
        floatHeader -> true
        widget.type == WidgetType.NOWPLAYING -> metrics.scaledWDp >= 36f &&
            nowPlayingHeaderFits(metrics, data.mediaInfo, data.gameInfo?.takeIf { it.name.isNotBlank() }, strings, rememberBase64Bitmap(data.mediaInfo?.art) != null)
        // a chart keeps a line of legend under it: the header leaves first (web: FIT_DROP CHART .wh, then .legend)
        widget.type == WidgetType.CHART -> shouldShowWidgetHeader(type = widget.type, hasCustomTitle = !widget.title.isNullOrBlank(), metrics = metrics,
            extraBottomReserveDp = if (widget.sensors.isEmpty()) 0f else (if (heightDp <= 170.dp) 3f else 6f) + 12f * textScale * 1.35f)
        else -> shouldShowWidgetHeader(type = widget.type, hasCustomTitle = !widget.title.isNullOrBlank(), metrics = metrics)
    }

    DashboardCard(
        accentColor = accent,
        modifier = modifier,
        widthDp = widthDp,
        heightDp = heightDp,
        alertLevel = alertLevel,
        showHeader = showHeader,
        headerTitle = title,
        headerIcon = headerIcon,
        compactRow = compactHeader,
        reduceMotion = reduceMotion,
        floatHeader = floatHeader
    ) {
        WidgetBodyContent(
            widget = widget,
            data = data,
            accent = accent,
            widthDp = widthDp,
            heightDp = heightDp,
            textScale = textScale,
            reduceMotion = reduceMotion,
            callbacks = callbacks
        )
    }
}

@Composable
internal fun WidgetBodyContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: androidx.compose.ui.graphics.Color,
    widthDp: Dp,
    heightDp: Dp,
    textScale: Float,
    reduceMotion: Boolean,
    callbacks: WidgetCallbacks
) {
    when (widget.type) {
        WidgetType.VALUE -> ValueWidgetContent(widget, data, widthDp, heightDp, textScale)
        WidgetType.GAUGE -> GaugeWidgetContent(widget, data, accent, widthDp, heightDp, textScale)
        WidgetType.BAR -> BarWidgetContent(widget, data, accent, heightDp, textScale)
        WidgetType.CHART -> ChartWidgetContent(widget, data, accent, widthDp, heightDp, textScale)
        WidgetType.HARDWARE -> HardwareWidgetContent(data, accent, widthDp, heightDp, textScale)
        WidgetType.NETWORK -> NetworkWidgetContent(data, accent, widthDp, heightDp, textScale)
        WidgetType.STORAGE -> StorageWidgetContent(data, accent, widthDp, heightDp, textScale)
        WidgetType.PROCESSES -> ProcessesWidgetContent(data, accent, widthDp, heightDp, textScale, widget)
        WidgetType.SLIDER -> SliderWidgetContent(widget, data, accent, widthDp, heightDp, textScale, callbacks.onRunAction, enabled = callbacks.enabled)
        WidgetType.MEDIA -> MediaWidgetContent(data, accent, widthDp, heightDp, textScale, reduceMotion, callbacks.onRunAction, enabled = callbacks.enabled)
        WidgetType.NOWPLAYING -> NowPlayingWidgetContent(data, accent, widthDp, heightDp, textScale, reduceMotion, callbacks.onRunAction, enabled = callbacks.enabled)
        WidgetType.CLOCK -> ClockWidgetContent(widget, accent, widthDp, heightDp, textScale)
        WidgetType.WEATHER -> WeatherWidgetContent(data, accent, widthDp, heightDp, textScale, widget)
        WidgetType.CALENDAR -> CalendarWidgetContent(data, accent, widthDp, heightDp, textScale)
        WidgetType.AI -> AiWidgetContent(data, accent, widthDp, heightDp, textScale)
        WidgetType.STATUS -> StatusWidgetContent(data, heightDp, textScale)
        WidgetType.POMODORO -> PomodoroWidgetContent(
            widget = widget,
            data = data,
            accent = accent,
            widthDp = widthDp,
            heightDp = heightDp,
            textScale = textScale,
            reduceMotion = reduceMotion,
            onToggle = callbacks.onTogglePomodoro,
            onReset = callbacks.onResetPomodoro,
            onSkip = callbacks.onSkipPomodoro,
            enabled = callbacks.enabled
        )
        WidgetType.CHECKLIST -> ChecklistWidgetContent(
            widget = widget,
            accent = accent,
            heightDp = heightDp,
            textScale = textScale,
            onUpdateItems = { items -> callbacks.onUpdateChecklist(widget.id, items) },
            enabled = callbacks.enabled
        )
        // a note: the checklist's list, without the box (lines added here, × deletes one)
        WidgetType.EMPTY -> ChecklistWidgetContent(
            widget = widget, accent = accent, heightDp = heightDp, textScale = textScale,
            onUpdateItems = { items -> callbacks.onUpdateChecklist(widget.id, items) }, enabled = callbacks.enabled, note = true
        )
        WidgetType.REMINDER -> ReminderWidgetContent(widget, accent, heightDp, textScale, callbacks)
        WidgetType.IMAGE -> ImageWidgetContent(widget, data, callbacks, textScale)
        WidgetType.MONTH -> MonthWidgetContent(data, accent, heightDp, textScale, callbacks.enabled)
        WidgetType.TIMER -> TimerWidgetContent(widget, accent, widthDp, heightDp, textScale, callbacks.enabled,
            onUpdate = { callbacks.onUpdateTimer(widget.id, it) }, onDone = { callbacks.onTimerDone(widget.id) })
        WidgetType.QUEUE -> QueueWidgetContent(data, accent, heightDp, textScale, callbacks.onRunAction, callbacks.enabled)
        WidgetType.CLIPBOARD -> ClipboardWidgetContent(data, accent, heightDp, textScale, callbacks.enabled) { callbacks.onPcRequest("pc.clip_set", it, "") }
        WidgetType.RECENT -> RecentWidgetContent(widget, data, accent, heightDp, textScale, callbacks.enabled) { id, name -> callbacks.onPcRequest("pc.open_recent", id, name) }
        WidgetType.SWITCHER -> SwitcherWidgetContent(data, accent, heightDp, textScale, callbacks.onRunAction, callbacks.enabled)
        WidgetType.FOOTBALL -> FootballWidgetContent(widget, data, accent, textScale)
        WidgetType.MIXER -> MixerWidgetContent(widget, data, accent, textScale, callbacks)
        WidgetType.FPS -> FpsWidgetContent(widget, data, accent, textScale)
        WidgetType.OBS -> ObsWidgetContent(widget, data, accent, textScale, callbacks)
        WidgetType.BATTERIES -> BatteriesWidgetContent(widget, data, textScale)
        WidgetType.PRIVACY -> PrivacyWidgetContent(widget, data, textScale, callbacks)
        WidgetType.HA -> HaWidgetContent(widget, data, accent, textScale, callbacks)
        WidgetType.DEV -> DevWidgetContent(widget, data, textScale, callbacks)
        WidgetType.NOTES -> NotesWidgetContent(widget, data, textScale, callbacks)
        WidgetType.WORLDCLOCK -> WorldClockWidgetContent(widget, textScale)
        WidgetType.FEED -> FeedWidgetContent(widget, data, textScale, callbacks)
        WidgetType.TICKER -> TickerWidgetContent(widget, data, textScale)
        WidgetType.POWER -> PowerWidgetContent(widget, accent, textScale, callbacks)
        WidgetType.BUTTON -> Unit
    }
}
