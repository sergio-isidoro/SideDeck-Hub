package com.example.ui.screens

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PcRepository
import com.example.i18n.LocalStrings
import com.example.i18n.StringsCatalog
import com.example.model.*
import com.example.ui.theme.LocalDashColors
import com.example.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    repository: PcRepository,
    onOpenConnections: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current

    val settings by repository.settings.collectAsStateWithLifecycle()
    val activePc by repository.activePc.collectAsStateWithLifecycle()
    val pcHello by repository.pcHello.collectAsStateWithLifecycle()
    val sharedLayouts by repository.sharedLayouts.collectAsStateWithLifecycle()
    val authState by repository.authState.collectAsStateWithLifecycle()
    val updateState by repository.updateState.collectAsStateWithLifecycle()

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showTimeoutAppDialog by remember { mutableStateOf(false) }
    var showSaveLayoutDialog by remember { mutableStateOf(false) }
    var confirmUseLayout by remember { mutableStateOf<LayoutSummary?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        repository.updateSettings { it.copy(pcNotifications = granted) }
    }

    LaunchedEffect(authState) {
        if (authState is AuthState.Approved) {
            repository.requestLayoutsList()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it)
            toastMsg = null
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            containerColor = colors.card,
            title = { Text(strings.language, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    StringsCatalog.SUPPORTED_LANGUAGES.forEach { (code, label) ->
                        val selected = settings.languageOverride == code
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    repository.updateSettings { it.copy(languageOverride = code) }
                                    showLanguageDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (code == null) strings.systemDefault else label,
                                color = colors.text,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(strings.cancel, fontSize = 13.sp)
                }
            }
        )
    }

    if (showTimeoutAppDialog) {
        TimeoutAppPickerDialog(
            selectedPackage = settings.timeoutAppPackage,
            onSelect = { pkg, label ->
                repository.updateSettings {
                    it.copy(timeoutAppPackage = pkg, timeoutAppLabel = label)
                }
                showTimeoutAppDialog = false
            },
            onDismiss = { showTimeoutAppDialog = false }
        )
    }

    if (showSaveLayoutDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveLayoutDialog = false },
            containerColor = colors.card,
            title = { Text(strings.saveOnPc, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.layoutName, fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        repository.saveLayoutOnPc(name)
                        showSaveLayoutDialog = false
                    }
                ) { Text(strings.save, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveLayoutDialog = false }) {
                    Text(strings.cancel, fontSize = 13.sp)
                }
            }
        )
    }

    confirmUseLayout?.let { layout ->
        AlertDialog(
            onDismissRequest = { confirmUseLayout = null },
            containerColor = colors.card,
            title = { Text(layout.name, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text(strings.useLayoutConfirm, color = colors.muted, fontSize = 13.sp) },
            confirmButton = {
                Button(onClick = {
                    repository.useSharedLayout(layout.id, layout.name)
                    confirmUseLayout = null
                }) { Text(strings.useLayout, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUseLayout = null }) {
                    Text(strings.cancel, fontSize = 13.sp)
                }
            }
        )
    }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.back,
                        tint = colors.text,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Text(strings.settings, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Language
            item {
                val currentLangLabel = StringsCatalog.SUPPORTED_LANGUAGES
                    .firstOrNull { it.first == settings.languageOverride }
                    ?.let { if (it.first == null) strings.systemDefault else it.second }
                    ?: strings.systemDefault
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showLanguageDialog = true }
                            .padding(vertical = 8.dp)
                            .testTag("settings_language_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.language, color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = currentLangLabel,
                                color = colors.accent,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = colors.muted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // 2. Set on the PC (Dashboard editor) — read-only summary lines
            item {
                val pcThemeMode = activePc?.themeMode ?: ThemeMode.DARK
                val themeLabel = if (pcThemeMode == ThemeMode.LIGHT) strings.themeLight else strings.themeDark
                val zoomPct = (activePc?.zoomPercent ?: 100).coerceIn(80, 150)
                val intervalMs = (activePc?.updateIntervalMs ?: 1000).coerceIn(250, 5000)
                val intervalLabel = formatIntervalLabel(intervalMs)

                val pcScrollMode = activePc?.scrollMode ?: ScrollMode.CONTINUOUS
                val pcScrollDir = activePc?.scrollDirection ?: ScrollDirection.VERTICAL
                val scrollModeLabel = if (pcScrollMode == ScrollMode.PAGES) {
                    strings.scrollByPage
                } else {
                    strings.scrollContinuous
                }
                val scrollDirLabel = if (pcScrollDir == ScrollDirection.HORIZONTAL) {
                    strings.scrollHorizontal
                } else {
                    strings.scrollVertical
                }
                fun formatOrientationGrid(cols: Int, rows: Int): String = when {
                    cols == 0 && rows == 0 -> strings.automaticLower
                    cols > 0 && rows > 0 -> "$cols ${strings.columnsLower} × $rows ${strings.rowsLower}"
                    cols > 0 -> "$cols ${strings.columnsLower} × ${strings.automaticLower}"
                    else -> "${strings.automaticLower} × $rows ${strings.rowsLower}"
                }
                val portraitDesc = formatOrientationGrid(
                    activePc?.gridPortraitCols ?: 0,
                    activePc?.gridPortraitRows ?: 0
                )
                val landscapeDesc = formatOrientationGrid(
                    activePc?.gridLandscapeCols ?: 0,
                    activePc?.gridLandscapeRows ?: 0
                )

                SettingsCard {
                    Text(
                        text = strings.setOnPcEditor,
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("settings_pc_editor_note")
                    )
                    Text(
                        text = "${strings.theme}: $themeLabel · ${strings.textShort} ${zoomPct} % · ${strings.updatesEvery} $intervalLabel",
                        color = colors.muted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_pc_appearance_readonly")
                    )
                    Text(
                        text = "${strings.scrolling}: $scrollModeLabel · $scrollDirLabel",
                        color = colors.muted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_scrolling_readonly")
                    )
                    Text(
                        text = "${strings.gridLabel}: ${strings.portraitShort} $portraitDesc · ${strings.landscapeShort} $landscapeDesc",
                        color = colors.muted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_grid_readonly")
                    )
                }
            }

            // 3. Dashboard
            item {
                SettingsCard {
                    SettingsSectionHeader(strings.sectionDashboard)
                    SettingsToggleRow(
                        label = strings.fitToScreen,
                        checked = settings.fitToScreen,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(fitToScreen = v) } }
                    )
                }
            }

            // 4. On this screen
            item {
                SettingsCard {
                    SettingsSectionHeader(strings.sectionOnThisScreen)
                    SettingsToggleRow(
                        label = strings.keepScreenOn,
                        checked = settings.keepScreenOn,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(keepScreenOn = v) } }
                    )
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.eventAlerts,
                        checked = settings.eventAlerts,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(eventAlerts = v) } }
                    )
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.hideStatusBar,
                        checked = settings.hideStatusBar,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(hideStatusBar = v) } }
                    )
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.fullscreen,
                        checked = settings.fullscreen,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(fullscreen = v) } }
                    )
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.vibrateOnTouch,
                        checked = settings.vibrateOnTouch,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(vibrateOnTouch = v) } }
                    )
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.pcMessages,
                        checked = settings.pcNotifications,
                        onCheckedChange = { v ->
                            if (v && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                repository.updateSettings { it.copy(pcNotifications = v) }
                            }
                        }
                    )
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.volumeKeysSwitchModes,
                        checked = settings.volumeKeysSwitchModes,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(volumeKeysSwitchModes = v) } }
                    )
                }
            }

            // 5. Connections
            item {
                SettingsCard {
                    SettingsSectionHeader(strings.connections)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenConnections() }
                            .padding(vertical = 8.dp)
                            .testTag("settings_connections_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Devices,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(strings.pairedPcs, color = colors.text, fontWeight = FontWeight.Medium, fontSize = 13.5.sp)
                            Text(activePc?.name ?: strings.noPcPaired, color = colors.muted, fontSize = 12.sp)
                        }
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = colors.muted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Switch) {
                                    repository.updateSettings {
                                        it.copy(reconnectTimeoutEnabled = !it.reconnectTimeoutEnabled)
                                    }
                                }
                                .padding(vertical = 8.dp)
                                .testTag("settings_reconnect_timeout_toggle"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.reconnectSelectorTimeout,
                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                                color = colors.text,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (settings.reconnectTimeoutEnabled) {
                                        formatTimeoutLabel(settings.reconnectTimeoutSec)
                                    } else {
                                        strings.disabled
                                    },
                                    color = if (settings.reconnectTimeoutEnabled) colors.accent else colors.muted,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("settings_reconnect_timeout_value")
                                )
                                CompactToggleSwitch(
                                    checked = settings.reconnectTimeoutEnabled,
                                    enabled = true
                                )
                            }
                        }
                        AnimatedVisibility(visible = settings.reconnectTimeoutEnabled) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                // 1 s to 1 min (60 s), in steps that grow (1, 2, 3, 5, 10 ... 60): one notch each
                                val timeouts = listOf(1, 2, 3, 5, 10, 15, 20, 30, 45, 60)
                                val tIdx = timeouts.indexOfFirst { it >= settings.reconnectTimeoutSec.coerceIn(1, 60) }.coerceAtLeast(0)
                                Slider(
                                    value = tIdx.toFloat(),
                                    onValueChange = { v ->
                                        val sec = timeouts[v.roundToInt().coerceIn(0, timeouts.lastIndex)]
                                        if (sec != settings.reconnectTimeoutSec) repository.updateSettings { it.copy(reconnectTimeoutSec = sec) }
                                    },
                                    valueRange = 0f..timeouts.lastIndex.toFloat(),
                                    steps = timeouts.size - 2,
                                    modifier = Modifier.testTag("settings_reconnect_timeout_slider")
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("1 s", color = colors.muted, fontSize = 11.sp)
                                    Text("1 min", color = colors.muted, fontSize = 11.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showTimeoutAppDialog = true }
                                        .padding(vertical = 8.dp)
                                        .testTag("settings_timeout_app_row"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Launch,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(strings.timeoutTargetApp, color = colors.text, fontWeight = FontWeight.Medium, fontSize = 13.5.sp)
                                        Text(
                                            text = settings.timeoutAppLabel?.takeIf { !settings.timeoutAppPackage.isNullOrBlank() }
                                                ?: strings.pcListDefault,
                                            color = colors.accent,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        Icons.Filled.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.muted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Data (Shared Layout on the PC + Export modes JSON)
            item {
                SettingsCard {
                    SettingsSectionHeader(strings.sectionData)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.layoutOnPc, color = colors.text, fontWeight = FontWeight.Medium, fontSize = 13.5.sp)
                        if (authState is AuthState.Approved) {
                            TextButton(
                                onClick = { showSaveLayoutDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(strings.saveOnPc, fontSize = 12.5.sp)
                            }
                        }
                    }

                    val linkedName = activePc?.linkedLayoutName
                    if (!linkedName.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accent.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${strings.followingLayout}: $linkedName",
                                color = colors.accent,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { repository.stopFollowingLayout() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(strings.stopFollowing, color = colors.crit, fontSize = 12.sp)
                            }
                        }
                    }

                    if (sharedLayouts.isEmpty()) {
                        Text(strings.noLayoutsOnPc, color = colors.muted, fontSize = 12.sp)
                    } else {
                        sharedLayouts.forEach { layout ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.card2)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(layout.name, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("${layout.modes} modes · ${layout.by}", color = colors.muted, fontSize = 11.5.sp)
                                }
                                TextButton(
                                    onClick = { confirmUseLayout = layout },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(strings.useLayout, fontSize = 12.5.sp)
                                }
                                IconButton(onClick = { repository.deleteSharedLayout(layout.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = colors.crit, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    OutlinedButton(
                        onClick = {
                            val jsonStr = repository.exportModesJson()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("SideDeck Hub Modes", jsonStr))
                            toastMsg = strings.copiedToClipboard
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("settings_export_modes_button")
                    ) {
                        Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.exportModesJson, fontSize = 12.5.sp)
                    }
                }
            }

            // 7. About
            item {
                SettingsCard {
                    SettingsSectionHeader(strings.about)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.appVersionLabel, color = colors.muted, fontSize = 12.5.sp)
                        Text(PcRepository.APP_VERSION, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.agentVersion, color = colors.muted, fontSize = 12.5.sp)
                        Text(pcHello?.agent?.ifBlank { "—" } ?: "—", color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    SettingsToggleRow(
                        label = strings.updAutoCheck,
                        checked = settings.autoUpdateCheck,
                        onCheckedChange = { v -> repository.updateSettings { it.copy(autoUpdateCheck = v) } }
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val updStatusText = when (val st = updateState) {
                            is AppUpdateState.Checking -> strings.updChecking
                            is AppUpdateState.UpToDate -> strings.updLatest
                            is AppUpdateState.Available -> strings.updAvailable.replace("{v}", st.release.version)
                            is AppUpdateState.Downloading -> strings.updDownloading.replace("{v}", st.release.version)
                            is AppUpdateState.ReadyToInstall -> if (st.needsPermission) strings.updAllowInstall else strings.updAvailable.replace("{v}", st.release.version)
                            is AppUpdateState.Error -> strings.updFailed.replace("{err}", st.message)
                            is AppUpdateState.Idle -> strings.updTitle
                        }
                        Text(
                            text = updStatusText,
                            color = when (updateState) {
                                is AppUpdateState.Available, is AppUpdateState.ReadyToInstall -> colors.accent
                                is AppUpdateState.Error -> colors.crit
                                else -> colors.muted
                            },
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        when (val st = updateState) {
                            is AppUpdateState.Available -> {
                                Button(
                                    onClick = { repository.openUpdateDialog() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("settings_install_update_button")
                                ) {
                                    Text(strings.updInstall, fontSize = 12.sp)
                                }
                            }
                            is AppUpdateState.ReadyToInstall -> {
                                Button(
                                    onClick = { repository.openUpdateDialog() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("settings_install_update_button")
                                ) {
                                    Text(strings.updInstall, fontSize = 12.sp)
                                }
                            }
                            else -> {
                                OutlinedButton(
                                    onClick = { repository.checkForUpdates(manual = true) },
                                    enabled = updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("settings_check_updates_button")
                                ) {
                                    Text(strings.updCheckNow, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.line.copy(alpha = 0.6f))
                    // the libraries the app carries and their licenses (as the Apache License 2.0 asks)
                    var showLicenses by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { showLicenses = true }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.osTitle, color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Text("›", color = colors.muted, fontSize = 18.sp)
                    }
                    if (showLicenses) LicensesDialog(onDismiss = { showLicenses = false })
                }
            }
        }
    }
}

private fun formatTimeoutLabel(sec: Int): String {
    val clamped = sec.coerceIn(1, 60)
    return if (clamped >= 60) "1 min" else "$clamped s"
}

private fun formatIntervalLabel(intervalMs: Int): String = when {
    intervalMs >= 1000 && intervalMs % 1000 == 0 -> "${intervalMs / 1000} s"
    intervalMs >= 1000 -> String.format(Locale.US, "%.2f", intervalMs / 1000.0).trimEnd('0').trimEnd('.') + " s"
    else -> "$intervalMs ms"
}

@Composable
private fun SettingsSectionHeader(title: String) {
    val colors = LocalDashColors.current
    Text(
        text = title,
        color = colors.accent,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalDashColors.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.line, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalDashColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (enabled) colors.text else colors.muted.copy(alpha = 0.5f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        )
        CompactToggleSwitch(checked = checked, enabled = enabled)
    }
}

/** Compact 42 x 26 dp toggle switch placed inside a >= 44 dp clickable row */
@Composable
private fun CompactToggleSwitch(
    checked: Boolean,
    enabled: Boolean
) {
    val colors = LocalDashColors.current
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.line.copy(alpha = 0.4f)
            checked -> colors.accent
            else -> colors.card2
        },
        animationSpec = tween(150),
        label = "switch_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 16.dp else 0.dp,
        animationSpec = tween(150),
        label = "switch_thumb"
    )
    Box(
        modifier = Modifier
            .size(width = 42.dp, height = 26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
            .border(
                width = 1.dp,
                color = if (checked) colors.accent else colors.line,
                shape = RoundedCornerShape(999.dp)
            )
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else colors.muted)
        )
    }
}

private data class LaunchableAppEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?
)

@Composable
private fun TimeoutAppPickerDialog(
    selectedPackage: String?,
    onSelect: (packageName: String?, label: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current

    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<LaunchableAppEntry>?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
            val selfPkg = context.packageName
            resolveInfos
                .mapNotNull { ri ->
                    val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPkg) return@mapNotNull null
                    val label = ri.loadLabel(pm).toString().trim().ifBlank { pkg }
                    val bmp = try {
                        ri.loadIcon(pm)?.toBitmap(width = 72, height = 72)?.asImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                    LaunchableAppEntry(packageName = pkg, label = label, icon = bmp)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }
    }

    val filtered = remember(apps, query) {
        val list = apps.orEmpty()
        if (query.isBlank()) list
        else list.filter {
            it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text(strings.timeoutTargetApp, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    placeholder = { Text(strings.searchApps, fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("timeout_app_search")
                )

                if (apps == null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.accent)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (query.isBlank() || strings.pcListDefault.contains(query, ignoreCase = true)) {
                            item(key = "__pc_list__") {
                                val isSelected = selectedPackage.isNullOrBlank()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) colors.accent.copy(alpha = 0.14f) else Color.Transparent)
                                        .clickable { onSelect(null, null) }
                                        .padding(horizontal = 8.dp, vertical = 8.dp)
                                        .testTag("timeout_app_option_default"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Devices,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = strings.pcListDefault,
                                        color = colors.text,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    RadioButton(selected = isSelected, onClick = null)
                                }
                            }
                        }

                        items(filtered, key = { it.packageName }) { app ->
                            val isSelected = selectedPackage == app.packageName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) colors.accent.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable { onSelect(app.packageName, app.label) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (app.icon != null) {
                                    Image(
                                        bitmap = app.icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(26.dp).clip(RoundedCornerShape(6.dp))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Android,
                                        contentDescription = null,
                                        tint = colors.muted,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        color = colors.text,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        color = colors.muted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                RadioButton(selected = isSelected, onClick = null)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel, fontSize = 13.sp) }
        }
    )
}
