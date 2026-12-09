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

import com.dsalmun.luxalarm.data.AlarmStatEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

enum class DateRangeFilter(val label: String) {
    TODAY("Today"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days"),
    ALL_TIME("All Time"),
}

enum class AlarmTypeFilter(val label: String) {
    ALL("All"),
    ONE_SHOT("One-shot"),
    REPEATING("Repeating"),
}

enum class DismissalFilter(val label: String) {
    ALL("All"),
    AUTO_LIGHT("Auto Light"),
    MANUAL("Manual"),
}

data class WakeWindowBucket(
    val hour24: Int,
    val hourLabel: String,
    val avgLux: Int,
    val avgReactionSeconds: Int,
    val sessionCount: Int,
)

data class AlarmStatsSummary(
    val totalSessions: Int,
    val autoLightCount: Int,
    val manualCount: Int,
    val autoLightRatePercent: Int,
    val avgReactionSeconds: Int,
    val fastestReactionSeconds: Int,
    val slowestReactionSeconds: Int,
    val avgLux: Int,
    val totalRetriggers: Int,
    val relapseRatePercent: Int,
    val currentStreakDays: Int,
    val bestStreakDays: Int,
    val efficiencyScore: Int,
    val lastLux: Int,
)

object StatsCalculator {

    fun filterEvents(
        events: List<AlarmStatEvent>,
        dateRange: DateRangeFilter,
        alarmType: AlarmTypeFilter,
        dismissal: DismissalFilter,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<AlarmStatEvent> {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val cutoffMillis =
            when (dateRange) {
                DateRangeFilter.TODAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
                DateRangeFilter.LAST_7_DAYS ->
                    today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
                DateRangeFilter.LAST_30_DAYS ->
                    today.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()
                DateRangeFilter.ALL_TIME -> Long.MIN_VALUE
            }

        return events.filter { event ->
            val matchesDate = event.startedAtMillis >= cutoffMillis
            val matchesType =
                when (alarmType) {
                    AlarmTypeFilter.ALL -> true
                    AlarmTypeFilter.ONE_SHOT -> !event.isRepeating
                    AlarmTypeFilter.REPEATING -> event.isRepeating
                }
            val matchesDismissal =
                when (dismissal) {
                    DismissalFilter.ALL -> true
                    DismissalFilter.AUTO_LIGHT ->
                        event.dismissalMethod == AlarmStatEvent.METHOD_AUTO_LIGHT
                    DismissalFilter.MANUAL ->
                        event.dismissalMethod == AlarmStatEvent.METHOD_MANUAL
                }
            matchesDate && matchesType && matchesDismissal
        }
    }

    fun summarize(events: List<AlarmStatEvent>): AlarmStatsSummary {
        if (events.isEmpty()) {
            return AlarmStatsSummary(
                totalSessions = 0,
                autoLightCount = 0,
                manualCount = 0,
                autoLightRatePercent = 0,
                avgReactionSeconds = 0,
                fastestReactionSeconds = 0,
                slowestReactionSeconds = 0,
                avgLux = 0,
                totalRetriggers = 0,
                relapseRatePercent = 0,
                currentStreakDays = 0,
                bestStreakDays = 0,
                efficiencyScore = 0,
                lastLux = 0,
            )
        }

        val total = events.size
        val autoLightCount =
            events.count { it.dismissalMethod == AlarmStatEvent.METHOD_AUTO_LIGHT }
        val manualCount = total - autoLightCount
        val autoLightRate = ((autoLightCount.toFloat() / total) * 100f).roundToInt()

        val avgReaction = events.map { it.reactionSeconds }.average().roundToInt()
        val fastest = events.minOf { it.reactionSeconds }
        val slowest = events.maxOf { it.reactionSeconds }
        val avgLux = events.map { it.luxAtSilence }.average().roundToInt()
        val totalRetriggers = events.sumOf { it.retriggerCount }
        val sessionsWithRelapse = events.count { it.retriggerCount > 0 }
        val relapseRate = ((sessionsWithRelapse.toFloat() / total) * 100f).roundToInt()

        val (currentStreak, bestStreak) = computeStreaks(events)

        // Score out of 100: rewards high auto-light rate, fast reaction, and low relapse rate.
        val speedFactor = (100 - (avgReaction * 1.5f)).coerceIn(0f, 100f)
        val noRelapseFactor = (100 - relapseRate).coerceIn(0, 100)
        val efficiency =
            (autoLightRate * 0.45f + speedFactor * 0.30f + noRelapseFactor * 0.25f)
                .roundToInt()
                .coerceIn(0, 100)

        val latest = events.maxByOrNull { it.startedAtMillis }
        return AlarmStatsSummary(
            totalSessions = total,
            autoLightCount = autoLightCount,
            manualCount = manualCount,
            autoLightRatePercent = autoLightRate,
            avgReactionSeconds = avgReaction,
            fastestReactionSeconds = fastest,
            slowestReactionSeconds = slowest,
            avgLux = avgLux,
            totalRetriggers = totalRetriggers,
            relapseRatePercent = relapseRate,
            currentStreakDays = currentStreak,
            bestStreakDays = bestStreak,
            efficiencyScore = efficiency,
            lastLux = latest?.luxAtSilence?.roundToInt() ?: 0,
        )
    }

    private fun computeStreaks(events: List<AlarmStatEvent>): Pair<Int, Int> {
        val zone = ZoneId.systemDefault()
        val cleanDays: List<LocalDate> =
            events
                .filter {
                    it.dismissalMethod == AlarmStatEvent.METHOD_AUTO_LIGHT &&
                        it.retriggerCount == 0
                }
                .map { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
                .distinct()
                .sorted()

        if (cleanDays.isEmpty()) return 0 to 0

        var best = 1
        var run = 1
        for (i in 1 until cleanDays.size) {
            if (cleanDays[i] == cleanDays[i - 1].plusDays(1)) {
                run++
                if (run > best) best = run
            } else {
                run = 1
            }
        }

        val today = LocalDate.now(zone)
        val lastClean = cleanDays.last()
        val current =
            if (lastClean == today || lastClean == today.minusDays(1)) {
                var c = 1
                for (i in cleanDays.lastIndex - 1 downTo 0) {
                    if (cleanDays[i] == cleanDays[i + 1].minusDays(1)) c++ else break
                }
                c
            } else {
                0
            }

        return current to best
    }

    fun computeWeeklyWakeWindows(
        events: List<AlarmStatEvent>,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<WakeWindowBucket> {
        val zone = ZoneId.systemDefault()
        val cutoff =
            Instant.ofEpochMilli(nowMillis)
                .atZone(zone)
                .toLocalDate()
                .minusDays(6)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()

        val recent = events.filter { it.startedAtMillis >= cutoff }
        if (recent.isEmpty()) return emptyList()

        return recent
            .groupBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).hour }
            .entries
            .sortedBy { it.key }
            .map { (hour, group) ->
                WakeWindowBucket(
                    hour24 = hour,
                    hourLabel = String.format("%02d:00", hour),
                    avgLux = group.map { it.luxAtSilence }.average().roundToInt(),
                    avgReactionSeconds = group.map { it.reactionSeconds }.average().roundToInt(),
                    sessionCount = group.size,
                )
            }
    }
}
