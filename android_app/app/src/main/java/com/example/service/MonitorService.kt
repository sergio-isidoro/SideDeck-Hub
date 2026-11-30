package com.example.service

import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.example.AppDashboardApplication
import com.example.model.ConnectionState
import com.example.model.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service keeping the Bluetooth / Wi-Fi link alive while the screen is off.
 * Only runs while connected or reconnecting; stops itself when the user disconnects.
 * Triggers immediate reconnect on screen on, Wi-Fi connected, and Bluetooth turned on.
 */
class MonitorService : Service() {

    companion object {
        const val ACTION_START = "com.example.MONITOR_START"
        const val ACTION_DISCONNECT = "com.example.MONITOR_DISCONNECT"

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java).apply {
                action = ACTION_START
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MonitorService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var systemReceiverRegistered = false

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val repo = (applicationContext as? AppDashboardApplication)?.repository ?: return
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> repo.setScreenOn(true)
                Intent.ACTION_SCREEN_OFF -> repo.setScreenOn(false)
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON) {
                        repo.triggerImmediateReconnect()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(systemReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(systemReceiver, filter)
            }
            systemReceiverRegistered = true
        } catch (_: Exception) {
        }

        registerWifiCallback()

        val repo = (applicationContext as? AppDashboardApplication)?.repository ?: return
        scope.launch {
            combine(
                repo.connectionState,
                repo.activeTransport,
                repo.activePc
            ) { conn, transport, pc -> Triple(conn, transport, pc) }.collect { (conn, transport, pc) ->
                if (conn == ConnectionState.DISCONNECTED) {
                    stopSelf()
                } else {
                    val pcName = pc?.name ?: "SideDeck Hub"
                    val tLabel = when (transport) {
                        TransportKind.WIFI -> "Wi-Fi"
                        TransportKind.BLUETOOTH -> "Bluetooth"
                        TransportKind.NONE -> ""
                    }
                    val status = when (conn) {
                        ConnectionState.CONNECTED -> if (tLabel.isNotEmpty()) "Connected ($tLabel)" else "Connected"
                        ConnectionState.CONNECTING -> "Connecting…"
                        ConnectionState.RECONNECTING -> "Reconnecting…"
                        ConnectionState.DISCONNECTED -> "Disconnected"
                    }
                    val notif = NotificationHelper.buildMonitorNotification(this@MonitorService, pcName, status)
                    try {
                        NotificationManagerCompat.from(this@MonitorService)
                            .notify(NotificationHelper.MONITOR_NOTIF_ID, notif)
                    } catch (_: SecurityException) {
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = (applicationContext as? AppDashboardApplication)?.repository
        if (intent?.action == ACTION_DISCONNECT) {
            repo?.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }

        val pcName = repo?.activePc?.value?.name ?: "SideDeck Hub"
        val notif = NotificationHelper.buildMonitorNotification(this, pcName, "Connecting…")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NotificationHelper.MONITOR_NOTIF_ID,
                    notif,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else {
                        0
                    }
                )
            } else {
                startForeground(NotificationHelper.MONITOR_NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            // Fallback if Android 14+ connectedDevice permission hasn't been granted yet
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun registerWifiCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                (applicationContext as? AppDashboardApplication)?.repository?.triggerImmediateReconnect()
            }
        }
        try {
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (systemReceiverRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: Exception) {
            }
            systemReceiverRegistered = false
        }
        networkCallback?.let { cb ->
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            try {
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        networkCallback = null
        scope.cancel()
    }
}
