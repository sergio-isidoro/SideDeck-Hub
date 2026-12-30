package com.example

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.PcRepository
import com.example.i18n.LocalStrings
import com.example.i18n.ProvideStrings
import com.example.model.AuthState
import com.example.model.CompatibilityWarning
import com.example.model.ConnectionState
import com.example.ui.screens.AskPromptDialog
import com.example.ui.screens.ReminderAlertDialog
import com.example.ui.screens.UpdateAvailableDialog
import com.example.ui.screens.ConnectionsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AppDashboardTheme
import com.example.update.AppUpdateState
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val repository: PcRepository
        get() = (application as AppDashboardApplication).repository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val repo = repository
            val settings by repo.settings.collectAsStateWithLifecycle()
            val activeAsks by repo.activeAsks.collectAsStateWithLifecycle()
            val reminderAlerts by repo.reminderAlerts.collectAsStateWithLifecycle()
            val initialized by repo.initialized.collectAsStateWithLifecycle()
            val connState by repo.connectionState.collectAsStateWithLifecycle()
            val authState by repo.authState.collectAsStateWithLifecycle()
            val activePc by repo.activePc.collectAsStateWithLifecycle()
            val pairedPcs by repo.pairedPcs.collectAsStateWithLifecycle()
            val reconnectSessionNonce by repo.reconnectSessionNonce.collectAsStateWithLifecycle()
            val updateState by repo.updateState.collectAsStateWithLifecycle()
            val showUpdateDialog by repo.showUpdateDialog.collectAsStateWithLifecycle()
            val compatWarning by repo.compatibilityWarning.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val rootConfig = LocalConfiguration.current
            val rootDensity = LocalDensity.current
            val lifecycleOwner = LocalLifecycleOwner.current

            DisposableEffect(lifecycleOwner, repo) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        repo.retryPendingUpdateInstall()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // Report real device orientation on every rotation — including while Settings or Connections is open
            LaunchedEffect(
                rootConfig.orientation,
                rootConfig.screenWidthDp,
                rootConfig.screenHeightDp,
                rootDensity.density
            ) {
                repo.onConfigurationOrientationChanged(
                    isLandscape = rootConfig.orientation == Configuration.ORIENTATION_LANDSCAPE,
                    screenWidthDp = rootConfig.screenWidthDp,
                    screenHeightDp = rootConfig.screenHeightDp,
                    dpr = rootDensity.density
                )
            }

            // Keep screen on while dashboard is shown
            LaunchedEffect(settings.keepScreenOn) {
                if (settings.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val effectiveThemeMode = activePc?.themeMode ?: com.example.model.ThemeMode.DARK

            // Fullscreen immersive system bars
            // (full screen: both bars; else the notification bar alone, when hidden in the settings)
            LaunchedEffect(settings.fullscreen, settings.hideStatusBar, effectiveThemeMode) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (settings.fullscreen) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.navigationBars())
                    if (settings.hideStatusBar) controller.hide(WindowInsetsCompat.Type.statusBars())
                    else controller.show(WindowInsetsCompat.Type.statusBars())
                }
                val lightIcons = effectiveThemeMode == com.example.model.ThemeMode.LIGHT
                controller.isAppearanceLightStatusBars = lightIcons
                controller.isAppearanceLightNavigationBars = lightIcons
            }

            // Collect PC notify / action error snackbars
            LaunchedEffect(repo) {
                repo.snackbarEvents.collect { evt ->
                    snackbarHostState.showSnackbar(evt.text)
                }
            }

            ProvideStrings(langOverride = settings.languageOverride) {
                AppDashboardTheme(themeMode = effectiveThemeMode) {
                    val strings = com.example.i18n.LocalStrings.current
                    val navController = rememberNavController()
                    val backStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DASHBOARD

                    var selectorOpenedForCurrentDrop by remember { mutableStateOf(false) }
                    var selectorWasAutoOpened by remember { mutableStateOf(false) }
                    var isConnectionsUserBusy by remember { mutableStateOf(false) }
                    var reconnectCountdownSec by remember { mutableStateOf<Int?>(null) }
                    var deniedNoticeMessage by remember { mutableStateOf<String?>(null) }

                    val isConnected = connState == ConnectionState.CONNECTED
                    val isPendingAuth = authState is AuthState.Pending
                    val isDeniedAuth = authState is AuthState.Denied

                    // Every live connection resets the countdown & auto-returns from an auto-opened selector
                    LaunchedEffect(isConnected, currentRoute, selectorWasAutoOpened, isConnectionsUserBusy) {
                        if (isConnected) {
                            selectorOpenedForCurrentDrop = false
                            reconnectCountdownSec = null
                            deniedNoticeMessage = null
                            if (currentRoute == ROUTE_CONNECTIONS && selectorWasAutoOpened && !isConnectionsUserBusy) {
                                selectorWasAutoOpened = false
                                navController.popBackStack(ROUTE_DASHBOARD, inclusive = false)
                            }
                        }
                    }

                    // Switching PC or explicitly starting a connect session resets per-drop state
                    LaunchedEffect(activePc?.id, reconnectSessionNonce) {
                        selectorOpenedForCurrentDrop = false
                        if (authState !is AuthState.Denied) {
                            deniedNoticeMessage = null
                        }
                    }

                    // Leaving Connections clears auto-opened flag & busy state
                    LaunchedEffect(currentRoute) {
                        if (currentRoute != ROUTE_CONNECTIONS) {
                            selectorWasAutoOpened = false
                            isConnectionsUserBusy = false
                        }
                    }

                    // If user starts something on auto-opened Connections (QR, pairing, dialog, manual),
                    // never yank them back to dashboard automatically
                    LaunchedEffect(isConnectionsUserBusy) {
                        if (isConnectionsUserBusy) {
                            selectorWasAutoOpened = false
                        }
                    }

                    // No countdown case 1: no paired PC -> open PC selector at once
                    LaunchedEffect(initialized, pairedPcs.isEmpty(), activePc?.id, currentRoute, selectorOpenedForCurrentDrop) {
                        if (initialized && pairedPcs.isEmpty() && activePc == null &&
                            currentRoute == ROUTE_DASHBOARD && !selectorOpenedForCurrentDrop
                        ) {
                            selectorOpenedForCurrentDrop = true
                            selectorWasAutoOpened = true
                            navController.navigate(ROUTE_CONNECTIONS) {
                                launchSingleTop = true
                            }
                        }
                    }

                    // No countdown case 2: PC denied the app -> open selector at once and show its message
                    LaunchedEffect(isDeniedAuth, authState, currentRoute) {
                        if (authState is AuthState.Denied) {
                            val msg = (authState as AuthState.Denied).message.ifBlank { strings.refusedByPcHint }
                            deniedNoticeMessage = msg
                            reconnectCountdownSec = null
                            if (currentRoute == ROUTE_DASHBOARD && !selectorOpenedForCurrentDrop) {
                                selectorOpenedForCurrentDrop = true
                                selectorWasAutoOpened = false
                                navController.navigate(ROUTE_CONNECTIONS) {
                                    launchSingleTop = true
                                }
                            }
                        }
                    }

                    // Countdown on the dashboard when not live:
                    // Runs only on dashboard, not in Settings, not while approval is pending.
                    LaunchedEffect(
                        initialized,
                        isConnected,
                        isPendingAuth,
                        isDeniedAuth,
                        activePc?.id,
                        reconnectSessionNonce,
                        currentRoute,
                        settings.reconnectTimeoutEnabled,
                        settings.reconnectTimeoutSec,
                        settings.timeoutAppPackage,
                        selectorOpenedForCurrentDrop
                    ) {
                        if (!initialized ||
                            activePc == null ||
                            isConnected ||
                            isPendingAuth ||
                            isDeniedAuth ||
                            currentRoute != ROUTE_DASHBOARD ||
                            selectorOpenedForCurrentDrop
                        ) {
                            reconnectCountdownSec = null
                            return@LaunchedEffect
                        }

                        val currentConn = repo.connectionState.value
                        if (currentConn == ConnectionState.DISCONNECTED && repo.authState.value !is AuthState.Denied) {
                            repo.connectToActivePc()
                        } else if (currentConn == ConnectionState.RECONNECTING) {
                            repo.triggerImmediateReconnect()
                        }

                        if (!settings.reconnectTimeoutEnabled) {
                            reconnectCountdownSec = null
                            return@LaunchedEffect
                        }

                        val totalSec = settings.reconnectTimeoutSec.coerceIn(1, 60)
                        try {
                            for (remaining in totalSec downTo 1) {
                                reconnectCountdownSec = remaining
                                delay(1_000L)
                            }
                            reconnectCountdownSec = 0
                            if (repo.connectionState.value != ConnectionState.CONNECTED &&
                                repo.authState.value !is AuthState.Pending &&
                                repo.authState.value !is AuthState.Denied
                            ) {
                                selectorOpenedForCurrentDrop = true
                                val targetPkg = settings.timeoutAppPackage
                                val launchedExternal = if (!targetPkg.isNullOrBlank()) {
                                    val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    if (launchIntent != null) {
                                        try {
                                            startActivity(launchIntent)
                                            true
                                        } catch (_: Exception) {
                                            false
                                        }
                                    } else {
                                        false
                                    }
                                } else {
                                    false
                                }
                                if (!launchedExternal) {
                                    selectorWasAutoOpened = true
                                    navController.navigate(ROUTE_CONNECTIONS) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        } finally {
                            reconnectCountdownSec = null
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_DASHBOARD
                        ) {
                            composable(ROUTE_DASHBOARD) {
                                DashboardScreen(
                                    repository = repo,
                                    onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                                    onOpenConnections = {
                                        selectorWasAutoOpened = false
                                        navController.navigate(ROUTE_CONNECTIONS) {
                                            launchSingleTop = true
                                        }
                                    },
                                    reconnectCountdownSec = reconnectCountdownSec
                                )
                            }
                            composable(ROUTE_SETTINGS) {
                                SettingsScreen(
                                    repository = repo,
                                    onOpenConnections = {
                                        selectorWasAutoOpened = false
                                        navController.navigate(ROUTE_CONNECTIONS) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable(ROUTE_CONNECTIONS) {
                                ConnectionsScreen(
                                    repository = repo,
                                    onBack = {
                                        selectorWasAutoOpened = false
                                        navController.popBackStack(ROUTE_DASHBOARD, inclusive = false)
                                    },
                                    deniedMessage = deniedNoticeMessage,
                                    onDismissDeniedMessage = { deniedNoticeMessage = null },
                                    onUserBusyChanged = { busy -> isConnectionsUserBusy = busy },
                                    onPcSelected = {
                                        selectorWasAutoOpened = false
                                        selectorOpenedForCurrentDrop = false
                                        deniedNoticeMessage = null
                                        navController.popBackStack(ROUTE_DASHBOARD, inclusive = false)
                                    }
                                )
                            }
                        }

                        // a reminder at its advance notice or its date: a window in the middle, until "Confirm"
                        reminderAlerts.firstOrNull()?.let { a ->
                            ReminderAlertDialog(alert = a, onConfirm = { repo.confirmReminder(a.key) })
                        }

                        // Active PC interactive prompt dialog (PROTOCOL.md section 10 `ask`)
                        activeAsks.firstOrNull()?.let { prompt ->
                            AskPromptDialog(
                                prompt = prompt,
                                onAnswer = { optionId -> repo.answerAsk(prompt.id, optionId) }
                            )
                        }

                        if (showUpdateDialog && (
                                updateState is AppUpdateState.Available ||
                                updateState is AppUpdateState.Downloading ||
                                updateState is AppUpdateState.ReadyToInstall ||
                                updateState is AppUpdateState.Error
                            )
                        ) {
                            UpdateAvailableDialog(
                                state = updateState,
                                onInstall = { rel -> repo.startUpdateInstall(rel) },
                                onOpenInstallSettings = { repo.openInstallPermissionSettings(this@MainActivity) },
                                onRetryInstall = { repo.retryPendingUpdateInstall() },
                                onDismiss = { repo.dismissUpdateDialog() }
                            )
                        }

                        compatWarning?.let { warn ->
                            val strings = LocalStrings.current
                            val msg = when (warn) {
                                is CompatibilityWarning.UpdateApp ->
                                    strings.compatUpdateApp.replace("{v}", warn.requiredVersion)
                                is CompatibilityWarning.UpdatePc ->
                                    strings.compatUpdatePc
                                        .replace("{v}", warn.requiredVersion)
                                        .replace("{cur}", warn.currentPcVersion)
                            }
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .statusBarsPadding()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF4A2E05),
                                tonalElevation = 4.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = Color(0xFFFBBF24),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = msg,
                                        color = Color(0xFFFEF3C7),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (warn is CompatibilityWarning.UpdateApp) {
                                        TextButton(onClick = { repo.checkForUpdates(manual = true) }) {
                                            Text(strings.updInstall, color = Color(0xFFFBBF24), fontSize = 12.sp)
                                        }
                                    }
                                    IconButton(
                                        onClick = { repo.dismissCompatibilityWarning() },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = strings.back,
                                            tint = Color(0xFFFEF3C7),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 12.dp)
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        repository.setAppForeground(true)
        if (repository.activePc.value != null &&
            repository.connectionState.value == ConnectionState.DISCONNECTED &&
            repository.authState.value !is AuthState.Denied
        ) {
            repository.connectToActivePc()
        } else {
            repository.triggerImmediateReconnect()
        }
    }

    override fun onStop() {
        super.onStop()
        repository.setAppForeground(false)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (repository.settings.value.volumeKeysSwitchModes) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    repository.switchModeByDelta(-1)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    repository.switchModeByDelta(+1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        const val ROUTE_DASHBOARD = "dashboard"
        const val ROUTE_SETTINGS = "settings"
        const val ROUTE_CONNECTIONS = "connections"
    }
}
