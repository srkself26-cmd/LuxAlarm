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
import com.dsalmun.luxalarm.data.localDayOf
import com.dsalmun.luxalarm.data.nextTrigger
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class LuxWidgetKind {
    MINI_SCORE,
    STREAK,
    COMPACT_LIGHT,
    NEXT_ALARM,
    ANALYTICS_STRIP,
    STATS_CARD,
}

open class BaseLuxWidgetProvider(private val kind: LuxWidgetKind) : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        CoroutineScope(AppContainer.ioDispatcher).launch {
            try {
                val data = LuxAlarmStatsWidgetProvider.loadWidgetData()
                appWidgetIds.forEach { widgetId ->
                    LuxAlarmStatsWidgetProvider.updateWidget(
                        context,
                        appWidgetManager,
                        widgetId,
                        kind,
                        data,
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class LuxAlarmMiniScoreWidgetProvider : BaseLuxWidgetProvider(LuxWidgetKind.MINI_SCORE)

class LuxAlarmStreakWidgetProvider : BaseLuxWidgetProvider(LuxWidgetKind.STREAK)

class LuxAlarmCompactLightWidgetProvider : BaseLuxWidgetProvider(LuxWidgetKind.COMPACT_LIGHT)

class LuxAlarmNextAlarmWidgetProvider : BaseLuxWidgetProvider(LuxWidgetKind.NEXT_ALARM)

class LuxAlarmStripWidgetProvider : BaseLuxWidgetProvider(LuxWidgetKind.ANALYTICS_STRIP)

class LuxAlarmStatsWidgetProvider : BaseLuxWidgetProvider(LuxWidgetKind.STATS_CARD) {

    data class WidgetData(val summary: AlarmStatsSummary, val nextAlarmText: String)

    companion object {
        private val ALL_PROVIDERS =
            listOf(
                LuxAlarmMiniScoreWidgetProvider::class.java to LuxWidgetKind.MINI_SCORE,
                LuxAlarmStreakWidgetProvider::class.java to LuxWidgetKind.STREAK,
                LuxAlarmCompactLightWidgetProvider::class.java to LuxWidgetKind.COMPACT_LIGHT,
                LuxAlarmNextAlarmWidgetProvider::class.java to LuxWidgetKind.NEXT_ALARM,
                LuxAlarmStripWidgetProvider::class.java to LuxWidgetKind.ANALYTICS_STRIP,
                LuxAlarmStatsWidgetProvider::class.java to LuxWidgetKind.STATS_CARD,
            )

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val targets =
                ALL_PROVIDERS.mapNotNull { (cls, kind) ->
                    val ids = manager.getAppWidgetIds(ComponentName(context, cls))
                    if (ids.isEmpty()) null else kind to ids
                }
            if (targets.isEmpty()) return

            CoroutineScope(AppContainer.ioDispatcher).launch {
                val data = loadWidgetData()
                targets.forEach { (kind, ids) ->
                    ids.forEach { widgetId -> updateWidget(context, manager, widgetId, kind, data) }
                }
            }
        }

        internal suspend fun loadWidgetData(): WidgetData {
            val stats = AppContainer.repository.getAllStatsSnapshot()
            val summary = StatsCalculator.summarize(stats)

            val now = System.currentTimeMillis()
            val activeAlarms =
                AppContainer.repository.getAllAlarmsSnapshot().filter { it.isActive }
            val nextPair =
                activeAlarms
                    .map { alarm ->
                        alarm to
                            nextTrigger(
                                alarm.hour,
                                alarm.minute,
                                alarm.repeatDays,
                                now,
                                alarm.skippedOccurrenceDay,
                            )
                    }
                    .filter { (alarm, trigger) ->
                        alarm.skippedOccurrenceDay != localDayOf(trigger)
                    }
                    .minByOrNull { it.second }

            val nextText =
                if (nextPair == null) {
                    "No active alarm"
                } else {
                    val (alarm, trigger) = nextPair
                    val remMs = (trigger - now).coerceAtLeast(0L)
                    val hrs = (remMs / (60 * 60_000L)).toInt()
                    val mins = ((remMs % (60 * 60_000L)) / 60_000L).toInt()
                    val countdown = if (hrs > 0) "in ${hrs}h ${mins}m" else "in ${mins}m"
                    String.format(Locale.US, "%02d:%02d · %s", alarm.hour, alarm.minute, countdown)
                }

            return WidgetData(summary = summary, nextAlarmText = nextText)
        }

        internal fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            kind: LuxWidgetKind,
            data: WidgetData,
        ) {
            val summary = data.summary
            val pendingIntent =
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

            val views =
                when (kind) {
                    LuxWidgetKind.MINI_SCORE ->
                        RemoteViews(context.packageName, R.layout.widget_mini_1x1).apply {
                            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                            setTextViewText(R.id.widget_mini_label, "SCORE")
                            setTextViewText(
                                R.id.widget_mini_value,
                                "${summary.efficiencyScore}",
                            )
                        }
                    LuxWidgetKind.STREAK ->
                        RemoteViews(context.packageName, R.layout.widget_mini_1x1).apply {
                            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                            setTextViewText(R.id.widget_mini_label, "STREAK")
                            setTextViewText(
                                R.id.widget_mini_value,
                                "${summary.currentStreakDays}d",
                            )
                        }
                    LuxWidgetKind.COMPACT_LIGHT ->
                        RemoteViews(context.packageName, R.layout.widget_compact_2x1).apply {
                            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                            setTextViewText(R.id.widget_compact_label, "LAST WAKE")
                            setTextViewText(
                                R.id.widget_compact_value,
                                "${summary.lastLux} lx · ${summary.avgReactionSeconds}s",
                            )
                        }
                    LuxWidgetKind.NEXT_ALARM ->
                        RemoteViews(context.packageName, R.layout.widget_compact_2x1).apply {
                            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                            setTextViewText(R.id.widget_compact_label, "NEXT ALARM")
                            setTextViewText(R.id.widget_compact_value, data.nextAlarmText)
                        }
                    LuxWidgetKind.ANALYTICS_STRIP ->
                        RemoteViews(context.packageName, R.layout.widget_strip_3x1).apply {
                            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                            setTextViewText(R.id.widget_strip_title, "LUX ALARM ANALYTICS")
                            setTextViewText(
                                R.id.widget_strip_text,
                                "Score ${summary.efficiencyScore} · ${summary.currentStreakDays}d Streak · ${summary.avgReactionSeconds}s · ${summary.autoLightRatePercent}% Light",
                            )
                        }
                    LuxWidgetKind.STATS_CARD ->
                        RemoteViews(context.packageName, R.layout.widget_lux_alarm_stats).apply {
                            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                            setTextViewText(
                                R.id.widget_score,
                                "Score: ${summary.efficiencyScore}/100",
                            )
                            setTextViewText(
                                R.id.widget_details,
                                "${summary.totalSessions} alarms · ${summary.avgReactionSeconds}s · ${summary.currentStreakDays}d",
                            )
                            setTextViewText(
                                R.id.widget_sub,
                                "Auto ${summary.autoLightRatePercent}% · Last ${summary.lastLux} lx",
                            )
                        }
                }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
