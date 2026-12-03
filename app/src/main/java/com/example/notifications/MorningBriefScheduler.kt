package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

class MorningBriefScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    fun scheduleDaily(hour: Int, minute: Int): Long {
        val triggerAt = nextTriggerMillis(hour, minute)
        val pendingIntent = buildPendingIntent(create = true) ?: return triggerAt
        alarmManager?.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAt,
            pendingIntent
        )
        return triggerAt
    }

    fun cancelDaily() {
        val pendingIntent = buildPendingIntent(create = false) ?: return
        alarmManager?.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun buildPendingIntent(create: Boolean): PendingIntent? {
        val intent = Intent(appContext, MorningBriefReceiver::class.java).apply {
            action = ACTION_MORNING_BRIEF
        }
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(appContext, REQUEST_CODE, intent, flags)
    }

    companion object {
        const val ACTION_MORNING_BRIEF = "com.example.action.MORNING_BRIEF"
        private const val REQUEST_CODE = 4209

        fun nextTriggerMillis(
            hour: Int,
            minute: Int,
            nowMillis: Long = System.currentTimeMillis()
        ): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= nowMillis + 5_000L) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }
    }
}
