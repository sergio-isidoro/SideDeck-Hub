package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.AskPrompt
import com.example.model.NotifyEvent

object NotificationHelper {
    const val CHANNEL_MONITOR = "monitor_service"
    const val CHANNEL_PC_MESSAGES = "pc_messages"
    const val CHANNEL_PC_ASK = "pc_ask"
    const val CHANNEL_POMODORO = "pomodoro_done"
    const val CHANNEL_REMINDERS = "reminders"

    const val MONITOR_NOTIF_ID = 1001
    private const val NOTIFY_BASE_ID = 2000
    private const val ASK_BASE_ID = 3000
    private const val POMODORO_NOTIF_ID = 4001
    private const val REMINDER_BASE_ID = 5000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONITOR,
                "PC Connection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the live dashboard connected to your PC"
                setShowBadge(false)
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PC_MESSAGES,
                "PC messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications sent from the SideDeck Hub agent"
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PC_ASK,
                "PC prompts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Interactive confirmation prompts from the PC"
                enableVibration(true)
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_POMODORO,
                "Pomodoro timer",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Pomodoro focus and break alerts"
                enableVibration(true)
            }
        )

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_REMINDERS,
                "Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminder widgets: the advance notice and the date"
                enableVibration(true)
            }
        )
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildMonitorNotification(
        context: Context,
        title: String,
        subtitle: String,
        disconnectLabel: String = "Disconnect"
    ): Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disconnectIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, MonitorService::class.java).apply {
                action = MonitorService.ACTION_DISCONNECT
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, disconnectLabel, disconnectIntent)
            .build()
    }

    fun showPcNotify(context: Context, event: NotifyEvent) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = NOTIFY_BASE_ID + ((event.t and 0x7FFF_FFFFL) % 900L).toInt()
        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val priority = when (event.level.lowercase()) {
            "crit", "warn" -> NotificationCompat.PRIORITY_HIGH
            else -> NotificationCompat.PRIORITY_DEFAULT
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_PC_MESSAGES)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(event.title.ifBlank { "SideDeck Hub" })
            .setContentText(event.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.text))
            .setAutoCancel(true)
            .setPriority(priority)
            .setContentIntent(openIntent)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notifId, notif)
        } catch (_: SecurityException) {
        }
    }

    fun showAskNotification(context: Context, prompt: AskPrompt, fallbackTitle: String = "PC Prompt") {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = ASK_BASE_ID + ((prompt.id.hashCode() and 0x7FFF_FFFF) % 900)
        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_PC_ASK)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(prompt.title.ifBlank { fallbackTitle })
            .setContentText(prompt.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(prompt.text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setTimeoutAfter(prompt.timeout * 1000L)
            .setContentIntent(openIntent)

        prompt.options.take(3).forEachIndexed { idx, opt ->
            val actionIntent = Intent(context, AskActionReceiver::class.java).apply {
                action = AskActionReceiver.ACTION_ANSWER
                putExtra(AskActionReceiver.EXTRA_ASK_ID, prompt.id)
                putExtra(AskActionReceiver.EXTRA_OPTION_ID, opt.id)
                putExtra(AskActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                notifId * 10 + idx,
                actionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, opt.label, pi)
        }
        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    fun cancelAskNotification(context: Context, askId: String) {
        val notifId = ASK_BASE_ID + ((askId.hashCode() and 0x7FFF_FFFF) % 900)
        try {
            NotificationManagerCompat.from(context).cancel(notifId)
        } catch (_: SecurityException) {
        }
    }

    /** a REMINDER widget: its advance notice or its date ([id]: one notification per reminder and moment) */
    fun showReminder(context: Context, title: String, text: String, id: Int) {
        vibrateAlert(context, strong = true)
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = REMINDER_BASE_ID + ((id and 0x7FFF_FFFF) % 1000)
        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openIntent)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notifId, notif)
        } catch (_: SecurityException) {
        }
    }

    fun showPomodoroDone(context: Context, title: String, text: String) {
        vibrateAlert(context, strong = true)
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            POMODORO_NOTIF_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_POMODORO)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(POMODORO_NOTIF_ID, notif)
        } catch (_: SecurityException) {
        }
    }

    fun vibrateClick(context: Context) {
        vibrateMs(context, 18L)
    }

    fun vibrateAlert(context: Context, strong: Boolean) {
        vibrateMs(context, if (strong) 260L else 120L)
    }

    @Suppress("DEPRECATION")
    private fun vibrateMs(context: Context, durationMs: Long) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    v.vibrate(durationMs)
                }
            }
        } catch (_: Exception) {
        }
    }
}
