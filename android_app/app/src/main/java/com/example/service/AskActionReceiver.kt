package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.AppDashboardApplication

class AskActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ANSWER = "com.example.ACTION_ASK_ANSWER"
        const val EXTRA_ASK_ID = "ask_id"
        const val EXTRA_OPTION_ID = "option_id"
        const val EXTRA_NOTIF_ID = "notif_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ANSWER) return
        val askId = intent.getStringExtra(EXTRA_ASK_ID) ?: return
        val optionId = intent.getStringExtra(EXTRA_OPTION_ID) ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        if (notifId != -1) {
            try {
                NotificationManagerCompat.from(context).cancel(notifId)
            } catch (_: SecurityException) {
            }
        }
        val app = context.applicationContext as? AppDashboardApplication
        app?.repository?.answerAsk(askId, optionId)
    }
}
