package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import com.example.BuildConfig
import java.io.IOException
import com.example.i18n.StringsCatalog
import com.example.layout.GridPacker
import com.example.model.*
import com.example.protocol.FrameDecoder
import com.example.protocol.IncomingMessage
import com.example.protocol.ProtocolCodec
import com.example.protocol.ReconnectBackoff
import com.example.service.MonitorService
import com.example.service.NotificationHelper
import com.example.transport.BluetoothRfcommLink
import com.example.transport.Link
import com.example.transport.WifiWebSocketLink
import com.example.update.AppUpdateState
import com.example.update.AppUpdater
import com.example.update.ReleaseInfo
import com.example.update.VersionComparator
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class PairingStatus(
    val active: Boolean = false,
    val code: String = "",
    val statusText: String = "",
    val error: String? = null
)

data class SnackbarMessage(
    val text: String,
    val level: String = "info",
    val id: Long = System.nanoTime()
)

/**
 * Single source of truth for SideDeck Hub (SideDeck Hub protocol v2 / agent 1.0.0).
 * Manages transport links, reconnect/fallback, session handshake, frame decoding (max 4 Hz UI),
 * modes, shared layouts, PC visual dashboard editor, info blocks, notifications, ask prompts,
 * and local Pomodoro persistence.
 */
class PcRepository(private val appContext: Context) {

    companion object {
        val APP_VERSION: String = BuildConfig.VERSION_NAME
        private const val FG_PING_INTERVAL_MS = 1_000L
        private const val BG_PING_INTERVAL_MS = 2_000L
        private const val FG_DEAD_LINK_TIMEOUT_MS = 3_000L
        private const val BG_DEAD_LINK_TIMEOUT_MS = 15_000L
        private const val CONNECT_ATTEMPT_TIMEOUT_MS = 3_000L
        private const val MAX_WIFI_ATTEMPT_TIMEOUT_MS = 12_000L
        private const val MEDIA_PART_STALE_MS = 60_000L
        private const val HEARTBEAT_TICK_MS = 500L
        private const val UI_THROTTLE_MS = 250L // Max 4 UI updates/sec per widget
    }

    private data class SessionResult(
        val denied: Boolean,
        val becameLive: Boolean
    )

    private val store = SettingsStore(appContext)
    private val appUpdater = AppUpdater(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val frameDecoder = FrameDecoder()
    private val backoff = ReconnectBackoff()

    private val reqSeq = AtomicInteger(1)
    private val lastReceiveMs = AtomicLong(0L)
    private val lastUiEmitMs = AtomicLong(0L)
    private val lastSliderSendMs = AtomicLong(0L)
    private val bytesWindow = ArrayDeque<Pair<Long, Int>>()
    private val frameTimesWindow = ArrayDeque<Long>()

    @Volatile
    private var deviceId: String = ""
    @Volatile
    private var currentLink: Link? = null
    // the link of the session running now: what is sent goes there. (currentLink is the one being tried: a second
    // attempt that fails must not leave the live session unable to send, without subscriptions until a restart)
    @Volatile private var sessionLink: Link? = null
    @Volatile
    private var lastTransportAttempted: TransportKind = TransportKind.NONE
    @Volatile
    private var userWantsConnected: Boolean = false
    val isConnectionDesired: Boolean get() = userWantsConnected
    @Volatile
    private var isAppInForeground: Boolean = true
    @Volatile
    private var isScreenOn: Boolean = run {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isInteractive ?: true
    }
    private data class MeasuredGridGeometry(
        val gridWidthDp: Float,
        val gridHeightDp: Float,
        val dpr: Float,
        val isLandscape: Boolean,
        val barHeightDp: Float
    )

    @Volatile
    private var lastScreenPayload: ScreenMetricsPayload? = null
    @Volatile
    private var lastGeometry: MeasuredGridGeometry? = null
    @Volatile
    private var lastPortraitGeometry: MeasuredGridGeometry? = null
    @Volatile
    private var lastLandscapeGeometry: MeasuredGridGeometry? = null
    @Volatile
    private var currentSubscribedIds: List<String> = emptyList()
    @Volatile
    private var currentProcsSubscribed: Boolean = false

    private val isForegroundActive: Boolean
        get() = isAppInForeground && isScreenOn

    private var connectionLoopJob: Job? = null
    private var reconnectWakeSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var layoutSaveDebounceJob: Job? = null
    private var pomodoroTickerJob: Job? = null
    private var pairingJob: Job? = null
    private var updateJob: Job? = null

    // --- Public StateFlows ---

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _pairedPcs = MutableStateFlow<List<PairedPc>>(emptyList())
    val pairedPcs: StateFlow<List<PairedPc>> = _pairedPcs.asStateFlow()

    private val _activePc = MutableStateFlow<PairedPc?>(null)
    val activePc: StateFlow<PairedPc?> = _activePc.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _activeTransport = MutableStateFlow(TransportKind.NONE)
    val activeTransport: StateFlow<TransportKind> = _activeTransport.asStateFlow()

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _pcHello = MutableStateFlow<PcHelloInfo?>(null)
    val pcHello: StateFlow<PcHelloInfo?> = _pcHello.asStateFlow()

    private val _compatibilityWarning = MutableStateFlow<CompatibilityWarning?>(null)
    val compatibilityWarning: StateFlow<CompatibilityWarning?> = _compatibilityWarning.asStateFlow()

    private val _catalog = MutableStateFlow<List<SensorCatalogItem>>(emptyList())
    val catalog: StateFlow<List<SensorCatalogItem>> = _catalog.asStateFlow()

    private val _actions = MutableStateFlow<List<ActionItem>>(emptyList())
    val actions: StateFlow<List<ActionItem>> = _actions.asStateFlow()

    private val _profile = MutableStateFlow<ProfileInfo?>(null)
    val profile: StateFlow<ProfileInfo?> = _profile.asStateFlow()

    private val _sensorValues = MutableStateFlow<Map<String, Double?>>(emptyMap())
    val sensorValues: StateFlow<Map<String, Double?>> = _sensorValues.asStateFlow()

    private val _sensorHistories = MutableStateFlow<Map<String, List<HistoryPoint>>>(emptyMap())
    val sensorHistories: StateFlow<Map<String, List<HistoryPoint>>> = _sensorHistories.asStateFlow()

    private val _procs = MutableStateFlow(ProcsData())
    val procs: StateFlow<ProcsData> = _procs.asStateFlow()

    private val _mediaInfo = MutableStateFlow<MediaInfo?>(null)
    val mediaInfo: StateFlow<MediaInfo?> = _mediaInfo.asStateFlow()

    private val _weatherInfo = MutableStateFlow<WeatherInfo?>(null)
    val weatherInfo: StateFlow<WeatherInfo?> = _weatherInfo.asStateFlow()

    private val _calendarInfo = MutableStateFlow<CalendarInfo?>(null)
    val calendarInfo: StateFlow<CalendarInfo?> = _calendarInfo.asStateFlow()

    private val _aiInfo = MutableStateFlow<AiInfo?>(null)
    val aiInfo: StateFlow<AiInfo?> = _aiInfo.asStateFlow()

    private val _gameInfo = MutableStateFlow<GameInfo?>(null)
    val gameInfo: StateFlow<GameInfo?> = _gameInfo.asStateFlow()
    private val _clipInfo = MutableStateFlow<ClipInfo?>(null)
    val clipInfo: StateFlow<ClipInfo?> = _clipInfo.asStateFlow()
    private val _recentInfo = MutableStateFlow<RecentInfo?>(null)
    val recentInfo: StateFlow<RecentInfo?> = _recentInfo.asStateFlow()
    private val _queueInfo = MutableStateFlow<QueueInfo?>(null)
    val queueInfo: StateFlow<QueueInfo?> = _queueInfo.asStateFlow()
    private val _footballInfo = MutableStateFlow<FootballInfo?>(null)
    val footballInfo: StateFlow<FootballInfo?> = _footballInfo.asStateFlow()
    private val _desktopsInfo = MutableStateFlow<DesktopsInfo?>(null)
    val desktopsInfo: StateFlow<DesktopsInfo?> = _desktopsInfo.asStateFlow()
    private val _mixerInfo = MutableStateFlow<MixerInfo?>(null)
    val mixerInfo: StateFlow<MixerInfo?> = _mixerInfo.asStateFlow()
    private val _obsInfo = MutableStateFlow<ObsInfo?>(null)
    val obsInfo: StateFlow<ObsInfo?> = _obsInfo.asStateFlow()
    private val _haInfo = MutableStateFlow<HaInfo?>(null)
    val haInfo: StateFlow<HaInfo?> = _haInfo.asStateFlow()
    private val _devInfo = MutableStateFlow<DevInfo?>(null)
    val devInfo: StateFlow<DevInfo?> = _devInfo.asStateFlow()
    private val _notesInfo = MutableStateFlow<NotesInfo?>(null)
    val notesInfo: StateFlow<NotesInfo?> = _notesInfo.asStateFlow()
    private val _feedInfo = MutableStateFlow<FeedInfo?>(null)
    val feedInfo: StateFlow<FeedInfo?> = _feedInfo.asStateFlow()
    private val _tickerInfo = MutableStateFlow<TickerInfo?>(null)
    val tickerInfo: StateFlow<TickerInfo?> = _tickerInfo.asStateFlow()

    private val _activeAsks = MutableStateFlow<List<AskPrompt>>(emptyList())
    val activeAsks: StateFlow<List<AskPrompt>> = _activeAsks.asStateFlow()

    private val _sharedLayouts = MutableStateFlow<List<LayoutSummary>>(emptyList())
    val sharedLayouts: StateFlow<List<LayoutSummary>> = _sharedLayouts.asStateFlow()

    // --- pictures of the IMAGE widget: asked from the PC by id, in pieces, kept in files/media ---
    private val mediaDir by lazy { java.io.File(appContext.filesDir, "media").apply { mkdirs() } }
    private val _mediaReady = MutableStateFlow<Set<String>>(emptySet())
    val mediaReady: StateFlow<Set<String>> = _mediaReady.asStateFlow()
    private class PendingMediaTransfer(total: Int, @Volatile var updatedAtMs: Long) {
        val parts: Array<ByteArray?> = arrayOfNulls(total)
    }

    private val mediaAsked = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val mediaParts = java.util.concurrent.ConcurrentHashMap<String, PendingMediaTransfer>()

    fun mediaFile(id: String): java.io.File? =
        if (MEDIA_ID.matches(id)) java.io.File(mediaDir, id).takeIf { it.isFile } else null

    /** the pictures an IMAGE widget shows and this phone hasn't got: asked from the PC (again after 20 s) */
    fun requestMedia(ids: List<String>) {
        val now = System.currentTimeMillis()
        ids.filter { MEDIA_ID.matches(it) && it !in _mediaReady.value }.forEach { id ->
            if (mediaFile(id) != null) { _mediaReady.value = _mediaReady.value + id; return@forEach }
            val asked = mediaAsked[id]
            if (asked != null && now - asked < 20_000L) return@forEach
            mediaAsked[id] = now
            scope.launch { sendJson(ProtocolCodec.encodeMediaRequest(id)) }
        }
    }

    private fun pruneStaleMediaTransfers(now: Long) {
        mediaParts.entries.removeIf { now - it.value.updatedAtMs > MEDIA_PART_STALE_MS }
    }

    private fun handleMediaPiece(m: IncomingMessage.Media) {
        if (!MEDIA_ID.matches(m.id) || m.error != null || m.n !in 1..1024 || m.i !in 0 until m.n) return
        val now = System.currentTimeMillis()
        pruneStaleMediaTransfers(now)
        val decoded = try { android.util.Base64.decode(m.data, android.util.Base64.DEFAULT) } catch (_: Exception) { return }
        val transfer = mediaParts.compute(m.id) { _, existing ->
            if (existing != null && existing.parts.size == m.n) existing
            else PendingMediaTransfer(m.n, now)
        } ?: return
        val completed: List<ByteArray>? = synchronized(transfer) {
            transfer.updatedAtMs = now
            transfer.parts[m.i] = decoded
            if (transfer.parts.all { it != null }) {
                transfer.parts.map { it!! }
            } else {
                null
            }
        }
        if (completed == null) return
        mediaParts.remove(m.id, transfer)
        try {
            val tmp = java.io.File(mediaDir, m.id + ".part")
            tmp.outputStream().use { o -> completed.forEach { o.write(it) } }
            if (!tmp.renameTo(java.io.File(mediaDir, m.id))) tmp.delete()
            _mediaReady.value = _mediaReady.value + m.id
        } catch (_: Exception) {
        }
    }

    // --- reminders (REMINDER widget): a notification at the advance notice and at the date, once each ---
    private val reminderPrefs by lazy { appContext.getSharedPreferences("reminders", Context.MODE_PRIVATE) }
    private val _reminderAlerts = MutableStateFlow<List<ReminderAlert>>(emptyList())
    val reminderAlerts: StateFlow<List<ReminderAlert>> = _reminderAlerts.asStateFlow()

    /** the window of a reminder that fired: confirmed, it goes */
    fun confirmReminder(key: String) { _reminderAlerts.value = _reminderAlerts.value.filterNot { it.key == key } }

    private fun remindersTick() {
        val now = System.currentTimeMillis()
        // Countdown timers fire even when calendar/reminder event alerts are disabled.
        _modes.value.flatMap { it.widgets }.filter { it.type == WidgetType.TIMER && it.tmr?.mode != "up" }.forEach { w ->
            val end = w.tmr?.run?.end
            if (end != null && end <= now) scope.launch { timerDone(w.id) }
        }
        if (!_settings.value.eventAlerts) return
        val strings = StringsCatalog.forLang(_settings.value.languageOverride)
        val fired = reminderPrefs.all
        val edit = reminderPrefs.edit()
        var changed = false
        fun fire(key: String, title: String, text: String, at: Long, due: Boolean, calendar: Boolean) {
            edit.putLong(key, now); changed = true
            val body = if (due) text.ifBlank { ReminderTime.date(at, strings) } else "${ReminderTime.left(at - now, strings)} · ${text.ifBlank { ReminderTime.date(at, strings) }}"
            NotificationHelper.showReminder(appContext, title, body, key.hashCode())
            _reminderAlerts.value = _reminderAlerts.value + ReminderAlert(key, title, text, ReminderTime.date(at, strings), due, ReminderTime.left(at - now, strings), calendar)
        }
        _modes.value.forEach { mode ->
            mode.widgets.filter { it.type == WidgetType.REMINDER }.forEach { w ->
                val title = w.title?.takeIf { it.isNotBlank() } ?: strings.wtReminder
                w.rems.forEach { r ->
                    val at = ReminderTime.parse(r.at) ?: return@forEach
                    val key = "${w.id}|${r.id}|${r.at}"
                    if (now >= at && now - at < 6 * 3600_000L && !fired.containsKey("$key|due")) fire("$key|due", title, r.text, at, true, false)
                    else if (r.before > 0 && now < at && now >= at - r.before * 60_000L && !fired.containsKey("$key|pre")) fire("$key|pre", title, r.text, at, false, false)
                }
            }
        }
        // the calendar's events: a notice the minutes before each one that the PC sets (Settings › Data on the PC)
        _calendarInfo.value?.takeIf { it.notice > 0 }?.let { cal ->
            cal.events.filter { !it.allDay }.forEach { ev ->
                val at = ReminderTime.parse(ev.start) ?: return@forEach
                val key = "cal|${ev.title}|${ev.start}"
                if (now < at && now >= at - cal.notice * 60_000L && !fired.containsKey(key)) fire(key, ev.title.ifBlank { strings.wtCalendar }, ev.location, at, false, true)
            }
        }
        if (changed) {
            fired.forEach { (k, v) -> if (v is Long && now - v > 60L * 86_400_000L) edit.remove(k) }
            edit.apply()
        }
    }

    private val _modes = MutableStateFlow<List<DashboardMode>>(emptyList())
    val modes: StateFlow<List<DashboardMode>> = _modes.asStateFlow()

    private val _activeModeId = MutableStateFlow<String?>(null)
    val activeModeId: StateFlow<String?> = _activeModeId.asStateFlow()

    private val _diagnostics = MutableStateFlow(LinkDiagnostics())
    val diagnostics: StateFlow<LinkDiagnostics> = _diagnostics.asStateFlow()

    private val _pomodoroState = MutableStateFlow(PomodoroRuntimeState())
    val pomodoroState: StateFlow<PomodoroRuntimeState> = _pomodoroState.asStateFlow()

    private val _pairingStatus = MutableStateFlow(PairingStatus())
    val pairingStatus: StateFlow<PairingStatus> = _pairingStatus.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<SnackbarMessage>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val snackbarEvents: SharedFlow<SnackbarMessage> = _snackbarEvents.asSharedFlow()

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    private val _reconnectSessionNonce = MutableStateFlow(0L)
    val reconnectSessionNonce: StateFlow<Long> = _reconnectSessionNonce.asStateFlow()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    init {
        scope.launch {
            deviceId = store.getOrCreateDeviceId()
            launch {
                store.settingsFlow.collect { s ->
                    val prevLang = StringsCatalog.resolveLangCode(_settings.value.languageOverride)
                    val nextLang = StringsCatalog.resolveLangCode(s.languageOverride)
                    _settings.value = s
                    if (_initialized.value && prevLang != nextLang && _authState.value is AuthState.Approved) {
                        sendJson(ProtocolCodec.encodeLang(nextLang))
                    }
                }
            }

            val pcs = store.loadPairedPcs()
            _pairedPcs.value = pcs
            val savedActivePcId = store.loadActivePcId()
            val selectedPc = pcs.firstOrNull { it.id == savedActivePcId } ?: pcs.firstOrNull()
            _activePc.value = selectedPc

            loadModesForPc(selectedPc?.id ?: "default")

            // Restore Pomodoro state across restarts
            val savedPomo = store.loadPomodoroState()
            restorePomodoroState(savedPomo)

            _initialized.value = true

            // the pictures already here, and the reminders/timers clock (every 5 s while the app runs)
            launch(Dispatchers.IO) {
                _mediaReady.value = mediaDir.listFiles()?.map { it.name }?.filter { MEDIA_ID.matches(it) }?.toSet().orEmpty()
            }
            launch {
                while (true) {
                    try { remindersTick() } catch (_: Exception) { }
                    delay(5_000L)
                }
            }

            // Auto-connect if we have a paired PC
            if (selectedPc != null) {
                connectToActivePc()
            }

            // Periodic GitHub Releases update check (every 12 h when enabled)
            launch {
                delay(3_000L)
                while (isActive) {
                    if (_settings.value.autoUpdateCheck) {
                        val elapsed = System.currentTimeMillis() - store.loadLastUpdateCheckMs()
                        if (elapsed >= AppUpdater.CHECK_INTERVAL_MS) {
                            checkForUpdatesInternal(manual = false)
                        }
                    }
                    delay(AppUpdater.CHECK_INTERVAL_MS)
                }
            }
        }
    }

    fun setAppForeground(inForeground: Boolean) {
        val wasForeground = isAppInForeground
        isAppInForeground = inForeground
        if (inForeground) {
            isScreenOn = true
            if (!wasForeground) {
                backoff.reset()
                if (_connectionState.value == ConnectionState.CONNECTED &&
                    System.currentTimeMillis() - lastReceiveMs.get() > FG_DEAD_LINK_TIMEOUT_MS
                ) {
                    scope.launch {
                        sessionLink?.close()
                        currentLink?.close()
                    }
                } else {
                    triggerImmediateReconnect()
                }
            }
        }
    }

    fun setScreenOn(screenOn: Boolean) {
        isScreenOn = screenOn
        if (screenOn) {
            backoff.reset()
            triggerImmediateReconnect()
        }
    }

    // --- Settings ---

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val prev = _settings.value
        val next = transform(prev)
        _settings.value = next
        scope.launch { store.saveSettings(next) }
        if (prev.fitToScreen != next.fitToScreen) {
            refreshAndSendScreen(forceSend = false)
        }
        if (!prev.autoUpdateCheck && next.autoUpdateCheck) {
            scope.launch {
                val elapsed = System.currentTimeMillis() - store.loadLastUpdateCheckMs()
                if (elapsed >= AppUpdater.CHECK_INTERVAL_MS) {
                    checkForUpdatesInternal(manual = false)
                }
            }
        }
    }

    // --- App Self-Updates (GitHub Releases) ---

    fun checkForUpdates(manual: Boolean = true) {
        val cur = _updateState.value
        if (cur is AppUpdateState.Downloading || cur is AppUpdateState.Checking) return
        if (manual && cur is AppUpdateState.ReadyToInstall) {
            _showUpdateDialog.value = true
            return
        }
        if (updateJob?.isActive == true) return
        updateJob = scope.launch {
            checkForUpdatesInternal(manual)
        }
    }

    private suspend fun checkForUpdatesInternal(manual: Boolean) {
        val cur = _updateState.value
        if (cur is AppUpdateState.Downloading || cur is AppUpdateState.ReadyToInstall) return
        if (manual) {
            _updateState.value = AppUpdateState.Checking
        }
        try {
            val savedEtag = store.loadUpdateEtag()
            val cachedRelease = store.loadCachedRelease()
            val reqEtag = if (!manual || cachedRelease != null) savedEtag else null
            val result = withContext(Dispatchers.IO) {
                appUpdater.fetchLatestReleaseConditional(reqEtag)
            }
            val now = System.currentTimeMillis()
            store.saveLastUpdateCheckMs(now)
            val release = if (result.notModified) {
                cachedRelease
            } else {
                store.saveUpdateEtag(result.etag)
                store.saveCachedRelease(result.release)
                result.release
            }
            if (release != null &&
                release.version.isNotBlank() &&
                VersionComparator.isNewer(release.version, APP_VERSION) &&
                !release.apkUrl.isNullOrBlank() &&
                !release.shaUrl.isNullOrBlank()
            ) {
                _updateState.value = AppUpdateState.Available(release, now)
                val dismissed = store.loadDismissedUpdateVersion()
                if (manual || dismissed != release.version) {
                    _showUpdateDialog.value = true
                }
            } else {
                _updateState.value = AppUpdateState.UpToDate(now)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (manual) {
                _updateState.value = AppUpdateState.Error(e.message ?: "Update check failed")
            }
        }
    }

    fun openUpdateDialog() {
        _showUpdateDialog.value = true
    }

    fun dismissCompatibilityWarning() {
        _compatibilityWarning.value = null
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
        val cur = _updateState.value
        when (cur) {
            is AppUpdateState.Available -> {
                scope.launch { store.saveDismissedUpdateVersion(cur.release.version) }
            }
            is AppUpdateState.Error -> {
                val rel = cur.release
                if (rel != null) {
                    _updateState.value = AppUpdateState.Available(rel, System.currentTimeMillis())
                }
            }
            else -> Unit
        }
    }

    fun startUpdateInstall(release: ReleaseInfo) {
        val cur = _updateState.value
        if (cur is AppUpdateState.Downloading) {
            _showUpdateDialog.value = true
            return
        }
        updateJob?.cancel()
        updateJob = scope.launch {
            _showUpdateDialog.value = true
            _updateState.value = AppUpdateState.Downloading(release, null)
            try {
                val apkFile = withContext(Dispatchers.IO) {
                    appUpdater.downloadAndVerifyApk(release) { progress ->
                        _updateState.value = AppUpdateState.Downloading(release, progress)
                    }
                }
                if (appUpdater.canRequestPackageInstalls()) {
                    _updateState.value = AppUpdateState.ReadyToInstall(
                        release = release,
                        apkPath = apkFile.absolutePath,
                        needsPermission = false
                    )
                    val launched = withContext(Dispatchers.Main) {
                        appUpdater.launchApkInstaller(appContext, apkFile)
                    }
                    if (launched) {
                        _showUpdateDialog.value = false
                    } else {
                        _updateState.value = AppUpdateState.Error("Unable to start installer", release)
                    }
                } else {
                    _updateState.value = AppUpdateState.ReadyToInstall(
                        release = release,
                        apkPath = apkFile.absolutePath,
                        needsPermission = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _updateState.value = AppUpdateState.Error(e.message ?: "Download failed", release)
            }
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        appUpdater.openInstallPermissionSettings(context)
    }

    fun retryPendingUpdateInstall() {
        val cur = _updateState.value as? AppUpdateState.ReadyToInstall ?: return
        if (!appUpdater.canRequestPackageInstalls()) return
        val apkFile = File(cur.apkPath)
        if (!apkFile.isFile) {
            _updateState.value = AppUpdateState.Available(cur.release, System.currentTimeMillis())
            return
        }
        _updateState.value = cur.copy(needsPermission = false)
        if (appUpdater.launchApkInstaller(appContext, apkFile)) {
            _showUpdateDialog.value = false
        }
    }

    // --- PC Management & Pairing ---

    fun selectPc(pcId: String) {
        val target = _pairedPcs.value.firstOrNull { it.id == pcId } ?: return
        val samePc = _activePc.value?.id == pcId
        if (samePc && _connectionState.value == ConnectionState.CONNECTED) return
        if (samePc) {
            connectToActivePc()
            return
        }
        scope.launch {
            disconnectInternal(clearUserWant = false)
            _activePc.value = target
            store.saveActivePcId(pcId)
            resetSessionData()
            loadModesForPc(pcId)
            connectToActivePc()
        }
    }

    fun forgetPc(pcId: String) {
        scope.launch {
            val wasActive = _activePc.value?.id == pcId
            if (wasActive) {
                disconnectInternal(clearUserWant = true)
            }
            val updated = _pairedPcs.value.filterNot { it.id == pcId }
            _pairedPcs.value = updated
            store.savePairedPcs(updated)
            store.clearPcData(pcId)
            if (wasActive) {
                val next = updated.firstOrNull()
                _activePc.value = next
                store.saveActivePcId(next?.id)
                resetSessionData()
                loadModesForPc(next?.id ?: "default")
            }
        }
    }

    fun addOrUpdateBluetoothPc(name: String, btAddress: String) {
        scope.launch {
            val existing = _pairedPcs.value.firstOrNull {
                it.btAddress.equals(btAddress, ignoreCase = true) ||
                    it.name.equals(name, ignoreCase = true)
            }
            val pc = existing?.copy(btAddress = btAddress)
                ?: PairedPc(name = name.ifBlank { btAddress }, btAddress = btAddress)
            upsertAndConnectPc(pc)
        }
    }

    fun addManualWifiPc(
        name: String,
        host: String,
        port: Int,
        https: Boolean,
        fingerprint: String?
    ) {
        scope.launch {
            val cleanHost = host.trim()
            val pc = PairedPc(
                name = name.trim().ifBlank { cleanHost },
                wifiHost = cleanHost,
                wifiHosts = listOf(cleanHost),
                wifiPort = port.coerceIn(1, 65535),
                wifiHttps = https,
                certFingerprint = fingerprint?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            )
            upsertAndConnectPc(pc)
        }
    }

    fun cancelQrPairing() {
        pairingJob?.cancel()
        pairingJob = null
        _pairingStatus.value = PairingStatus()
    }

    /**
     * Wi-Fi QR Pairing per PROTOCOL.md "Pairing over Wi-Fi":
     * Try each IP of h first (2s timeout each), then ws(s)://NAME.local:PORT/ws.
     * Shows the 6-digit code while connecting, sends "pair": CODE in hello,
     * awaits auth: approved + token, persists PC and switches to it.
     */
    fun startQrPairing(payload: QrPairPayload, onSuccess: () -> Unit = {}) {
        pairingJob?.cancel()
        pairingJob = scope.launch {
            // The usual connection stops while pairing: still trying with an old access code (the phone was
            // removed on the PC, or is being paired again), it would make the PC ask to approve it again.
            // If the pairing doesn't complete, it starts again.
            val resume = userWantsConnected && _activePc.value != null
            disconnectInternal(clearUserWant = false)
            val resumeIfNeeded = { if (resume) connectToActivePc() }
            _pairingStatus.value = PairingStatus(
                active = true,
                code = payload.code,
                statusText = "Connecting…"
            )
            val candidates = payload.candidateWebSocketUrls()
            val link = WifiWebSocketLink(
                candidateUrls = candidates,
                https = payload.https,
                certFingerprint = payload.fingerprint,
                allowedHostnames = payload.allowedHostnames(),
                connectTimeoutMs = 2000L,
                attemptTimeoutMs = (candidates.size * 2200L).coerceAtLeast(4000L)
            )
            var approved = false
            var receivedToken: String? = null
            var receivedHostName: String? = null
            try {
                link.connect()
                val lang = StringsCatalog.resolveLangCode(_settings.value.languageOverride)
                link.send(
                    ProtocolCodec.encodeHello(
                        appVersion = APP_VERSION,
                        deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                        deviceId = deviceId,
                        lang = lang,
                        pairCode = payload.code
                    )
                )
                withTimeout(25_000L) {
                    link.incoming.takeWhile { !approved }.collect { raw ->
                        when (val msg = ProtocolCodec.parseIncoming(raw)) {
                            is IncomingMessage.Auth -> {
                                when (msg.state) {
                                    "approved" -> {
                                        receivedToken = msg.token
                                        approved = true
                                    }
                                    "denied" -> {
                                        throw IllegalStateException(msg.msg.ifBlank { "Refused by PC" })
                                    }
                                    else -> {
                                        _pairingStatus.value = _pairingStatus.value.copy(
                                            statusText = msg.msg.ifBlank { "Check the code on your PC" }
                                        )
                                    }
                                }
                            }
                            is IncomingMessage.Hello -> {
                                if (msg.info.host.isNotBlank()) receivedHostName = msg.info.host
                            }
                            else -> Unit
                        }
                    }
                }
            } catch (e: CancellationException) {
                link.close()
                _pairingStatus.value = PairingStatus()
                resumeIfNeeded()
                return@launch
            } catch (e: Throwable) {
                link.close()
                _pairingStatus.value = PairingStatus(
                    active = true,
                    code = payload.code,
                    error = e.message ?: "Connection failed"
                )
                resumeIfNeeded()
                return@launch
            }

            val connectedHost = link.connectedHost ?: payload.hosts.firstOrNull()
                ?: payload.mdnsName?.let { "$it.local" }
            try {
                link.send(ProtocolCodec.encodeBye())
            } catch (_: Exception) {
            }
            link.close()

            if (!approved) {
                _pairingStatus.value = PairingStatus(
                    active = true,
                    code = payload.code,
                    error = "Pairing did not complete"
                )
                resumeIfNeeded()
                return@launch
            }

            val allHosts = buildList {
                if (!payload.mdnsName.isNullOrBlank()) {
                    val m = if (payload.mdnsName.endsWith(".local", true)) payload.mdnsName else "${payload.mdnsName}.local"
                    add(m)
                }
                addAll(payload.hosts)
            }.distinct()

            val pcName = receivedHostName ?: payload.mdnsName ?: connectedHost ?: "Windows PC"
            val existing = _pairedPcs.value.firstOrNull {
                it.name.equals(pcName, true) ||
                    (connectedHost != null && it.wifiHost.equals(connectedHost, true))
            }
            val pc = (existing ?: PairedPc(name = pcName)).copy(
                name = pcName,
                wifiHost = connectedHost,
                wifiHosts = allHosts,
                wifiPort = payload.port,
                wifiHttps = payload.https,
                certFingerprint = payload.fingerprint,
                token = receivedToken ?: existing?.token
            )

            _pairingStatus.value = PairingStatus()
            upsertAndConnectPc(pc)
            withContext(Dispatchers.Main) { onSuccess() }
        }
    }

    private suspend fun upsertAndConnectPc(pc: PairedPc) {
        val list = _pairedPcs.value.toMutableList()
        val idx = list.indexOfFirst { it.id == pc.id }
        if (idx >= 0) list[idx] = pc else list.add(pc)
        _pairedPcs.value = list
        store.savePairedPcs(list)
        _activePc.value = pc
        store.saveActivePcId(pc.id)
        loadModesForPc(pc.id)
        connectToActivePc()
    }

    // --- Connection Lifecycle ---

    fun connectToActivePc() {
        val pc = _activePc.value ?: return
        userWantsConnected = true
        backoff.reset()
        _authState.value = AuthState.Idle
        if (_connectionState.value == ConnectionState.DISCONNECTED) {
            _connectionState.value = ConnectionState.CONNECTING
        }
        _reconnectSessionNonce.value = _reconnectSessionNonce.value + 1L
        MonitorService.start(appContext)
        startConnectionLoop(pc.id)
    }

    fun disconnect() {
        scope.launch {
            disconnectInternal(clearUserWant = true)
        }
    }

    fun triggerImmediateReconnect() {
        if (!userWantsConnected) return
        if (_authState.value is AuthState.Denied) return
        if (_connectionState.value == ConnectionState.CONNECTED) return
        reconnectWakeSignal.tryEmit(Unit)
    }

    private suspend fun disconnectInternal(clearUserWant: Boolean) {
        if (clearUserWant) {
            userWantsConnected = false
            MonitorService.stop(appContext)
        }
        connectionLoopJob?.cancel()
        connectionLoopJob = null
        try {
            (sessionLink ?: currentLink)?.send(ProtocolCodec.encodeBye())
        } catch (_: Exception) {
        }
        sessionLink?.close()
        currentLink?.close()
        currentLink = null
        sessionLink = null
        _connectionState.value = ConnectionState.DISCONNECTED
        _activeTransport.value = TransportKind.NONE
        _diagnostics.value = LinkDiagnostics()
    }

    private fun startConnectionLoop(targetPcId: String) {
        connectionLoopJob?.cancel()
        connectionLoopJob = scope.launch {
            var preferAlternate = false
            var hadLiveConnection = false

            while (isActive && userWantsConnected) {
                val pc = _pairedPcs.value.firstOrNull { it.id == targetPcId }
                    ?: _activePc.value
                    ?: break

                val hasBoth = pc.hasWifi && pc.hasBluetooth
                val chosenTransport = chooseNextTransport(pc, preferAlternate = preferAlternate)
                if (chosenTransport == TransportKind.NONE) {
                    _connectionState.value = ConnectionState.DISCONNECTED
                    break
                }

                _connectionState.value = if (backoff.currentAttempt() == 0 && !hadLiveConnection) {
                    ConnectionState.CONNECTING
                } else {
                    ConnectionState.RECONNECTING
                }
                _activeTransport.value = chosenTransport
                lastTransportAttempted = chosenTransport

                val link = createLink(pc, chosenTransport)
                if (link == null) {
                    delay(1_000L)
                    continue
                }
                currentLink = link

                val attemptTimeoutMs = attemptTimeoutFor(pc, chosenTransport)
                var wasDenied = false
                try {
                    val connected = withTimeoutOrNull(attemptTimeoutMs) {
                        link.connect()
                        true
                    } ?: false
                    if (!connected) {
                        link.close()
                        throw IOException("Connection attempt timed out after ${attemptTimeoutMs}ms")
                    }

                    // Socket is open, but do NOT mark CONNECTED yet:
                    // Connected means the PC answered hello and something arrived in the last 3 s.
                    lastReceiveMs.set(System.currentTimeMillis())

                    val result = runSession(link, pc)
                    wasDenied = result.denied
                    if (result.becameLive) {
                        hadLiveConnection = true
                    }
                } catch (_: CancellationException) {
                    link.close()
                    break
                } catch (_: Throwable) {
                    // Connection failed or dropped
                } finally {
                    link.close()
                    if (currentLink === link) currentLink = null
                }

                if (wasDenied || !userWantsConnected || !isActive) {
                    _connectionState.value = ConnectionState.DISCONNECTED
                    _activeTransport.value = TransportKind.NONE
                    if (wasDenied) {
                        userWantsConnected = false
                        MonitorService.stop(appContext)
                    }
                    break
                }

                _connectionState.value = ConnectionState.RECONNECTING
                val delayMs = backoff.nextDelayMs(
                    foreground = isForegroundActive,
                    hasAlternateTransport = hasBoth
                )
                preferAlternate = hasBoth
                if (delayMs > 0L) {
                    withTimeoutOrNull(delayMs) {
                        reconnectWakeSignal.first()
                    }
                }
            }
        }
    }

    private fun chooseNextTransport(pc: PairedPc, preferAlternate: Boolean): TransportKind {
        if (preferAlternate) {
            if (lastTransportAttempted == TransportKind.WIFI && pc.hasBluetooth) return TransportKind.BLUETOOTH
            if (lastTransportAttempted == TransportKind.BLUETOOTH && pc.hasWifi) return TransportKind.WIFI
        }
        val onWifi = isPhoneOnWifi()
        return when {
            pc.hasWifi && onWifi -> TransportKind.WIFI
            pc.hasBluetooth -> TransportKind.BLUETOOTH
            pc.hasWifi -> TransportKind.WIFI
            else -> TransportKind.NONE
        }
    }

    private fun isPhoneOnWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun attemptTimeoutFor(pc: PairedPc, kind: TransportKind): Long = when (kind) {
        TransportKind.WIFI -> {
            val candidateCount = (listOfNotNull(pc.wifiHost) + pc.wifiHosts).distinct().size.coerceAtLeast(1)
            (candidateCount * 2_200L).coerceIn(CONNECT_ATTEMPT_TIMEOUT_MS, MAX_WIFI_ATTEMPT_TIMEOUT_MS)
        }
        else -> CONNECT_ATTEMPT_TIMEOUT_MS
    }

    private fun createLink(pc: PairedPc, kind: TransportKind): Link? = when (kind) {
        TransportKind.WIFI -> {
            val scheme = if (pc.wifiHttps) "wss" else "ws"
            val hosts = (listOfNotNull(pc.wifiHost) + pc.wifiHosts).distinct()
            val urls = hosts.map { h ->
                val formatted = if (h.contains(":") && !h.startsWith("[")) "[$h]" else h
                h to "$scheme://$formatted:${pc.wifiPort}/ws"
            }
            WifiWebSocketLink(
                candidateUrls = urls,
                https = pc.wifiHttps,
                certFingerprint = pc.certFingerprint,
                allowedHostnames = hosts.toSet(),
                connectTimeoutMs = 2000L,
                attemptTimeoutMs = attemptTimeoutFor(pc, kind)
            )
        }
        TransportKind.BLUETOOTH -> {
            val addr = pc.btAddress ?: return null
            BluetoothRfcommLink(
                context = appContext,
                btAddress = addr,
                connectTimeoutMs = CONNECT_ATTEMPT_TIMEOUT_MS
            )
        }
        TransportKind.NONE -> null
    }

    /**
     * Runs a single session.
     * - Foreground: ping every 1 s, dead-link close after 3 s of silence.
     * - Background / screen off: ping every 2 s, dead-link close after 15 s of silence.
     * - Only marks CONNECTED once the PC has answered hello (auth reply or data) and
     *   something arrived within the last 3 s.
     */
    private suspend fun runSession(link: Link, pc: PairedPc): SessionResult = try { sessionLink = link; runSessionOn(link, pc) }
        finally { if (sessionLink === link) sessionLink = null }

    private suspend fun runSessionOn(link: Link, pc: PairedPc): SessionResult = coroutineScope {
        var denied = false
        var receivedHelloReply = false

        val lang = StringsCatalog.resolveLangCode(_settings.value.languageOverride)
        val helloJson = ProtocolCodec.encodeHello(
            appVersion = APP_VERSION,
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            deviceId = deviceId,
            lang = lang,
            token = pc.token
        )
        if (!link.send(helloJson)) return@coroutineScope SessionResult(denied = false, becameLive = false)

        lastReceiveMs.set(System.currentTimeMillis())

        // Adaptive heartbeat & dead-link watchdog (1s/3s foreground, 2s/15s background/screen-off)
        val heartbeatJob = launch {
            var lastPingSentMs = System.currentTimeMillis()
            while (isActive) {
                delay(HEARTBEAT_TICK_MS)
                val fg = isForegroundActive
                val now = System.currentTimeMillis()
                val silentMs = now - lastReceiveMs.get()
                val deadTimeoutMs = if (fg) FG_DEAD_LINK_TIMEOUT_MS else BG_DEAD_LINK_TIMEOUT_MS
                val pingIntervalMs = if (fg) FG_PING_INTERVAL_MS else BG_PING_INTERVAL_MS

                if (silentMs >= deadTimeoutMs) {
                    link.close()
                    break
                }
                if (receivedHelloReply && !denied && silentMs > FG_DEAD_LINK_TIMEOUT_MS) {
                    if (_connectionState.value == ConnectionState.CONNECTED) {
                        _connectionState.value = ConnectionState.RECONNECTING
                    }
                }
                if (now - lastPingSentMs >= pingIntervalMs) {
                    lastPingSentMs = now
                    val ping = ProtocolCodec.encodePing(
                        c = now,
                        rtt = _diagnostics.value.rttMs
                    )
                    if (!link.send(ping)) {
                        link.close()
                        break
                    }
                }
            }
        }

        fun markLive(now: Long) {
            if (denied) return
            if (!receivedHelloReply) {
                receivedHelloReply = true
                backoff.reset()
                _diagnostics.value = LinkDiagnostics(connectedSinceMs = now)
            }
            if (_connectionState.value != ConnectionState.CONNECTED) {
                _connectionState.value = ConnectionState.CONNECTED
            }
        }

        try {
            link.incoming.collect { raw ->
                val now = System.currentTimeMillis()
                lastReceiveMs.set(now)
                recordIncomingBytes(now, raw.length)

                val msg = ProtocolCodec.parseIncoming(raw) ?: return@collect
                when (msg) {
                    is IncomingMessage.Auth -> {
                        when (msg.state) {
                            "pending" -> {
                                _authState.value = AuthState.Pending(msg.msg)
                                markLive(now)
                            }
                            "denied" -> {
                                _authState.value = AuthState.Denied(msg.msg)
                                _connectionState.value = ConnectionState.DISCONNECTED
                                denied = true
                                link.close()
                            }
                            "approved" -> {
                                _authState.value = AuthState.Approved
                                markLive(now)
                                if (!msg.token.isNullOrBlank()) {
                                    updateActivePc { it.copy(token = msg.token) }
                                }
                                onSessionApproved(link)
                            }
                        }
                    }
                    is IncomingMessage.Hello -> {
                        markLive(now)
                        _pcHello.value = msg.info
                        _compatibilityWarning.value = ProtocolCodec.checkCompatibility(msg.info, APP_VERSION)
                        if (msg.info.host.isNotBlank()) {
                            updateActivePc { it.copy(name = msg.info.host) }
                        }
                    }
                    is IncomingMessage.Catalog -> {
                        markLive(now)
                        _catalog.value = msg.sensors
                        ensureDefaultModesFromCatalog()
                        // Catalog can add/remove USB volumes; resubscribe to include newly present vol.*.load
                        resubscribeActiveMode()
                    }
                    is IncomingMessage.Actions -> {
                        markLive(now)
                        _actions.value = msg.list
                        resubscribeActiveMode()
                    }
                    is IncomingMessage.Profile -> {
                        markLive(now)
                        _profile.value = if (msg.profile.id == null) null else msg.profile
                        resubscribeActiveMode()
                    }
                    is IncomingMessage.Subscribed -> {
                        markLive(now)
                        frameDecoder.onSubscribed(msg.ids)
                        currentSubscribedIds = msg.ids
                        _diagnostics.value = _diagnostics.value.copy(subscribedCount = msg.ids.size)
                        val missingHistory = frameDecoder.idsWithoutHistory()
                        if (missingHistory.isNotEmpty()) {
                            link.send(ProtocolCodec.encodeHistoryRequest(missingHistory))
                        }
                    }
                    is IncomingMessage.Keyframe -> {
                        markLive(now)
                        recordFrameTime(now)
                        val res = frameDecoder.decodeKeyframe(msg.n, msg.t, msg.v)
                        emitSensorUpdateThrottled(res.values, force = true)
                    }
                    is IncomingMessage.Delta -> {
                        markLive(now)
                        recordFrameTime(now)
                        val res = frameDecoder.decodeDelta(msg.n, msg.t, msg.c)
                        if (res.needsKey) {
                            link.send(ProtocolCodec.encodeKey())
                        }
                        emitSensorUpdateThrottled(res.values, force = false)
                    }
                    is IncomingMessage.LegacyData -> {
                        markLive(now)
                        recordFrameTime(now)
                        val res = frameDecoder.decodeLegacyV1(msg.t, msg.v)
                        emitSensorUpdateThrottled(res.values, force = false)
                    }
                    is IncomingMessage.Pong -> {
                        val rtt = (now - msg.c).coerceAtLeast(0L)
                        _diagnostics.value = _diagnostics.value.copy(rttMs = rtt)
                        if (receivedHelloReply && !denied && _connectionState.value != ConnectionState.CONNECTED) {
                            _connectionState.value = ConnectionState.CONNECTED
                        }
                    }
                    is IncomingMessage.ActionResult -> {
                        if (receivedHelloReply) markLive(now)
                        if (!msg.ok) {
                            _snackbarEvents.tryEmit(
                                SnackbarMessage(
                                    text = msg.msg.ifBlank { "Action failed: ${msg.id}" },
                                    level = "crit"
                                )
                            )
                        }
                    }
                    is IncomingMessage.SetMode -> {
                        markLive(now)
                        if (_modes.value.any { it.id == msg.id }) {
                            setActiveMode(msg.id, notifyPc = true)
                        }
                    }
                    is IncomingMessage.Procs -> {
                        markLive(now)
                        _procs.value = msg.data
                    }
                    is IncomingMessage.Info -> {
                        markLive(now)
                        handleInfoMessage(msg.key, msg.data)
                    }
                    is IncomingMessage.Notify -> {
                        if (receivedHelloReply) markLive(now)
                        handleNotifyMessage(msg.event)
                    }
                    is IncomingMessage.Media -> {
                        markLive(now)
                        withContext(Dispatchers.IO) { handleMediaPiece(msg) }
                    }
                    is IncomingMessage.Ask -> {
                        if (receivedHelloReply) markLive(now)
                        handleAskMessage(msg.prompt)
                    }
                    is IncomingMessage.AskDone -> {
                        if (receivedHelloReply) markLive(now)
                        handleAskDone(msg.id)
                    }
                    is IncomingMessage.History -> {
                        markLive(now)
                        frameDecoder.prependHistory(msg.series, now)
                        _sensorHistories.value = frameDecoder.historySnapshot()
                    }
                    is IncomingMessage.Layouts -> {
                        markLive(now)
                        _sharedLayouts.value = msg.list
                    }
                    is IncomingMessage.LayoutData -> {
                        markLive(now)
                        val linkedId = _activePc.value?.linkedLayoutId
                        if (linkedId == null || linkedId == msg.id) {
                            updateActivePc { it.copy(linkedLayoutId = msg.id, linkedLayoutName = msg.name) }
                            applyRemoteModes(msg.modes, keepActiveId = _activeModeId.value)
                        }
                    }
                    is IncomingMessage.LayoutSaved -> {
                        markLive(now)
                        updateActivePc { it.copy(linkedLayoutId = msg.id, linkedLayoutName = msg.name) }
                        link.send(ProtocolCodec.encodeLayoutsGet())
                    }
                    is IncomingMessage.DashGet -> {
                        markLive(now)
                        val freshScreen = lastGeometry?.let { rebuildScreenPayload(it) }?.also {
                            lastScreenPayload = it
                        } ?: lastScreenPayload
                        link.send(ProtocolCodec.encodeDash(_modes.value, _activeModeId.value, freshScreen))
                    }
                    is IncomingMessage.DashSet -> {
                        markLive(now)
                        applyRemoteModes(msg.modes, keepActiveId = msg.active ?: _activeModeId.value)
                        link.send(ProtocolCodec.encodeDashOk())
                    }
                    is IncomingMessage.View -> {
                        markLive(now)
                        val prevInterval = _activePc.value?.updateIntervalMs ?: 1000
                        updateActivePc { cur ->
                            val nextScroll = when {
                                msg.scroll == null -> cur.scrollMode
                                msg.scroll.equals("pages", ignoreCase = true) -> ScrollMode.PAGES
                                msg.scroll.equals("continuous", ignoreCase = true) -> ScrollMode.CONTINUOUS
                                else -> cur.scrollMode
                            }
                            val nextDir = when {
                                msg.dir == null -> cur.scrollDirection
                                msg.dir.equals("h", ignoreCase = true) -> ScrollDirection.HORIZONTAL
                                msg.dir.equals("v", ignoreCase = true) -> ScrollDirection.VERTICAL
                                else -> cur.scrollDirection
                            }
                            val nextTheme = when {
                                msg.theme == null -> cur.themeMode
                                msg.theme.equals("light", ignoreCase = true) -> ThemeMode.LIGHT
                                msg.theme.equals("dark", ignoreCase = true) -> ThemeMode.DARK
                                else -> cur.themeMode
                            }
                            val p = msg.grid?.portrait
                            val l = msg.grid?.landscape
                            cur.copy(
                                scrollMode = nextScroll,
                                scrollDirection = nextDir,
                                gridPortraitCols = (p?.cols ?: cur.gridPortraitCols).coerceIn(0, 10),
                                gridPortraitRows = (p?.rows ?: cur.gridPortraitRows).coerceIn(0, 10),
                                gridLandscapeCols = (l?.cols ?: cur.gridLandscapeCols).coerceIn(0, 10),
                                gridLandscapeRows = (l?.rows ?: cur.gridLandscapeRows).coerceIn(0, 10),
                                zoomPercent = (msg.zoom ?: cur.zoomPercent).coerceIn(80, 150),
                                updateIntervalMs = (msg.interval ?: cur.updateIntervalMs).coerceIn(250, 5000),
                                themeMode = nextTheme
                            )
                        }
                        val nextInterval = _activePc.value?.updateIntervalMs ?: 1000
                        if (nextInterval != prevInterval && _authState.value is AuthState.Approved) {
                            resubscribeActiveMode()
                        }
                        val updatedScreen = lastGeometry?.let { rebuildScreenPayload(it) }
                        if (updatedScreen != null) {
                            lastScreenPayload = updatedScreen
                            link.send(ProtocolCodec.encodeScreen(updatedScreen))
                        }
                    }
                    is IncomingMessage.Unknown -> Unit
                }
            }
        } finally {
            heartbeatJob.cancel()
        }
        SessionResult(denied = denied, becameLive = receivedHelloReply)
    }

    private suspend fun onSessionApproved(link: Link) {
        // Send modes, fresh screen metrics, subscribe, and reload followed layout if any
        link.send(ProtocolCodec.encodeModes(_modes.value, _activeModeId.value))
        val freshScreen = lastGeometry?.let { rebuildScreenPayload(it) }?.also {
            lastScreenPayload = it
        } ?: lastScreenPayload
        freshScreen?.let { link.send(ProtocolCodec.encodeScreen(it)) }
        resubscribeActiveMode()

        val linkedLayoutId = _activePc.value?.linkedLayoutId
        if (!linkedLayoutId.isNullOrBlank()) {
            link.send(ProtocolCodec.encodeLayoutLoad(linkedLayoutId))
        }
    }

    private fun handleInfoMessage(key: String, data: kotlinx.serialization.json.JsonObject?) {
        when (key) {
            "media" -> _mediaInfo.value = data?.let { ProtocolCodec.parseMediaInfo(it) }
            "weather" -> _weatherInfo.value = data?.let { ProtocolCodec.parseWeatherInfo(it) }
            "calendar" -> _calendarInfo.value = data?.let { ProtocolCodec.parseCalendarInfo(it) }
            "ai" -> _aiInfo.value = data?.let { ProtocolCodec.parseAiInfo(it) }
            "game" -> _gameInfo.value = data?.let { ProtocolCodec.parseGameInfo(it) }
            "clip" -> _clipInfo.value = data?.let { ProtocolCodec.parseClipInfo(it) }
            "recent" -> _recentInfo.value = data?.let { ProtocolCodec.parseRecentInfo(it) }
            "queue" -> _queueInfo.value = data?.let { ProtocolCodec.parseQueueInfo(it) }
            "desktops" -> _desktopsInfo.value = data?.let { ProtocolCodec.parseDesktopsInfo(it) }
            "football" -> _footballInfo.value = data?.let { ProtocolCodec.parseFootballInfo(it) }
            "mixer" -> _mixerInfo.value = data?.let { ProtocolCodec.parseMixerInfo(it) }
            "obs" -> _obsInfo.value = data?.let { ProtocolCodec.parseObsInfo(it) }
            "ha" -> _haInfo.value = data?.let { ProtocolCodec.parseHaInfo(it) }
            "dev" -> _devInfo.value = data?.let { ProtocolCodec.parseDevInfo(it) }
            "notes" -> _notesInfo.value = data?.let { ProtocolCodec.parseNotesInfo(it) }
            "feed" -> _feedInfo.value = data?.let { ProtocolCodec.parseFeedInfo(it) }
            "ticker" -> _tickerInfo.value = data?.let { ProtocolCodec.parseTickerInfo(it) }
            else -> Unit // PROTOCOL.md: Show an unknown key as nothing
        }
    }

    private fun handleNotifyMessage(event: NotifyEvent) {
        val text = if (event.title.isNotBlank() && event.text.isNotBlank()) {
            "${event.title}: ${event.text}"
        } else {
            event.title.ifBlank { event.text }
        }
        _snackbarEvents.tryEmit(SnackbarMessage(text = text, level = event.level))

        val level = event.level.lowercase()
        if (level == "warn" || level == "crit") {
            NotificationHelper.vibrateAlert(appContext, strong = level == "crit")
        }
        if (_settings.value.pcNotifications) {
            NotificationHelper.showPcNotify(appContext, event)
        }
    }

    private fun handleAskMessage(prompt: AskPrompt) {
        val list = _activeAsks.value.filterNot { it.id == prompt.id } + prompt
        _activeAsks.value = list
        if (!isAppInForeground) {
            val strings = StringsCatalog.forLang(_settings.value.languageOverride)
            NotificationHelper.showAskNotification(appContext, prompt, fallbackTitle = strings.pcPromptTitle)
        }
        NotificationHelper.vibrateAlert(appContext, strong = false)
    }

    private fun handleAskDone(id: String) {
        _activeAsks.value = _activeAsks.value.filterNot { it.id == id }
        NotificationHelper.cancelAskNotification(appContext, id)
    }

    fun answerAsk(askId: String, optionId: String) {
        _activeAsks.value = _activeAsks.value.filterNot { it.id == askId }
        NotificationHelper.cancelAskNotification(appContext, askId)
        scope.launch {
            sendJson(ProtocolCodec.encodeAnswer(askId, optionId))
        }
    }

    // --- Subscriptions ---

    private fun collectRequiredSensorsForMode(mode: DashboardMode?): Pair<List<String>, Boolean> {
        val ids = linkedSetOf<String>()
        var needsProcs = false
        val catalogList = _catalog.value
        val actionsMap = _actions.value.associateBy { it.id }

        fun inspectWidget(w: WidgetConfig) {
            ids.addAll(w.sensors)
            w.actions.forEach { actId ->
                actionsMap[actId]?.state?.let { ids.add(it) }
            }
            when (w.type) {
                WidgetType.HARDWARE -> {
                    val hw = DefaultModes.resolveHardwareSensors(catalogList)
                    ids += "cpu.load"
                    ids += "ram.load"
                    ids += "ram.used"
                    hw.cpuLoad?.let { ids += it }
                    hw.cpuTemp?.let { ids += it }
                    hw.gpuLoad?.let { ids += it }
                    hw.gpuTemp?.let { ids += it }
                    hw.ramLoad?.let { ids += it }
                }
                WidgetType.NETWORK -> {
                    ids += "ping.internet"
                    catalogList.filter {
                        it.id.startsWith("net.") && (it.id.endsWith(".down") || it.id.endsWith(".up"))
                    }.forEach { ids += it.id }
                }
                WidgetType.STORAGE -> {
                    catalogList.filter { it.id.startsWith("vol.") }.forEach { ids += it.id }
                }
                WidgetType.PROCESSES -> {
                    needsProcs = true
                }
                WidgetType.MEDIA -> {
                    ids += "audio.volume"
                    ids += "audio.mute"
                }
                WidgetType.FPS -> {
                    ids += "fps.fps"
                    ids += "fps.low1"
                    ids += "fps.frametime"
                }
                WidgetType.BATTERIES -> {
                    ids += "bat.level"
                    ids += "bat.plugged"
                    ids += "bat.time"
                    catalogList.filter { it.id.startsWith("bt.") && it.id.endsWith(".battery") }.forEach { ids += it.id }
                }
                WidgetType.PRIVACY -> {
                    ids += "privacy.camera"
                    ids += "privacy.mic"
                    ids += "audio.mic_mute"
                    ids += "session.locked"
                }
                else -> Unit
            }
        }

        mode?.widgets?.forEach { inspectWidget(it) }
        _profile.value?.actions?.forEach { actId ->
            actionsMap[actId]?.state?.let { ids += it }
        }
        return ids.toList() to needsProcs
    }

    private fun resubscribeActiveMode() {
        if (_authState.value !is AuthState.Approved) return
        val activeMode = _modes.value.firstOrNull { it.id == _activeModeId.value } ?: _modes.value.firstOrNull()
        val (ids, needsProcs) = collectRequiredSensorsForMode(activeMode)
        currentProcsSubscribed = needsProcs
        scope.launch {
            sendJson(
                ProtocolCodec.encodeSubscribe(
                    ids = ids,
                    intervalMs = _activePc.value?.updateIntervalMs ?: 1000,
                    procs = needsProcs
                )
            )
        }
    }

    // --- Actions ---

    fun runAction(actionId: String, value: Double? = null, isSliderDrag: Boolean = false) {
        // PROTOCOL.md: Never send anything that is not in the actions list.
        val valid = _actions.value.any { it.id == actionId }
        if (!valid) return

        if (isSliderDrag) {
            val now = System.currentTimeMillis()
            if (now - lastSliderSendMs.get() < 120L) return
            lastSliderSendMs.set(now)
        }
        val req = reqSeq.getAndIncrement()
        scope.launch {
            sendJson(ProtocolCodec.encodeAction(actionId, value, req))
        }
    }

    /** widget-specific requests to the PC (clipboard, recent items, mixer, OBS, HA, notes, allowlisted URL/path) */
    fun pcRequest(id: String, value: String) {
        val allowed = setOf(
            "pc.open_recent", "pc.clip_set", "pc.mixer_vol", "pc.mixer_mute",
            "pc.obs_cmd", "pc.ha_toggle", "pc.ha_set", "pc.notes_save",
            "pc.open_url", "pc.open_path"
        )
        if (id !in allowed) return
        val req = reqSeq.getAndIncrement()
        scope.launch { sendJson(ProtocolCodec.encodePcRequest(id, value.take(20000), req)) }
    }

    /** a TIMER's state changed on this device (start, pause, reset, minutes): kept with the mode */
    fun updateTimer(widgetId: String, tmr: TimerConfig) {
        updateActiveModeWidgets { list -> list.map { if (it.id == widgetId) it.copy(tmr = tmr) else it } }
    }

    /** a countdown reached zero: the window with Confirm and a notification, once for that run */
    fun timerDone(widgetId: String) {
        val now = System.currentTimeMillis()
        val w = _modes.value.flatMap { it.widgets }.firstOrNull { it.id == widgetId && it.type == WidgetType.TIMER } ?: return
        val t = w.tmr ?: return
        val end = t.run?.end ?: return
        if (end > now + 500) return
        val key = "tmr|${w.id}|$end"
        // (stopped at zero, in every mode that has it)
        persistModes(_modes.value.map { mode -> mode.copy(widgets = mode.widgets.map { x -> if (x.id == widgetId) x.copy(tmr = t.copy(run = TimerRun(left = 0.0))) else x }) },
            _activeModeId.value, syncLayout = true)
        if (reminderPrefs.contains(key)) return
        reminderPrefs.edit().putLong(key, now).apply()
        val strings = StringsCatalog.forLang(_settings.value.languageOverride)
        val title = w.title?.takeIf { it.isNotBlank() } ?: strings.wtTimer
        val text = strings.tmrDone.replace("{n}", "${t.min}")
        NotificationHelper.showReminder(appContext, title, text, key.hashCode())
        _reminderAlerts.value = _reminderAlerts.value + ReminderAlert(key, title, text, "", true, "", false)
    }

    // --- Screen metrics (PROTOCOL.md section 13) ---

    private fun rebuildScreenPayload(geom: MeasuredGridGeometry): ScreenMetricsPayload {
        val s = _settings.value
        val pc = _activePc.value
        val scrollMode = pc?.scrollMode ?: ScrollMode.CONTINUOUS
        val scrollDir = pc?.scrollDirection ?: ScrollDirection.VERTICAL
        val activeWidgets = _modes.value.firstOrNull { it.id == _activeModeId.value }?.widgets.orEmpty()
        return GridPacker.buildScreenPayload(
            widgets = activeWidgets,
            gridWidthDp = geom.gridWidthDp,
            gridHeightDp = geom.gridHeightDp,
            fixedColumns = pc?.columnsFor(geom.isLandscape) ?: 0,
            fitToScreen = s.fitToScreen,
            dpr = geom.dpr,
            scrollModeWire = scrollMode.wireName,
            scrollDirWire = scrollDir.wireName,
            fixedRows = pc?.rowsFor(geom.isLandscape) ?: 0,
            altFixedColumns = pc?.columnsFor(!geom.isLandscape) ?: 0,
            altFixedRows = pc?.rowsFor(!geom.isLandscape) ?: 0,
            isLandscape = geom.isLandscape,
            barHeightDp = 0f,
            zoom = pc?.zoomPercent ?: 100,
            interval = pc?.updateIntervalMs ?: 1000,
            theme = (pc?.themeMode ?: ThemeMode.DARK).wireName
        )
    }

    private fun refreshAndSendScreen(forceSend: Boolean) {
        val geom = lastGeometry ?: return
        val payload = rebuildScreenPayload(geom)
        if (!forceSend && payload == lastScreenPayload) return
        lastScreenPayload = payload
        if (_authState.value is AuthState.Approved) {
            scope.launch {
                sendJson(ProtocolCodec.encodeScreen(payload))
            }
        }
    }

    fun reportScreenMetrics(
        gridWidthDp: Float,
        gridHeightDp: Float,
        dpr: Float,
        isLandscape: Boolean,
        barHeightDp: Float = 0f
    ) {
        if (gridWidthDp <= 0f || gridHeightDp <= 0f) return
        val geom = MeasuredGridGeometry(
            gridWidthDp = gridWidthDp,
            gridHeightDp = gridHeightDp,
            dpr = dpr,
            isLandscape = isLandscape,
            barHeightDp = 0f
        )
        lastGeometry = geom
        if (isLandscape) lastLandscapeGeometry = geom else lastPortraitGeometry = geom
        refreshAndSendScreen(forceSend = false)
    }

    /**
     * Called from the root Activity whenever Android Configuration orientation or window size changes,
     * so rotations send `screen` immediately even while Settings or Connections is open.
     */
    fun onConfigurationOrientationChanged(
        isLandscape: Boolean,
        screenWidthDp: Int,
        screenHeightDp: Int,
        dpr: Float
    ) {
        val current = lastGeometry
        if (current != null && current.isLandscape == isLandscape) return

        val savedForOrientation = if (isLandscape) lastLandscapeGeometry else lastPortraitGeometry
        val nextGeom = if (savedForOrientation != null) {
            savedForOrientation.copy(
                dpr = dpr,
                barHeightDp = 0f
            )
        } else {
            val estW = (screenWidthDp - GridPacker.DEFAULT_GAP_DP * 2).toFloat().coerceAtLeast(160f)
            val estH = (screenHeightDp - 10).toFloat().coerceAtLeast(160f)
            MeasuredGridGeometry(
                gridWidthDp = estW,
                gridHeightDp = estH,
                dpr = dpr,
                isLandscape = isLandscape,
                barHeightDp = 0f
            )
        }
        lastGeometry = nextGeom
        refreshAndSendScreen(forceSend = true)
    }

    // --- Modes & Widgets CRUD ---

    private suspend fun loadModesForPc(pcId: String) {
        val saved = store.loadModes(pcId)
        val strings = StringsCatalog.forLang(_settings.value.languageOverride)
        val resolved = saved.ifEmpty {
            DefaultModes.buildDefaultModes(
                catalog = _catalog.value,
                actions = _actions.value,
                generalName = strings.modeGeneral,
                gamingName = strings.modeGaming,
                controlName = strings.modeControl
            )
        }
        _modes.value = resolved
        val savedActive = store.loadActiveModeId(pcId)
        _activeModeId.value = resolved.firstOrNull { it.id == savedActive }?.id ?: resolved.firstOrNull()?.id
    }

    private fun ensureDefaultModesFromCatalog() {
        val pcId = _activePc.value?.id ?: return
        scope.launch {
            val saved = store.loadModes(pcId)
            if (saved.isEmpty()) {
                val strings = StringsCatalog.forLang(_settings.value.languageOverride)
                val built = DefaultModes.buildDefaultModes(
                    catalog = _catalog.value,
                    actions = _actions.value,
                    generalName = strings.modeGeneral,
                    gamingName = strings.modeGaming,
                    controlName = strings.modeControl
                )
                persistModes(built, built.firstOrNull()?.id, syncLayout = false)
            }
        }
    }

    fun setActiveMode(modeId: String, notifyPc: Boolean = true) {
        if (_modes.value.none { it.id == modeId }) return
        _activeModeId.value = modeId
        val pcId = _activePc.value?.id ?: "default"
        refreshAndSendScreen(forceSend = false)
        scope.launch {
            store.saveActiveModeId(pcId, modeId)
            if (notifyPc && _authState.value is AuthState.Approved) {
                sendJson(ProtocolCodec.encodeModes(_modes.value, modeId))
            }
            resubscribeActiveMode()
        }
    }

    fun switchModeByDelta(delta: Int) {
        val list = _modes.value
        if (list.size < 2) return
        val curIdx = list.indexOfFirst { it.id == _activeModeId.value }.coerceAtLeast(0)
        val nextIdx = (curIdx + delta + list.size) % list.size
        setActiveMode(list[nextIdx].id)
    }

    fun updateActiveModeWidgets(transform: (List<WidgetConfig>) -> List<WidgetConfig>) {
        val activeId = _activeModeId.value ?: return
        val updated = _modes.value.map { mode ->
            if (mode.id == activeId) mode.copy(widgets = transform(mode.widgets)) else mode
        }
        persistModes(updated, activeId, syncLayout = true)
    }

    fun exportModesJson(): String = ModeJsonCodec.encodeModes(_modes.value)

    private fun applyRemoteModes(modes: List<DashboardMode>, keepActiveId: String?) {
        if (modes.isEmpty()) return
        val nextActive = modes.firstOrNull { it.id == keepActiveId }?.id ?: modes.first().id
        persistModes(modes, nextActive, syncLayout = false)
    }

    private fun persistModes(modes: List<DashboardMode>, activeId: String?, syncLayout: Boolean) {
        _modes.value = modes
        _activeModeId.value = activeId
        val pcId = _activePc.value?.id ?: "default"
        refreshAndSendScreen(forceSend = false)
        scope.launch {
            store.saveModes(pcId, modes)
            store.saveActiveModeId(pcId, activeId)
            if (_authState.value is AuthState.Approved) {
                sendJson(ProtocolCodec.encodeModes(modes, activeId))
                resubscribeActiveMode()
            }
            if (syncLayout) {
                scheduleSharedLayoutSave()
            }
        }
    }

    // --- Shared Layouts on PC (PROTOCOL.md section 12) ---

    fun requestLayoutsList() {
        scope.launch { sendJson(ProtocolCodec.encodeLayoutsGet()) }
    }

    fun useSharedLayout(layoutId: String, layoutName: String) {
        scope.launch {
            updateActivePc { it.copy(linkedLayoutId = layoutId, linkedLayoutName = layoutName) }
            sendJson(ProtocolCodec.encodeLayoutLoad(layoutId))
        }
    }

    fun saveLayoutOnPc(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        scope.launch {
            sendJson(ProtocolCodec.encodeLayoutSave(id = null, name = clean, modes = _modes.value))
        }
    }

    fun stopFollowingLayout() {
        scope.launch {
            updateActivePc { it.copy(linkedLayoutId = null, linkedLayoutName = null) }
            sendJson(ProtocolCodec.encodeLayoutUnlink())
        }
    }

    fun deleteSharedLayout(layoutId: String) {
        scope.launch {
            if (_activePc.value?.linkedLayoutId == layoutId) {
                updateActivePc { it.copy(linkedLayoutId = null, linkedLayoutName = null) }
            }
            sendJson(ProtocolCodec.encodeLayoutDelete(layoutId))
        }
    }

    private fun scheduleSharedLayoutSave() {
        val pc = _activePc.value ?: return
        val layoutId = pc.linkedLayoutId ?: return
        val layoutName = pc.linkedLayoutName ?: "Layout"
        layoutSaveDebounceJob?.cancel()
        layoutSaveDebounceJob = scope.launch {
            delay(500L) // PROTOCOL.md section 12: wait ~0.5 s after last change
            if (_authState.value is AuthState.Approved) {
                sendJson(ProtocolCodec.encodeLayoutSave(layoutId, layoutName, _modes.value))
            }
        }
    }

    // --- Local Pomodoro Timer (survives app restarts) ---

    private fun restorePomodoroState(saved: PomodoroRuntimeState) {
        if (saved.running && saved.targetEpochMs > 0L) {
            val remaining = ((saved.targetEpochMs - System.currentTimeMillis()) / 1000L).toInt()
            if (remaining > 0) {
                val pomoWidget = _modes.value.asSequence()
                    .flatMap { it.widgets.asSequence() }
                    .firstOrNull { it.type == WidgetType.POMODORO }
                val workMin = pomoWidget?.effectiveWorkMin() ?: 25
                val breakMin = pomoWidget?.effectiveBreakMin() ?: 5
                _pomodoroState.value = saved.copy(remainingSec = remaining)
                startPomodoroTicker(workMin = workMin, breakMin = breakMin)
            } else {
                _pomodoroState.value = saved.copy(running = false, remainingSec = 0, targetEpochMs = 0L)
            }
        } else {
            _pomodoroState.value = saved
        }
    }

    fun togglePomodoro(workMin: Int, breakMin: Int) {
        val cur = _pomodoroState.value
        if (cur.running) {
            pomodoroTickerJob?.cancel()
            val paused = cur.copy(running = false, targetEpochMs = 0L)
            _pomodoroState.value = paused
            scope.launch { store.savePomodoroState(paused) }
        } else {
            val secs = if (cur.remainingSec > 0) cur.remainingSec else workMin * 60
            val started = cur.copy(
                running = true,
                remainingSec = secs,
                targetEpochMs = System.currentTimeMillis() + secs * 1000L
            )
            _pomodoroState.value = started
            scope.launch { store.savePomodoroState(started) }
            startPomodoroTicker(workMin, breakMin)
        }
    }

    fun resetPomodoro(workMin: Int) {
        pomodoroTickerJob?.cancel()
        val reset = PomodoroRuntimeState(
            running = false,
            isBreak = false,
            completedSessions = 0,
            remainingSec = workMin * 60,
            targetEpochMs = 0L
        )
        _pomodoroState.value = reset
        scope.launch { store.savePomodoroState(reset) }
    }

    fun skipPomodoro(workMin: Int, breakMin: Int) {
        pomodoroTickerJob?.cancel()
        val cur = _pomodoroState.value
        val nextBreak = !cur.isBreak
        val nextSessions = if (!cur.isBreak) cur.completedSessions + 1 else cur.completedSessions
        val isLongBreak = nextBreak && nextSessions > 0 && nextSessions % 4 == 0
        val nextMins = when {
            !nextBreak -> workMin
            isLongBreak -> breakMin * 3
            else -> breakMin
        }
        val next = PomodoroRuntimeState(
            running = false,
            isBreak = nextBreak,
            completedSessions = nextSessions,
            remainingSec = nextMins * 60,
            targetEpochMs = 0L
        )
        _pomodoroState.value = next
        scope.launch { store.savePomodoroState(next) }
    }

    private fun startPomodoroTicker(workMin: Int, breakMin: Int) {
        pomodoroTickerJob?.cancel()
        pomodoroTickerJob = scope.launch {
            while (isActive && _pomodoroState.value.running) {
                delay(1000L)
                val cur = _pomodoroState.value
                if (!cur.running) break
                val rem = ((cur.targetEpochMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                if (rem <= 0) {
                    val finishedFocus = !cur.isBreak
                    val strings = StringsCatalog.forLang(_settings.value.languageOverride)
                    NotificationHelper.showPomodoroDone(
                        appContext,
                        title = strings.wtPomodoro,
                        text = if (finishedFocus) "${strings.focus} ✓" else "${strings.shortBreak} ✓"
                    )
                    skipPomodoro(workMin, breakMin)
                    break
                } else {
                    _pomodoroState.value = cur.copy(remainingSec = rem)
                }
            }
        }
    }

    // --- Helpers ---

    private suspend fun sendJson(json: String): Boolean {
        val link = sessionLink ?: currentLink ?: return false
        return link.send(json)
    }

    private suspend fun updateActivePc(transform: (PairedPc) -> PairedPc) {
        val cur = _activePc.value ?: return
        val updated = transform(cur)
        _activePc.value = updated
        val list = _pairedPcs.value.map { if (it.id == updated.id) updated else it }
        _pairedPcs.value = list
        store.savePairedPcs(list)
    }

    private fun resetSessionData() {
        frameDecoder.clearAll()
        mediaParts.clear()
        _authState.value = AuthState.Idle
        _pcHello.value = null
        _compatibilityWarning.value = null
        _catalog.value = emptyList()
        _actions.value = emptyList()
        _profile.value = null
        _sensorValues.value = emptyMap()
        _sensorHistories.value = emptyMap()
        _procs.value = ProcsData()
        _mediaInfo.value = null
        _weatherInfo.value = null
        _calendarInfo.value = null
        _aiInfo.value = null
        _gameInfo.value = null
        _clipInfo.value = null
        _recentInfo.value = null
        _queueInfo.value = null
        _desktopsInfo.value = null
        _footballInfo.value = null
        _mixerInfo.value = null
        _obsInfo.value = null
        _haInfo.value = null
        _devInfo.value = null
        _notesInfo.value = null
        _feedInfo.value = null
        _tickerInfo.value = null
        _activeAsks.value = emptyList()
        _sharedLayouts.value = emptyList()
        _diagnostics.value = LinkDiagnostics()
    }

    private fun emitSensorUpdateThrottled(values: Map<String, Double?>, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUiEmitMs.get() < UI_THROTTLE_MS) return
        lastUiEmitMs.set(now)
        _sensorValues.value = values
        _sensorHistories.value = frameDecoder.historySnapshot()
    }

    private fun recordIncomingBytes(now: Long, bytes: Int) {
        synchronized(bytesWindow) {
            bytesWindow.addLast(now to bytes)
            val cutoff = now - 5000L
            while (bytesWindow.isNotEmpty() && bytesWindow.first().first < cutoff) {
                bytesWindow.removeFirst()
            }
            val total = bytesWindow.sumOf { it.second }
            _diagnostics.value = _diagnostics.value.copy(bytesPerSec = total / 5.0)
        }
    }

    private fun recordFrameTime(now: Long) {
        synchronized(frameTimesWindow) {
            frameTimesWindow.addLast(now)
            val cutoff = now - 5000L
            while (frameTimesWindow.isNotEmpty() && frameTimesWindow.first() < cutoff) {
                frameTimesWindow.removeFirst()
            }
            _diagnostics.value = _diagnostics.value.copy(framesPerSec = frameTimesWindow.size / 5.0)
        }
    }
}
