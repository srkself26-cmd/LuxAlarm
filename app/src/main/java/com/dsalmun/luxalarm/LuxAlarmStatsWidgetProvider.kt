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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class LuxAlarmStatsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        CoroutineScope(AppContainer.ioDispatcher).launch {
            try {
                val stats = AppContainer.repository.getAllStatsSnapshot()
                val summary = StatsCalculator.summarize(stats)
                appWidgetIds.forEach { widgetId ->
                    updateWidget(context, appWidgetManager, widgetId, summary)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, LuxAlarmStatsWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            CoroutineScope(AppContainer.ioDispatcher).launch {
                val stats = AppContainer.repository.getAllStatsSnapshot()
                val summary = StatsCalculator.summarize(stats)
                ids.forEach { widgetId -> updateWidget(context, manager, widgetId, summary) }
            }
        }

        internal fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            summary: AlarmStatsSummary,
        ) {
            val launchIntent = Intent(context, MainActivity::class.java)
            val pendingIntent =
                PendingIntent.getActivity(
                    context,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val views =
                RemoteViews(context.packageName, R.layout.widget_lux_alarm_stats).apply {
                    setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                    setTextViewText(R.id.widget_score, "Score: ${summary.efficiencyScore}/100")
                    setTextViewText(
                        R.id.widget_details,
                        "${summary.totalSessions} alarms · Avg ${summary.avgReactionSeconds}s · Streak ${summary.currentStreakDays}d",
                    )
                    setTextViewText(
                        R.id.widget_sub,
                        "Light Auto: ${summary.autoLightRatePercent}% · Last: ${summary.lastLux} lx",
                    )
                }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
