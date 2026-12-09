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
package com.dsalmun.luxalarm.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "alarm_stats")
data class AlarmStatEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alarmId: Int,
    val alarmLabel: String = "",
    val isRepeating: Boolean = false,
    val startedAtMillis: Long,
    val silencedAtMillis: Long? = null,
    val endedAtMillis: Long,
    val reactionSeconds: Int,
    val dismissalMethod: String,
    val luxAtSilence: Float = 0f,
    val retriggerCount: Int = 0,
    val monitorDurationMinutes: Int = 0,
) {
    companion object {
        const val METHOD_AUTO_LIGHT = "AUTO_LIGHT"
        const val METHOD_MANUAL = "MANUAL"
        const val METHOD_MONITORING_TIMEOUT = "MONITORING_TIMEOUT"
    }
}
