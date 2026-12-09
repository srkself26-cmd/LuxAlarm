/*
 * This file is part of Lux Alarm, authored by Daniel Salmun.
 *
 * Lux Alarm is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Lux Alarm is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Lux Alarm.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.dsalmun.luxalarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.util.Calendar
import java.util.Locale

class BedtimeReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val settings =
            if (AppContainer::class.java.let { true }) SettingsManager(context)
            else return
        if (!settings.getBedtimeInsightsEnabled()) return

        showBedtimeNotification(context, settings.getTargetSleepHours())
        BedtimeReminderScheduler.scheduleOrCancel(context, settings)
    }

    private fun showBedtimeNotification(context: Context, targetHours: Float) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Bedtime Reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val openIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val hoursStr = String.format(Locale.US, "%.1f", targetHours).removeSuffix(".0")
        val notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Time to Wind Down")
                .setContentText("Aim for ${hoursStr}h of sleep for a brighter wake-up tomorrow.")
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CHANNEL_ID = "bedtime_reminder_channel"
        private const val NOTIFICATION_ID = 1003
    }
}

object BedtimeReminderScheduler {
    private const val REQUEST_CODE = 3001

    fun scheduleOrCancel(context: Context, settings: SettingsManager) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BedtimeReminderReceiver::class.java)
        val pendingIntent =
            PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        if (!settings.getBedtimeInsightsEnabled()) {
            alarmManager.cancel(pendingIntent)
            return
        }

        val now = Calendar.getInstance()
        val trigger =
            (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, settings.getBedtimeHour())
                set(Calendar.MINUTE, settings.getBedtimeMinute())
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.MINUTE, -settings.getBedtimeLeadMinutes())
                if (!after(now)) {
                    add(Calendar.DAY_OF_MONTH, 1)
                }
            }

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            trigger.timeInMillis,
            pendingIntent,
        )
    }
}
