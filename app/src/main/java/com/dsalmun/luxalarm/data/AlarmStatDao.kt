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

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmStatDao {
    @Insert suspend fun insert(event: AlarmStatEvent): Long

    @Query("SELECT * FROM alarm_stats ORDER BY startedAtMillis DESC")
    fun getAllStats(): Flow<List<AlarmStatEvent>>

    @Query("SELECT * FROM alarm_stats ORDER BY startedAtMillis DESC")
    suspend fun getAllStatsSnapshot(): List<AlarmStatEvent>

    @Query("DELETE FROM alarm_stats") suspend fun clearAll()
}
