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

    private val _autoSilenceSeconds = MutableStateFlow(getAutoSilenceSeconds())
    val autoSilenceSeconds: StateFlow<Int> = _autoSilenceSeconds.asStateFlow()

    private val _fadeInSeconds = MutableStateFlow(getFadeInSeconds())
    val fadeInSeconds: StateFlow<Int> = _fadeInSeconds.asStateFlow()

    private val _ringingTheme = MutableStateFlow(getRingingTheme())
    val ringingTheme: StateFlow<RingingTheme> = _ringingTheme.asStateFlow()

    private val _appThemeMode = MutableStateFlow(getAppThemeMode())
    val appThemeMode: StateFlow<AppThemeMode> = _appThemeMode.asStateFlow()

    private val _bedtimeInsightsEnabled = MutableStateFlow(getBedtimeInsightsEnabled())
    val bedtimeInsightsEnabled: StateFlow<Boolean> = _bedtimeInsightsEnabled.asStateFlow()

    private val _bedtimeHour = MutableStateFlow(getBedtimeHour())
    val bedtimeHour: StateFlow<Int> = _bedtimeHour.asStateFlow()

    private val _bedtimeMinute = MutableStateFlow(getBedtimeMinute())
    val bedtimeMinute: StateFlow<Int> = _bedtimeMinute.asStateFlow()

    private val _bedtimeLeadMinutes = MutableStateFlow(getBedtimeLeadMinutes())
    val bedtimeLeadMinutes: StateFlow<Int> = _bedtimeLeadMinutes.asStateFlow()

    private val _targetSleepHours = MutableStateFlow(getTargetSleepHours())
    val targetSleepHours: StateFlow<Float> = _targetSleepHours.asStateFlow()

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

    fun getAutoSilenceSeconds(): Int {
        return prefs.getInt(KEY_AUTO_SILENCE_SECONDS, DEFAULT_AUTO_SILENCE_SECONDS)
            .coerceIn(MIN_AUTO_SILENCE_SECONDS, MAX_AUTO_SILENCE_SECONDS)
    }

    fun setAutoSilenceSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_AUTO_SILENCE_SECONDS, MAX_AUTO_SILENCE_SECONDS)
        prefs.edit { putInt(KEY_AUTO_SILENCE_SECONDS, clamped) }
        _autoSilenceSeconds.value = clamped
    }

    fun getFadeInSeconds(): Int {
        return prefs.getInt(KEY_FADE_IN_SECONDS, DEFAULT_FADE_IN_SECONDS)
            .coerceIn(0, MAX_FADE_IN_SECONDS)
    }

    fun setFadeInSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, MAX_FADE_IN_SECONDS)
        prefs.edit { putInt(KEY_FADE_IN_SECONDS, clamped) }
        _fadeInSeconds.value = clamped
    }

    fun getRingingTheme(): RingingTheme {
        val name = prefs.getString(KEY_RINGING_THEME, RingingTheme.AURORA.name)
        return RingingTheme.entries.find { it.name == name } ?: RingingTheme.AURORA
    }

    fun setRingingTheme(theme: RingingTheme) {
        prefs.edit { putString(KEY_RINGING_THEME, theme.name) }
        _ringingTheme.value = theme
    }

    fun getAppThemeMode(): AppThemeMode {
        val name = prefs.getString(KEY_APP_THEME_MODE, AppThemeMode.SYSTEM.name)
        return AppThemeMode.entries.find { it.name == name } ?: AppThemeMode.SYSTEM
    }

    fun setAppThemeMode(mode: AppThemeMode) {
        prefs.edit { putString(KEY_APP_THEME_MODE, mode.name) }
        _appThemeMode.value = mode
    }

    fun getBedtimeInsightsEnabled(): Boolean =
        prefs.getBoolean(KEY_BEDTIME_INSIGHTS_ENABLED, true)

    fun setBedtimeInsightsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_BEDTIME_INSIGHTS_ENABLED, enabled) }
        _bedtimeInsightsEnabled.value = enabled
    }

    fun getBedtimeHour(): Int = prefs.getInt(KEY_BEDTIME_HOUR, DEFAULT_BEDTIME_HOUR).coerceIn(0, 23)

    fun getBedtimeMinute(): Int =
        prefs.getInt(KEY_BEDTIME_MINUTE, DEFAULT_BEDTIME_MINUTE).coerceIn(0, 59)

    fun setBedtimeTime(hour: Int, minute: Int) {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        prefs.edit {
            putInt(KEY_BEDTIME_HOUR, h)
            putInt(KEY_BEDTIME_MINUTE, m)
        }
        _bedtimeHour.value = h
        _bedtimeMinute.value = m
    }

    fun getBedtimeLeadMinutes(): Int =
        prefs.getInt(KEY_BEDTIME_LEAD_MINUTES, DEFAULT_BEDTIME_LEAD_MINUTES).coerceIn(0, 60)

    fun setBedtimeLeadMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 60)
        prefs.edit { putInt(KEY_BEDTIME_LEAD_MINUTES, clamped) }
        _bedtimeLeadMinutes.value = clamped
    }

    fun getTargetSleepHours(): Float =
        prefs.getFloat(KEY_TARGET_SLEEP_HOURS, DEFAULT_TARGET_SLEEP_HOURS).coerceIn(5f, 10f)

    fun setTargetSleepHours(hours: Float) {
        val clamped = hours.coerceIn(5f, 10f)
        prefs.edit { putFloat(KEY_TARGET_SLEEP_HOURS, clamped) }
        _targetSleepHours.value = clamped
    }

    enum class RingingTheme(val displayName: String, val colors: List<Long>) {
        AURORA("Aurora", listOf(0xFF6366F1, 0xFF8B5CF6, 0xFFA855F7)),
        SUNRISE("Sunrise", listOf(0xFFEA580C, 0xFFF59E0B, 0xFFFBBF24)),
        OCEAN("Ocean", listOf(0xFF0F172A, 0xFF0284C7, 0xFF38BDF8)),
        EMERALD("Emerald", listOf(0xFF064E3B, 0xFF059669, 0xFF34D399)),
    }

    enum class AppThemeMode(val displayName: String) {
        SYSTEM("System"),
        LIGHT("Light"),
        DARK("Dark"),
    }

    companion object {
        private const val PREFS_NAME = "lux_alarm_settings"
        private const val KEY_REQUIRED_LUX_LEVEL = "required_lux_level"
        private const val KEY_MONITOR_DURATION_MINUTES = "monitor_duration_minutes"
        private const val KEY_RETRIGGER_DARK_MINUTES = "retrigger_dark_minutes"
        private const val KEY_AUTO_SILENCE_SECONDS = "auto_silence_seconds"
        private const val KEY_FADE_IN_SECONDS = "fade_in_seconds"
        private const val KEY_RINGING_THEME = "ringing_theme"
        private const val KEY_APP_THEME_MODE = "app_theme_mode"
        private const val KEY_BEDTIME_INSIGHTS_ENABLED = "bedtime_insights_enabled"
        private const val KEY_BEDTIME_HOUR = "bedtime_hour"
        private const val KEY_BEDTIME_MINUTE = "bedtime_minute"
        private const val KEY_BEDTIME_LEAD_MINUTES = "bedtime_lead_minutes"
        private const val KEY_TARGET_SLEEP_HOURS = "target_sleep_hours"
        const val DEFAULT_BEDTIME_HOUR = 22
        const val DEFAULT_BEDTIME_MINUTE = 30
        const val DEFAULT_BEDTIME_LEAD_MINUTES = 15
        const val DEFAULT_TARGET_SLEEP_HOURS = 8f
        const val DEFAULT_LUX_LEVEL = 50f
        const val MIN_LUX_LEVEL = 1f
        const val MAX_LUX_LEVEL = 1000f
        const val DEFAULT_MONITOR_DURATION_MINUTES = 30
        const val MIN_MONITOR_DURATION_MINUTES = 5
        const val MAX_MONITOR_DURATION_MINUTES = 60
        const val DEFAULT_RETRIGGER_DARK_MINUTES = 2
        const val MIN_RETRIGGER_DARK_MINUTES = 1
        const val MAX_RETRIGGER_DARK_MINUTES = 15
        const val DEFAULT_AUTO_SILENCE_SECONDS = 3
        const val MIN_AUTO_SILENCE_SECONDS = 1
        const val MAX_AUTO_SILENCE_SECONDS = 15
        const val DEFAULT_FADE_IN_SECONDS = 0
        const val MAX_FADE_IN_SECONDS = 60
    }
}
