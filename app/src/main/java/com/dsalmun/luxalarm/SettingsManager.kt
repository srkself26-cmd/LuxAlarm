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

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _requiredLuxLevel = MutableStateFlow(getRequiredLuxLevel())
    val requiredLuxLevel: StateFlow<Float> = _requiredLuxLevel.asStateFlow()

    private val _monitorDurationMinutes = MutableStateFlow(getMonitorDurationMinutes())
    val monitorDurationMinutes: StateFlow<Int> = _monitorDurationMinutes.asStateFlow()

    private val _retriggerDarkMinutes = MutableStateFlow(getRetriggerDarkMinutes())
    val retriggerDarkMinutes: StateFlow<Int> = _retriggerDarkMinutes.asStateFlow()

    fun getRequiredLuxLevel(): Float {
        return prefs.getFloat(KEY_REQUIRED_LUX_LEVEL, DEFAULT_LUX_LEVEL)
    }

    fun setRequiredLuxLevel(level: Float) {
        prefs.edit { putFloat(KEY_REQUIRED_LUX_LEVEL, level) }
        _requiredLuxLevel.value = level
    }

    fun getMonitorDurationMinutes(): Int {
        return prefs.getInt(KEY_MONITOR_DURATION_MINUTES, DEFAULT_MONITOR_DURATION_MINUTES)
            .coerceIn(0, MAX_MONITOR_DURATION_MINUTES)
    }

    fun setMonitorDurationMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, MAX_MONITOR_DURATION_MINUTES)
        prefs.edit { putInt(KEY_MONITOR_DURATION_MINUTES, clamped) }
        _monitorDurationMinutes.value = clamped
    }

    fun getRetriggerDarkMinutes(): Int {
        return prefs.getInt(KEY_RETRIGGER_DARK_MINUTES, DEFAULT_RETRIGGER_DARK_MINUTES)
            .coerceIn(MIN_RETRIGGER_DARK_MINUTES, MAX_RETRIGGER_DARK_MINUTES)
    }

    fun setRetriggerDarkMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(MIN_RETRIGGER_DARK_MINUTES, MAX_RETRIGGER_DARK_MINUTES)
        prefs.edit { putInt(KEY_RETRIGGER_DARK_MINUTES, clamped) }
        _retriggerDarkMinutes.value = clamped
    }

    companion object {
        private const val PREFS_NAME = "lux_alarm_settings"
        private const val KEY_REQUIRED_LUX_LEVEL = "required_lux_level"
        private const val KEY_MONITOR_DURATION_MINUTES = "monitor_duration_minutes"
        private const val KEY_RETRIGGER_DARK_MINUTES = "retrigger_dark_minutes"
        const val DEFAULT_LUX_LEVEL = 50f
        const val MIN_LUX_LEVEL = 1f
        const val MAX_LUX_LEVEL = 1000f
        const val DEFAULT_MONITOR_DURATION_MINUTES = 30
        const val MIN_MONITOR_DURATION_MINUTES = 5
        const val MAX_MONITOR_DURATION_MINUTES = 60
        const val DEFAULT_RETRIGGER_DARK_MINUTES = 2
        const val MIN_RETRIGGER_DARK_MINUTES = 1
        const val MAX_RETRIGGER_DARK_MINUTES = 15
    }
}
