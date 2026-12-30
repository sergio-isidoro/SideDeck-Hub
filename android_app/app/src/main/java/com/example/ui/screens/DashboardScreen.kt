package com.example.ui.screens

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PcRepository
import com.example.i18n.LocalStrings
import com.example.layout.GridPacker
import com.example.layout.PlacedWidget
import com.example.model.*
import com.example.service.NotificationHelper
import com.example.ui.components.*
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentViolet
import com.example.ui.theme.LocalDashColors
import com.example.ui.theme.widgetColorAt
import com.example.ui.theme.WidgetPalette
import androidx.compose.runtime.SideEffect
import com.example.util.clampTo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    repository: PcRepository,
    onOpenSettings: () -> Unit,
    onOpenConnections: () -> Unit,
    reconnectCountdownSec: Int? = null
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val settings by repository.settings.collectAsStateWithLifecycle()
    val pairedPcs by repository.pairedPcs.collectAsStateWithLifecycle()
    val activePc by repository.activePc.collectAsStateWithLifecycle()
    val connState by repository.connectionState.collectAsStateWithLifecycle()
    val activeTransport by repository.activeTransport.collectAsStateWithLifecycle()
    val authState by repository.authState.collectAsStateWithLifecycle()
    val pcHello by repository.pcHello.collectAsStateWithLifecycle()
    val catalog by repository.catalog.collectAsStateWithLifecycle()
    val actions by repository.actions.collectAsStateWithLifecycle()
    val profile by repository.profile.collectAsStateWithLifecycle()
    val sensorValues by repository.sensorValues.collectAsStateWithLifecycle()
    val histories by repository.sensorHistories.collectAsStateWithLifecycle()
    val procs by repository.procs.collectAsStateWithLifecycle()
    val mediaInfo by repository.mediaInfo.collectAsStateWithLifecycle()
    val weatherInfo by repository.weatherInfo.collectAsStateWithLifecycle()
    val calendarInfo by repository.calendarInfo.collectAsStateWithLifecycle()
    val aiInfo by repository.aiInfo.collectAsStateWithLifecycle()
    val gameInfo by repository.gameInfo.collectAsStateWithLifecycle()
    val modes by repository.modes.collectAsStateWithLifecycle()
    val activeModeId by repository.activeModeId.collectAsStateWithLifecycle()
    val diagnostics by repository.diagnostics.collectAsStateWithLifecycle()
    val pomodoroState by repository.pomodoroState.collectAsStateWithLifecycle()
    val activeAsks by repository.activeAsks.collectAsStateWithLifecycle()
    val reminderAlerts by repository.reminderAlerts.collectAsStateWithLifecycle()
    val mediaReady by repository.mediaReady.collectAsStateWithLifecycle()
    val clipInfo by repository.clipInfo.collectAsStateWithLifecycle()
    val recentInfo by repository.recentInfo.collectAsStateWithLifecycle()
    val queueInfo by repository.queueInfo.collectAsStateWithLifecycle()
    val desktopsInfo by repository.desktopsInfo.collectAsStateWithLifecycle()
    val footballInfo by repository.footballInfo.collectAsStateWithLifecycle()
    val mixerInfo by repository.mixerInfo.collectAsStateWithLifecycle()
    val obsInfo by repository.obsInfo.collectAsStateWithLifecycle()
    val haInfo by repository.haInfo.collectAsStateWithLifecycle()
    val devInfo by repository.devInfo.collectAsStateWithLifecycle()
    val notesInfo by repository.notesInfo.collectAsStateWithLifecycle()
    val feedInfo by repository.feedInfo.collectAsStateWithLifecycle()
    val tickerInfo by repository.tickerInfo.collectAsStateWithLifecycle()

    val catalogMap = remember(catalog) { catalog.associateBy { it.id } }
    val actionsMap = remember(actions) { actions.associateBy { it.id } }

    val liveData = remember(
        catalog, catalogMap, actionsMap, sensorValues, histories, procs,
        mediaInfo, weatherInfo, calendarInfo, aiInfo, gameInfo, pcHello,
        diagnostics, pomodoroState, mediaReady, clipInfo, recentInfo, queueInfo, desktopsInfo, footballInfo,
        mixerInfo, obsInfo, haInfo, devInfo, notesInfo, feedInfo, tickerInfo
    ) {
        WidgetLiveData(
            catalog = catalog,
            catalogMap = catalogMap,
            actionsMap = actionsMap,
            sensorValues = sensorValues,
            histories = histories,
            procs = procs,
            mediaInfo = mediaInfo,
            weatherInfo = weatherInfo,
            calendarInfo = calendarInfo,
            aiInfo = aiInfo,
            gameInfo = gameInfo,
            pcHello = pcHello,
            diagnostics = diagnostics,
            pomodoroState = pomodoroState,
            mediaReady = mediaReady,
            clipInfo = clipInfo,
            recentInfo = recentInfo,
            queueInfo = queueInfo,
            desktopsInfo = desktopsInfo,
            footballInfo = footballInfo,
            mixerInfo = mixerInfo,
            obsInfo = obsInfo,
            haInfo = haInfo,
            devInfo = devInfo,
            notesInfo = notesInfo,
            feedInfo = feedInfo,
            tickerInfo = tickerInfo
        )
    }

    var showPcMenu by remember { mutableStateOf(false) }
    var pendingConfirmAction by remember { mutableStateOf<ActionItem?>(null) }

    // Floating top bar: hidden by default; revealed only by a 1 s press-and-hold,
    // auto-hides 5 s after last touch, and never shows during app notifications or confirmations
    var topBarVisible by remember { mutableStateOf(false) }
    var topBarInteractionTick by remember { mutableIntStateOf(0) }

    val suppressTopBar = pendingConfirmAction != null ||
        activeAsks.isNotEmpty() ||
        reminderAlerts.isNotEmpty() ||
        authState is AuthState.Pending ||
        authState is AuthState.Denied

    LaunchedEffect(suppressTopBar) {
        if (suppressTopBar) {
            topBarVisible = false
            showPcMenu = false
        }
    }

    LaunchedEffect(topBarVisible, showPcMenu, suppressTopBar, topBarInteractionTick) {
        if (suppressTopBar) {
            topBarVisible = false
        } else if (topBarVisible && !showPcMenu) {
            delay(5_000L)
            topBarVisible = false
        }
    }

    val revealTopBar: () -> Unit = {
        if (!suppressTopBar) {
            topBarVisible = true
            topBarInteractionTick++
        }
    }
    val touchTopBar: () -> Unit = {
        topBarInteractionTick++
    }
    val canRevealTopBar by rememberUpdatedState(!topBarVisible && !suppressTopBar)
    val onLongHoldReveal by rememberUpdatedState {
        if (settings.vibrateOnTouch) {
            NotificationHelper.vibrateClick(context)
        }
        revealTopBar()
    }

    // Check Android system "remove animations" setting
    val reduceMotion = remember(context) {
        try {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    val activeMode = modes.firstOrNull { it.id == activeModeId } ?: modes.firstOrNull()
    val widgets = activeMode?.widgets.orEmpty()
    // the custom colours: the active mode's, else any mode's (they are the same in every mode)
    val palette = (activeMode?.palette?.takeIf { p -> p.any { it != null } } ?: modes.firstOrNull { m -> m.palette.any { it != null } }?.palette).orEmpty()
    SideEffect { WidgetPalette.set(palette) }
    val textScale = ((activePc?.zoomPercent ?: 100) / 100f).coerceIn(0.8f, 1.5f)
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val triggerAction: (String, Double?, Boolean) -> Unit = remember(actionsMap, settings.vibrateOnTouch) {
        { actionId, value, isDrag ->
            val act = actionsMap[actionId]
            if (act != null) {
                if (!isDrag && settings.vibrateOnTouch) {
                    NotificationHelper.vibrateClick(context)
                }
                if (act.confirm && !isDrag) {
                    pendingConfirmAction = act
                } else {
                    repository.runAction(actionId, value, isSliderDrag = isDrag)
                }
            }
        }
    }

    val isReconnectingFrozen = activePc != null &&
        connState != ConnectionState.CONNECTED &&
        authState !is AuthState.Pending &&
        authState !is AuthState.Denied

    val callbacks = remember(triggerAction, activeMode?.id, isReconnectingFrozen) {
        WidgetCallbacks(
            enabled = !isReconnectingFrozen,
            onRunAction = triggerAction,
            onTogglePomodoro = { w, b -> repository.togglePomodoro(w, b) },
            onResetPomodoro = { w -> repository.resetPomodoro(w) },
            onSkipPomodoro = { w, b -> repository.skipPomodoro(w, b) },
            onUpdateChecklist = { widgetId, items ->
                repository.updateActiveModeWidgets { list ->
                    list.map { if (it.id == widgetId) it.copy(items = items) else it }
                }
            },
            onNeedMedia = { ids -> repository.requestMedia(ids) },
            onUpdateReminders = { widgetId, rems ->
                repository.updateActiveModeWidgets { list -> list.map { if (it.id == widgetId) it.copy(rems = rems) else it } }
            },
            mediaFile = { id -> repository.mediaFile(id) },
            onPcRequest = { id, value, label ->
                repository.pcRequest(id, value)
                if (id == "pc.open_recent" && label.isNotBlank())
                    android.widget.Toast.makeText(context.applicationContext, strings.rcOpened.replace("{name}", label), android.widget.Toast.LENGTH_SHORT).show()
            },
            onUpdateTimer = { widgetId, tmr -> repository.updateTimer(widgetId, tmr) },
            onTimerDone = { widgetId -> repository.timerDone(widgetId) }
        )
    }

    pendingConfirmAction?.let { act ->
        ConfirmActionDialog(
            action = act,
            onConfirm = {
                repository.runAction(act.id, null, isSliderDrag = false)
                pendingConfirmAction = null
            },
            onDismiss = { pendingConfirmAction = null }
        )
    }

    val insetsMod = if (!settings.fullscreen) {
        Modifier.statusBarsPadding().navigationBarsPadding()
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .pointerInput(Unit) {
                detectLongHoldToReveal(
                    holdDurationMs = 1_000L,
                    canReveal = { canRevealTopBar },
                    onReveal = { onLongHoldReveal() }
                )
            }
    ) {
        // The active profile's actions in a bar above the grid, in the page (not floating over the widgets: it covered
        // their first row); the grid takes the height under it
        val activeProfile = profile?.takeIf { !isReconnectingFrozen && it.id != null && it.actions.isNotEmpty() }
        val showProfileBar = activeProfile != null
        Column(Modifier.fillMaxSize().then(insetsMod)) {
        if (activeProfile != null) {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                ProfileActionBar(
                    profile = activeProfile,
                    actionsMap = actionsMap,
                    sensorValues = sensorValues,
                    onRunAction = { id -> triggerAction(id, null, false) }
                )
            }
        }
        // Full-height dashboard grid underneath the floating top bar, with a fixed 10 dp top margin
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(
                    start = GridPacker.DEFAULT_GAP_DP.dp,
                    end = GridPacker.DEFAULT_GAP_DP.dp,
                    top = if (showProfileBar) 4.dp else 10.dp
                )
                .alpha(if (isReconnectingFrozen) 0.52f else 1f)
        ) {
            val gapDp = GridPacker.DEFAULT_GAP_DP.dp
            val availW = maxWidth.value.coerceAtLeast(160f)
            val availH = maxHeight.value.coerceAtLeast(160f)
            val activeScrollMode = activePc?.scrollMode ?: ScrollMode.CONTINUOUS
            val activeScrollDirection = activePc?.scrollDirection ?: ScrollDirection.VERTICAL
            val orientFixedCols = activePc?.columnsFor(isLandscape) ?: 0
            val orientFixedRows = activePc?.rowsFor(isLandscape) ?: 0
            val cols = GridPacker.computeColumns(availW, orientFixedCols)
            val baseRow = GridPacker.computeBaseRowHeight(availW, availH, isLandscape = isLandscape)

            val isFixedRows = orientFixedRows in 1..10
            val effectiveFit = settings.fitToScreen || isFixedRows
            val fitResult = remember(widgets, cols, availH, baseRow, settings.fitToScreen, orientFixedRows, isLandscape) {
                GridPacker.computeRowLayout(
                    widgets = widgets,
                    columns = cols,
                    visibleHeightDp = availH.toDouble(),
                    baseRowDp = baseRow,
                    fitToScreen = settings.fitToScreen,
                    fixedRows = orientFixedRows,
                    gapDp = GridPacker.DEFAULT_GAP_DP,
                    isLandscape = isLandscape
                )
            }

            val rowHeightDp = fitResult.rowHeightDp.dp
            val rowsPerScreen = fitResult.rowsPerScreen
            val maxWidgetRows = if (effectiveFit) minOf(10, rowsPerScreen) else 10
            val cellWidthDp = ((availW - GridPacker.DEFAULT_GAP_DP * (cols - 1)) / cols).coerceAtLeast(24f).dp

            // Always send bar = 0 because the floating bar overlays the full-height dashboard
            LaunchedEffect(
                availW,
                availH,
                isLandscape,
                cols,
                settings.fitToScreen,
                activePc?.gridPortraitCols,
                activePc?.gridPortraitRows,
                activePc?.gridLandscapeCols,
                activePc?.gridLandscapeRows,
                activePc?.zoomPercent,
                activePc?.updateIntervalMs,
                activePc?.themeMode,
                activeScrollMode,
                activeScrollDirection,
                widgets
            ) {
                repository.reportScreenMetrics(
                    gridWidthDp = availW,
                    gridHeightDp = availH,
                    dpr = density.density,
                    isLandscape = isLandscape,
                    barHeightDp = 0f
                )
            }

            if (widgets.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = gapDp)
                        .testTag("empty_mode_card"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(colors.card)
                            .border(1.dp, colors.line, RoundedCornerShape(20.dp))
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DesktopWindows,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = strings.designDashboardOnPc,
                            color = colors.muted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp
                        )
                    }
                }
            } else {
                when {
                    // Horizontal scrolling (pages side by side)
                    activeScrollDirection == ScrollDirection.HORIZONTAL -> {
                        val pages = remember(widgets, cols, rowsPerScreen, isLandscape) {
                            GridPacker.packPages(widgets, cols, rowsPerScreen, isLandscape = isLandscape)
                        }
                        val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
                        val hScroll = rememberScrollState()
                        val pageStepXPx = with(density) { (availW.dp + gapDp).toPx() }
                        val activeDotPage = if (activeScrollMode == ScrollMode.PAGES) {
                            pagerState.currentPage
                        } else if (pageStepXPx > 1f) {
                            (hScroll.value / pageStepXPx).roundToInt().clampTo(0, (pages.size - 1).coerceAtLeast(0))
                        } else {
                            0
                        }
                        val isScrolling = if (activeScrollMode == ScrollMode.PAGES) {
                            pagerState.isScrollInProgress
                        } else {
                            hScroll.isScrollInProgress
                        }
                        val (dotsVisible, pingDots) = rememberAutoHidePageDots(
                            activePage = activeDotPage,
                            isScrolling = isScrolling,
                            pageCount = pages.size
                        )

                        Box(modifier = Modifier.fillMaxSize()) {
                            if (activeScrollMode == ScrollMode.PAGES) {
                                HorizontalPager(
                                    state = pagerState,
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.fillMaxSize()
                                ) { pageIdx ->
                                    val page = pages.getOrNull(pageIdx)
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.TopStart
                                    ) {
                                        StaticGridCanvas(
                                            placements = page?.placements.orEmpty(),
                                            totalRows = rowsPerScreen,
                                            cellWidthDp = cellWidthDp,
                                            rowHeightDp = rowHeightDp,
                                            gapDp = gapDp,
                                            liveData = liveData,
                                            textScale = textScale,
                                            reduceMotion = reduceMotion,
                                            callbacks = callbacks
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .horizontalScroll(hScroll),
                                    horizontalArrangement = Arrangement.spacedBy(gapDp)
                                ) {
                                    pages.forEach { page ->
                                        Box(
                                            modifier = Modifier
                                                .width(availW.dp)
                                                .fillMaxHeight(),
                                            contentAlignment = Alignment.TopStart
                                        ) {
                                            StaticGridCanvas(
                                                placements = page.placements,
                                                totalRows = rowsPerScreen,
                                                cellWidthDp = cellWidthDp,
                                                rowHeightDp = rowHeightDp,
                                                gapDp = gapDp,
                                                liveData = liveData,
                                                textScale = textScale,
                                                reduceMotion = reduceMotion,
                                                callbacks = callbacks
                                            )
                                        }
                                    }
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = pages.size > 1 && dotsVisible,
                                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(180)),
                                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(250)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            ) {
                                PageDotsPill(
                                    pageCount = pages.size,
                                    activePage = activeDotPage,
                                    onSelectPage = { idx ->
                                        pingDots()
                                        coroutineScope.launch {
                                            if (activeScrollMode == ScrollMode.PAGES) {
                                                pagerState.animateScrollToPage(idx)
                                            } else {
                                                hScroll.animateScrollTo(
                                                    (idx * pageStepXPx).roundToInt().clampTo(0, hScroll.maxValue)
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Vertical by page: snapping one screen at a time
                    activeScrollMode == ScrollMode.PAGES -> {
                        val pages = remember(widgets, cols, rowsPerScreen, isLandscape) {
                            GridPacker.packPages(widgets, cols, rowsPerScreen, isLandscape = isLandscape)
                        }
                        val vPagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
                        val (dotsVisible, pingDots) = rememberAutoHidePageDots(
                            activePage = vPagerState.currentPage,
                            isScrolling = vPagerState.isScrollInProgress,
                            pageCount = pages.size
                        )

                        Box(modifier = Modifier.fillMaxSize()) {
                            VerticalPager(
                                state = vPagerState,
                                horizontalAlignment = Alignment.Start,
                                modifier = Modifier.fillMaxSize()
                            ) { pageIdx ->
                                val page = pages.getOrNull(pageIdx)
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.TopStart
                                ) {
                                    StaticGridCanvas(
                                        placements = page?.placements.orEmpty(),
                                        totalRows = rowsPerScreen,
                                        cellWidthDp = cellWidthDp,
                                        rowHeightDp = rowHeightDp,
                                        gapDp = gapDp,
                                        liveData = liveData,
                                        textScale = textScale,
                                        reduceMotion = reduceMotion,
                                        callbacks = callbacks
                                    )
                                }
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = pages.size > 1 && dotsVisible,
                                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(180)),
                                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(250)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            ) {
                                PageDotsPill(
                                    pageCount = pages.size,
                                    activePage = vPagerState.currentPage,
                                    onSelectPage = { idx ->
                                        pingDots()
                                        coroutineScope.launch { vPagerState.animateScrollToPage(idx) }
                                    }
                                )
                            }
                        }
                    }

                    // Continuous vertical scrolling (default)
                    else -> {
                        val packed = remember(widgets, cols, maxWidgetRows, isLandscape) {
                            GridPacker.packDense(
                                widgets = widgets,
                                columns = cols,
                                maxRowSpan = maxWidgetRows,
                                isLandscape = isLandscape
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = gapDp)
                        ) {
                            StaticGridCanvas(
                                placements = packed.placements,
                                totalRows = packed.totalRows,
                                cellWidthDp = cellWidthDp,
                                rowHeightDp = rowHeightDp,
                                gapDp = gapDp,
                                liveData = liveData,
                                textScale = textScale,
                                reduceMotion = reduceMotion,
                                callbacks = callbacks
                            )
                        }
                    }
                }
            }
        }
        }

        // Floating translucent 1-line top bar + banners overlay at Alignment.TopCenter
        val showFloatingTopBar = topBarVisible && !suppressTopBar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            AnimatedVisibility(
                visible = showFloatingTopBar,
                enter = if (reduceMotion) {
                    EnterTransition.None
                } else {
                    slideInVertically(animationSpec = tween(250)) { -it } + fadeIn(tween(200))
                },
                exit = if (reduceMotion) {
                    ExitTransition.None
                } else {
                    slideOutVertically(animationSpec = tween(250)) { -it } + fadeOut(tween(200))
                }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.background.copy(alpha = if (showProfileBar) 1f else 0.78f))   // (solid over the profile bar)
                        .then(if (!settings.fullscreen) Modifier.statusBarsPadding() else Modifier)
                        .testTag("floating_top_bar")
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        DashboardTopBar(
                            pcName = activePc?.name ?: strings.appTitle,
                            pairedPcs = pairedPcs,
                            activePcId = activePc?.id,
                            connState = connState,
                            transport = activeTransport,
                            modes = modes,
                            activeModeId = activeMode?.id,
                            isLandscape = isLandscape,
                            isFullscreen = settings.fullscreen,
                            showPcMenu = showPcMenu,
                            onTogglePcMenu = {
                                touchTopBar()
                                showPcMenu = !showPcMenu
                            },
                            onSelectPc = { id ->
                                touchTopBar()
                                showPcMenu = false
                                repository.selectPc(id)
                            },
                            onOpenConnections = {
                                touchTopBar()
                                showPcMenu = false
                                onOpenConnections()
                            },
                            onSelectMode = {
                                touchTopBar()
                                repository.setActiveMode(it)
                            },
                            onToggleFullscreen = {
                                touchTopBar()
                                repository.updateSettings { it.copy(fullscreen = !it.fullscreen) }
                            },
                            onOpenSettings = {
                                touchTopBar()
                                onOpenSettings()
                            }
                        )
                        HorizontalDivider(color = colors.line.copy(alpha = 0.45f), thickness = 1.dp)
                    }
                }
            }

            // Reconnecting banner
            if (isReconnectingFrozen) {
                val pcLabel = activePc?.name?.ifBlank { strings.appTitle } ?: strings.appTitle
                val transportLabel = when (activeTransport) {
                    TransportKind.WIFI -> " (${strings.wifi})"
                    TransportKind.BLUETOOTH -> " (${strings.bluetooth})"
                    TransportKind.NONE -> ""
                }
                val countdownPart = if (reconnectCountdownSec != null && reconnectCountdownSec > 0) {
                    val customAppLabel = settings.timeoutAppLabel?.takeIf { !settings.timeoutAppPackage.isNullOrBlank() }
                    val openingText = if (customAppLabel != null) {
                        strings.openingAppIn.format(customAppLabel)
                    } else {
                        strings.openingPcListIn
                    }
                    " $openingText ${reconnectCountdownSec} s"
                } else {
                    ""
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (!showFloatingTopBar && !settings.fullscreen) Modifier.statusBarsPadding() else Modifier)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.card.copy(alpha = 0.94f))
                        .border(1.dp, colors.warn.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable { onOpenConnections() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("reconnecting_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = colors.warn,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "${strings.reconnectingTo} $pcLabel$transportLabel…$countdownPart",
                        color = colors.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }


            // No PC paired prompt banner
            if (activePc == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (!showFloatingTopBar && !settings.fullscreen) Modifier.statusBarsPadding() else Modifier)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.card.copy(alpha = 0.95f))
                        .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .clickable { onOpenConnections() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Devices, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(strings.noPcPaired, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(strings.noPcPairedHint, color = colors.muted, fontSize = 11.5.sp, maxLines = 2)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(strings.connectPc, color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        // Full-screen auth approval / refusal card
        if (authState is AuthState.Pending || authState is AuthState.Denied) {
            AuthFullScreenCard(
                authState = authState,
                onRetry = { repository.connectToActivePc() },
                onDisconnect = { repository.disconnect() }
            )
        }
    }
}

@Composable
private fun rememberAutoHidePageDots(
    activePage: Int,
    isScrolling: Boolean,
    pageCount: Int
): Pair<Boolean, () -> Unit> {
    var visible by remember { mutableStateOf(false) }
    var initialized by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(activePage) {
        if (!initialized) {
            initialized = true
        } else if (pageCount > 1) {
            visible = true
            tick++
        }
    }

    LaunchedEffect(isScrolling) {
        if (isScrolling && pageCount > 1) {
            visible = true
            tick++
        }
    }

    LaunchedEffect(visible, isScrolling, tick) {
        if (visible && !isScrolling) {
            delay(5_000L)
            visible = false
        }
    }

    return visible to {
        visible = true
        tick++
    }
}

@Composable
private fun DashboardTopBar(
    pcName: String,
    pairedPcs: List<PairedPc>,
    activePcId: String?,
    connState: ConnectionState,
    transport: TransportKind,
    modes: List<DashboardMode>,
    activeModeId: String?,
    isLandscape: Boolean,
    isFullscreen: Boolean,
    showPcMenu: Boolean,
    onTogglePcMenu: () -> Unit,
    onSelectPc: (String) -> Unit,
    onOpenConnections: () -> Unit,
    onSelectMode: (String) -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current

    val dotColor = when (connState) {
        ConnectionState.CONNECTED -> colors.ok
        ConnectionState.CONNECTING, ConnectionState.RECONNECTING -> colors.warn
        ConnectionState.DISCONNECTED -> colors.muted
    }

    // Single horizontal line even on phones
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Left: status dot + PC name (+ "Connected" in landscape)
        Box {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onTogglePcMenu() }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("pc_selector_button"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = pcName,
                    color = colors.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = if (isLandscape) 150.dp else 94.dp)
                )
                if (isLandscape && connState == ConnectionState.CONNECTED) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.connected,
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        maxLines = 1
                    )
                }
            }

            DropdownMenu(
                expanded = showPcMenu,
                onDismissRequest = onTogglePcMenu,
                containerColor = colors.card
            ) {
                pairedPcs.forEach { pc ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = pc.name,
                                color = if (pc.id == activePcId) colors.accent else colors.text,
                                fontWeight = if (pc.id == activePcId) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = { onSelectPc(pc.id) }
                    )
                }
                if (pairedPcs.isNotEmpty()) HorizontalDivider(color = colors.line)
                DropdownMenuItem(
                    text = { Text(strings.connections, color = colors.accent, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Filled.Devices, contentDescription = null, tint = colors.accent) },
                    onClick = onOpenConnections
                )
            }
        }

        // Center: horizontally scrollable mode chips on the same single line
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val activeEndColor = lerp(colors.accent, AccentViolet, 0.30f)
            modes.forEach { mode ->
                val active = mode.id == activeModeId
                val chipShape = RoundedCornerShape(999.dp)
                Box(
                    modifier = Modifier
                        .then(
                            if (active) {
                                Modifier.drawBehind {
                                    drawBoxShadow(
                                        color = colors.accent.copy(alpha = 0.45f),
                                        offsetY = 3.dp,
                                        blur = 12.dp,
                                        spread = (-2).dp,
                                        cornerRadius = 999.dp
                                    )
                                }
                            } else {
                                Modifier
                            }
                        )
                        .clip(chipShape)
                        .then(
                            if (active) {
                                Modifier.background(
                                    Brush.linearGradient(
                                        colors = listOf(colors.accent, activeEndColor),
                                        start = Offset.Zero,
                                        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                                    )
                                )
                            } else {
                                Modifier
                                    .background(colors.card.copy(alpha = 0.85f))
                                    .border(1.dp, colors.line.copy(alpha = 0.75f), chipShape)
                            }
                        )
                        .clickable { onSelectMode(mode.id) }
                        .padding(horizontal = 13.dp, vertical = 6.dp)
                        .testTag("mode_chip_${mode.id}")
                ) {
                    Text(
                        text = mode.name,
                        color = if (active) Color.White else colors.text.copy(alpha = 0.85f),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }

        // Right: Fullscreen + Settings compact icon buttons (no edit button)
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TranslucentIconButton(
                onClick = onToggleFullscreen,
                active = isFullscreen,
                contentDescription = strings.fullscreen,
                testTag = "fullscreen_button"
            ) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription = strings.fullscreen,
                    tint = if (isFullscreen) Color.White else colors.text,
                    modifier = Modifier.size(19.dp)
                )
            }
            TranslucentIconButton(
                onClick = onOpenSettings,
                active = false,
                contentDescription = strings.settings,
                testTag = "settings_button"
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = strings.settings,
                    tint = colors.text,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun PageDotsPill(
    pageCount: Int,
    activePage: Int,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalDashColors.current
    val pillShape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .clip(pillShape)
            .background(colors.card.copy(alpha = 0.85f))
            .border(1.dp, colors.line.copy(alpha = 0.70f), pillShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { idx ->
            val active = activePage == idx
            Box(
                modifier = Modifier
                    .width(if (active) 22.dp else 8.dp)
                    .height(8.dp)
                    .clip(pillShape)
                    .background(if (active) colors.accent else colors.muted.copy(alpha = 0.45f))
                    .clickable { onSelectPage(idx) }
            )
        }
    }
}

@Composable
private fun TranslucentIconButton(
    onClick: () -> Unit,
    active: Boolean,
    contentDescription: String,
    testTag: String,
    content: @Composable () -> Unit
) {
    val colors = LocalDashColors.current
    val shape = RoundedCornerShape(12.dp)
    val bg = if (active) colors.accent else colors.card.copy(alpha = 0.85f)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(shape)
                .background(bg)
                .border(1.dp, if (active) colors.accent else colors.line.copy(alpha = 0.75f), shape),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun ProfileActionBar(
    profile: ProfileInfo,
    actionsMap: Map<String, ActionItem>,
    sensorValues: Map<String, Double?>,
    onRunAction: (String) -> Unit
) {
    val colors = LocalDashColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card2.copy(alpha = 0.92f))
            .border(1.dp, AccentBlue.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = profile.name.ifBlank { profile.app },
            color = AccentBlue,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        profile.actions.forEachIndexed { idx, actionId ->
            val act = actionsMap[actionId] ?: return@forEachIndexed
            val active = act.state?.let { (sensorValues[it] ?: 0.0) != 0.0 } ?: false
            val accent = widgetColorAt(idx + 2)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) accent.copy(alpha = 0.28f) else colors.card)
                    .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .clickable { onRunAction(actionId) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Formatters.actionIcon(act.icon),
                    contentDescription = act.name,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(act.name, color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun StaticGridCanvas(
    placements: List<PlacedWidget>,
    totalRows: Int,
    cellWidthDp: Dp,
    rowHeightDp: Dp,
    gapDp: Dp,
    liveData: WidgetLiveData,
    textScale: Float,
    reduceMotion: Boolean,
    callbacks: WidgetCallbacks
) {
    val totalHeight = if (totalRows <= 0) 120.dp else rowHeightDp * totalRows + gapDp * (totalRows - 1)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(totalHeight)
    ) {
        placements.forEach { p ->
            key(p.widget.id) {
                val x = (cellWidthDp + gapDp) * p.col
                val y = (rowHeightDp + gapDp) * p.row
                val w = cellWidthDp * p.colSpan + gapDp * (p.colSpan - 1)
                val h = rowHeightDp * p.rowSpan + gapDp * (p.rowSpan - 1)
                Box(
                    modifier = Modifier
                        .offset(x = x, y = y)
                        .size(width = w, height = h)
                ) {
                    WidgetRenderer(
                        widget = p.widget,
                        data = liveData,
                        widthDp = w,
                        heightDp = h,
                        textScale = textScale,
                        reduceMotion = reduceMotion,
                        callbacks = callbacks,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

private suspend fun PointerInputScope.detectLongHoldToReveal(
    holdDurationMs: Long = 1_000L,
    canReveal: () -> Boolean,
    onReveal: () -> Unit
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!canReveal()) return@awaitEachGesture
        val startPos = down.position
        val pointerId = down.id
        var cancelled = false
        val timedOut = withTimeoutOrNull(holdDurationMs) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) {
                    cancelled = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == pointerId }
                if (change == null || !change.pressed) {
                    cancelled = true
                    break
                }
                if ((change.position - startPos).getDistance() > touchSlop) {
                    cancelled = true
                    break
                }
            }
        }
        if (timedOut == null && !cancelled && canReveal()) {
            onReveal()
            // Consume pointer release so lifting after the 1 s hold does not trigger an underlying widget tap
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }
}
