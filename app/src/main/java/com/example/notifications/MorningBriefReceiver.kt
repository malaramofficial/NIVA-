package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.preferences.CompanionPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MorningBriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != MorningBriefScheduler.ACTION_MORNING_BRIEF &&
            action != Intent.ACTION_BOOT_COMPLETED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = CompanionPreferences(appContext)
                val settings = prefs.settingsFlow.first()
                if (settings.morningBriefEnabled) {
                    if (action == MorningBriefScheduler.ACTION_MORNING_BRIEF) {
                        NivaNotificationHelper(appContext).showMorningBriefNotification(
                            hour = settings.morningBriefHour,
                            minute = settings.morningBriefMinute
                        )
                    }
                    MorningBriefScheduler(appContext).scheduleDaily(
                        hour = settings.morningBriefHour,
                        minute = settings.morningBriefMinute
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
