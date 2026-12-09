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
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** The live reading as [State], so a caller can defer the read to where it is shown. */
@Composable
fun rememberLightSensorState(): State<Float> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lightLevel = remember { mutableFloatStateOf(0f) }

    DisposableEffect(context, lifecycleOwner) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

        val listener =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (event.sensor.type == Sensor.TYPE_LIGHT) {
                        lightLevel.floatValue = event.values[0]
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
            }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    lightSensor?.let {
                        sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    sensorManager.unregisterListener(listener)
                }
                else -> {}
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            sensorManager.unregisterListener(listener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return lightLevel
}

/** Both dependencies are defaulted parameters so a test can supply its own. */
@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    settingsManager: SettingsManager = AppContainer.settingsManager,
    partnerSharingManager: PartnerSharingManager? = null,
    currentLightLevel: () -> Float = rememberLightSensorState().let { state -> { state.value } },
) {
    val context = LocalContext.current
    val activePartnerManager =
        remember(partnerSharingManager, context) {
            partnerSharingManager
                ?: AppContainer.getPartnerSharingManagerOrNull()
                ?: PartnerSharingManager(context)
        }
    val requiredLuxLevel by settingsManager.requiredLuxLevel.collectAsState()
    val monitorDurationMinutes by settingsManager.monitorDurationMinutes.collectAsState()
    val retriggerDarkMinutes by settingsManager.retriggerDarkMinutes.collectAsState()
    val autoSilenceSeconds by settingsManager.autoSilenceSeconds.collectAsState()
    val fadeInSeconds by settingsManager.fadeInSeconds.collectAsState()
    val ringingTheme by settingsManager.ringingTheme.collectAsState()
    val appThemeMode by settingsManager.appThemeMode.collectAsState()
    val bedtimeInsightsEnabled by settingsManager.bedtimeInsightsEnabled.collectAsState()
    val bedtimeHour by settingsManager.bedtimeHour.collectAsState()
    val bedtimeMinute by settingsManager.bedtimeMinute.collectAsState()
    val bedtimeLeadMinutes by settingsManager.bedtimeLeadMinutes.collectAsState()
    val targetSleepHours by settingsManager.targetSleepHours.collectAsState()
    val partnerConfig by activePartnerManager.config.collectAsState()
    var sliderValue by remember(requiredLuxLevel) { mutableFloatStateOf(requiredLuxLevel) }

    SettingsScreenContent(
        requiredLuxLevel = sliderValue,
        currentLightLevel = currentLightLevel,
        onBackClick = onBackClick,
        onLuxLevelChange = { sliderValue = it },
        onLuxLevelChangeFinished = { settingsManager.setRequiredLuxLevel(sliderValue) },
        monitorDurationMinutes = monitorDurationMinutes,
        retriggerDarkMinutes = retriggerDarkMinutes,
        onMonitorEnabledChange = { enabled ->
            settingsManager.setMonitorDurationMinutes(
                if (enabled) SettingsManager.DEFAULT_MONITOR_DURATION_MINUTES else 0,
            )
        },
        onMonitorDurationChange = { settingsManager.setMonitorDurationMinutes(it) },
        onRetriggerDarkMinutesChange = { settingsManager.setRetriggerDarkMinutes(it) },
        autoSilenceSeconds = autoSilenceSeconds,
        onAutoSilenceSecondsChange = { settingsManager.setAutoSilenceSeconds(it) },
        fadeInSeconds = fadeInSeconds,
        onFadeInSecondsChange = { settingsManager.setFadeInSeconds(it) },
        ringingTheme = ringingTheme,
        onRingingThemeChange = { settingsManager.setRingingTheme(it) },
        appThemeMode = appThemeMode,
        onAppThemeModeChange = { settingsManager.setAppThemeMode(it) },
        bedtimeInsightsEnabled = bedtimeInsightsEnabled,
        bedtimeHour = bedtimeHour,
        bedtimeMinute = bedtimeMinute,
        bedtimeLeadMinutes = bedtimeLeadMinutes,
        targetSleepHours = targetSleepHours,
        onBedtimeInsightsEnabledChange = {
            settingsManager.setBedtimeInsightsEnabled(it)
            BedtimeReminderScheduler.scheduleOrCancel(context, settingsManager)
        },
        onBedtimeTimeChange = { h, m ->
            settingsManager.setBedtimeTime(h, m)
            BedtimeReminderScheduler.scheduleOrCancel(context, settingsManager)
        },
        onBedtimeLeadChange = {
            settingsManager.setBedtimeLeadMinutes(it)
            BedtimeReminderScheduler.scheduleOrCancel(context, settingsManager)
        },
        onTargetSleepHoursChange = { settingsManager.setTargetSleepHours(it) },
        partnerConfig = partnerConfig,
        partnerSharingManager = activePartnerManager,
        settingsManager = settingsManager,
        onPartnerConfigChange = { activePartnerManager.updateConfig(it) },
        onGeneratePairingKey = { activePartnerManager.generateServerlessChannel() },
        onRevokePartnerSharing = { activePartnerManager.revokePartnerSharing() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreenContent(
    requiredLuxLevel: Float,
    /** Read only in [LuxLevelSetting], so a sensor event doesn't recompose the Scaffold. */
    currentLightLevel: () -> Float,
    onBackClick: () -> Unit,
    onLuxLevelChange: (Float) -> Unit,
    onLuxLevelChangeFinished: () -> Unit,
    monitorDurationMinutes: Int = SettingsManager.DEFAULT_MONITOR_DURATION_MINUTES,
    retriggerDarkMinutes: Int = SettingsManager.DEFAULT_RETRIGGER_DARK_MINUTES,
    onMonitorEnabledChange: (Boolean) -> Unit = {},
    onMonitorDurationChange: (Int) -> Unit = {},
    onRetriggerDarkMinutesChange: (Int) -> Unit = {},
    autoSilenceSeconds: Int = SettingsManager.DEFAULT_AUTO_SILENCE_SECONDS,
    onAutoSilenceSecondsChange: (Int) -> Unit = {},
    fadeInSeconds: Int = SettingsManager.DEFAULT_FADE_IN_SECONDS,
    onFadeInSecondsChange: (Int) -> Unit = {},
    ringingTheme: SettingsManager.RingingTheme = SettingsManager.RingingTheme.AURORA,
    onRingingThemeChange: (SettingsManager.RingingTheme) -> Unit = {},
    appThemeMode: SettingsManager.AppThemeMode = SettingsManager.AppThemeMode.SYSTEM,
    onAppThemeModeChange: (SettingsManager.AppThemeMode) -> Unit = {},
    bedtimeInsightsEnabled: Boolean = true,
    bedtimeHour: Int = SettingsManager.DEFAULT_BEDTIME_HOUR,
    bedtimeMinute: Int = SettingsManager.DEFAULT_BEDTIME_MINUTE,
    bedtimeLeadMinutes: Int = SettingsManager.DEFAULT_BEDTIME_LEAD_MINUTES,
    targetSleepHours: Float = SettingsManager.DEFAULT_TARGET_SLEEP_HOURS,
    onBedtimeInsightsEnabledChange: (Boolean) -> Unit = {},
    onBedtimeTimeChange: (Int, Int) -> Unit = { _, _ -> },
    onBedtimeLeadChange: (Int) -> Unit = {},
    onTargetSleepHoursChange: (Float) -> Unit = {},
    partnerConfig: PartnerSharingConfig = PartnerSharingConfig(),
    partnerSharingManager: PartnerSharingManager? = null,
    settingsManager: SettingsManager? = null,
    onPartnerConfigChange: (PartnerSharingConfig) -> Unit = {},
    onGeneratePairingKey: () -> Unit = {},
    onRevokePartnerSharing: () -> Unit = {},
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back_24px),
                            contentDescription = "Back",
                        )
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.primary,
                    ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier.padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LuxLevelSetting(
                currentValue = requiredLuxLevel,
                currentLightLevel = currentLightLevel,
                onValueChange = onLuxLevelChange,
                onValueChangeFinished = onLuxLevelChangeFinished,
            )
            PostAlarmMonitoringSetting(
                monitorDurationMinutes = monitorDurationMinutes,
                retriggerDarkMinutes = retriggerDarkMinutes,
                onMonitorEnabledChange = onMonitorEnabledChange,
                onMonitorDurationChange = onMonitorDurationChange,
                onRetriggerDarkMinutesChange = onRetriggerDarkMinutesChange,
            )
            WakeAndAppearanceSetting(
                autoSilenceSeconds = autoSilenceSeconds,
                onAutoSilenceSecondsChange = onAutoSilenceSecondsChange,
                fadeInSeconds = fadeInSeconds,
                onFadeInSecondsChange = onFadeInSecondsChange,
                ringingTheme = ringingTheme,
                onRingingThemeChange = onRingingThemeChange,
                appThemeMode = appThemeMode,
                onAppThemeModeChange = onAppThemeModeChange,
            )
            SleepInsightsSetting(
                enabled = bedtimeInsightsEnabled,
                bedtimeHour = bedtimeHour,
                bedtimeMinute = bedtimeMinute,
                leadMinutes = bedtimeLeadMinutes,
                targetHours = targetSleepHours,
                onEnabledChange = onBedtimeInsightsEnabledChange,
                onTimeChange = onBedtimeTimeChange,
                onLeadChange = onBedtimeLeadChange,
                onTargetHoursChange = onTargetSleepHoursChange,
            )
            PartnerSharingSetting(
                config = partnerConfig,
                partnerSharingManager = partnerSharingManager,
                onConfigChange = onPartnerConfigChange,
                onGeneratePairingKey = onGeneratePairingKey,
                onRevokeAll = onRevokePartnerSharing,
            )
            if (settingsManager != null && partnerSharingManager != null) {
                BackupRestoreSetting(
                    settingsManager = settingsManager,
                    partnerSharingManager = partnerSharingManager,
                )
            }
            AboutAndPrivacyCard()
        }
    }
}

@Composable
internal fun LuxLevelSetting(
    currentValue: Float,
    currentLightLevel: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val lux = currentLightLevel()
    val meetsThreshold = lux >= currentValue

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Required Light Level",
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "The minimum light level (in lux) required to turn off the alarm.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            Spacer(modifier = Modifier.height(16.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(
                        containerColor =
                            if (meetsThreshold) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Current Light Level",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${lux.toInt()} lux",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color =
                            if (meetsThreshold) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${SettingsManager.MIN_LUX_LEVEL.toInt()}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Slider(
                    value = currentValue,
                    onValueChange = onValueChange,
                    onValueChangeFinished = onValueChangeFinished,
                    valueRange = SettingsManager.MIN_LUX_LEVEL..SettingsManager.MAX_LUX_LEVEL,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(
                    text = "${SettingsManager.MAX_LUX_LEVEL.toInt()}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "${currentValue.toInt()} lux",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text =
                    if (meetsThreshold) "✓ Current light level meets threshold"
                    else "Current light is below threshold",
                fontSize = 12.sp,
                color =
                    if (meetsThreshold) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                listOf("Dim 30" to 30f, "Room 100" to 100f, "Bright 300" to 300f).forEach {
                    (label, preset) ->
                    FilterChip(
                        selected = currentValue.toInt() == preset.toInt(),
                        onClick = {
                            onValueChange(preset)
                            onValueChangeFinished()
                        },
                        label = { Text(label, fontSize = 12.sp) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun PostAlarmMonitoringSetting(
    monitorDurationMinutes: Int,
    retriggerDarkMinutes: Int,
    onMonitorEnabledChange: (Boolean) -> Unit,
    onMonitorDurationChange: (Int) -> Unit,
    onRetriggerDarkMinutesChange: (Int) -> Unit,
) {
    val isEnabled = monitorDurationMinutes > 0

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Monitor Light After Alarm Off",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text =
                            "Keep checking ambient light after the alarm turns off and ring again if it gets dark.",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                Switch(checked = isEnabled, onCheckedChange = onMonitorEnabledChange)
            }

            if (isEnabled) {
                Spacer(modifier = Modifier.height(16.dp))
                MinuteStepperRow(
                    label = "Monitoring Duration",
                    valueMinutes = monitorDurationMinutes,
                    minMinutes = SettingsManager.MIN_MONITOR_DURATION_MINUTES,
                    maxMinutes = SettingsManager.MAX_MONITOR_DURATION_MINUTES,
                    stepMinutes = 5,
                    onValueChange = onMonitorDurationChange,
                )

                Spacer(modifier = Modifier.height(12.dp))
                MinuteStepperRow(
                    label = "Re-alarm Darkness Delay",
                    valueMinutes = retriggerDarkMinutes,
                    minMinutes = SettingsManager.MIN_RETRIGGER_DARK_MINUTES,
                    maxMinutes = SettingsManager.MAX_RETRIGGER_DARK_MINUTES,
                    stepMinutes = 1,
                    onValueChange = onRetriggerDarkMinutesChange,
                )
            }
        }
    }
}

@Composable
private fun MinuteStepperRow(
    label: String,
    valueMinutes: Int,
    minMinutes: Int,
    maxMinutes: Int,
    stepMinutes: Int,
    onValueChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onValueChange((valueMinutes - stepMinutes).coerceAtLeast(minMinutes)) },
                enabled = valueMinutes > minMinutes,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text("-")
            }
            Text(
                text = "$valueMinutes min",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            OutlinedButton(
                onClick = { onValueChange((valueMinutes + stepMinutes).coerceAtMost(maxMinutes)) },
                enabled = valueMinutes < maxMinutes,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text("+")
            }
        }
    }
}

@Composable
internal fun WakeAndAppearanceSetting(
    autoSilenceSeconds: Int,
    onAutoSilenceSecondsChange: (Int) -> Unit,
    fadeInSeconds: Int,
    onFadeInSecondsChange: (Int) -> Unit,
    ringingTheme: SettingsManager.RingingTheme,
    onRingingThemeChange: (SettingsManager.RingingTheme) -> Unit,
    appThemeMode: SettingsManager.AppThemeMode,
    onAppThemeModeChange: (SettingsManager.AppThemeMode) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Wake Behavior & Appearance",
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            UnitStepperRow(
                label = "Light Hold to Silence",
                value = autoSilenceSeconds,
                unit = "s",
                min = SettingsManager.MIN_AUTO_SILENCE_SECONDS,
                max = SettingsManager.MAX_AUTO_SILENCE_SECONDS,
                step = 1,
                onValueChange = onAutoSilenceSecondsChange,
            )

            UnitStepperRow(
                label = "Gentle Volume Fade-In",
                value = fadeInSeconds,
                unit = "s",
                min = 0,
                max = SettingsManager.MAX_FADE_IN_SECONDS,
                step = 10,
                onValueChange = onFadeInSecondsChange,
            )

            HorizontalDivider()

            Text(
                text = "App Theme",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsManager.AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = appThemeMode == mode,
                        onClick = { onAppThemeModeChange(mode) },
                        label = { Text(mode.displayName) },
                    )
                }
            }

            Text(
                text = "Ringing Screen Theme",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsManager.RingingTheme.entries.forEach { theme ->
                    FilterChip(
                        selected = ringingTheme == theme,
                        onClick = { onRingingThemeChange(theme) },
                        leadingIcon = {
                            Box(
                                modifier =
                                    Modifier.size(12.dp)
                                        .background(Color(theme.colors.first()), CircleShape),
                            )
                        },
                        label = { Text(theme.displayName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun UnitStepperRow(
    label: String,
    value: Int,
    unit: String,
    min: Int,
    max: Int,
    step: Int,
    onValueChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onValueChange((value - step).coerceAtLeast(min)) },
                enabled = value > min,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text("-")
            }
            Text(
                text = "$value $unit",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            OutlinedButton(
                onClick = { onValueChange((value + step).coerceAtMost(max)) },
                enabled = value < max,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text("+")
            }
        }
    }
}

@Composable
internal fun SleepInsightsSetting(
    enabled: Boolean,
    bedtimeHour: Int,
    bedtimeMinute: Int,
    leadMinutes: Int,
    targetHours: Float,
    onEnabledChange: (Boolean) -> Unit,
    onTimeChange: (Int, Int) -> Unit,
    onLeadChange: (Int) -> Unit,
    onTargetHoursChange: (Float) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Sleep & Wake Consistency",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Bedtime reminder & weekly Best Wake Window insights.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }

            if (enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Target Bedtime", fontSize = 14.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { onTimeChange((bedtimeHour + 23) % 24, bedtimeMinute) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("-")
                        }
                        Text(
                            text = String.format(Locale.US, "%02d:%02d", bedtimeHour, bedtimeMinute),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        OutlinedButton(
                            onClick = { onTimeChange((bedtimeHour + 1) % 24, bedtimeMinute) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("+")
                        }
                    }
                }
                UnitStepperRow(
                    label = "Reminder Before Bed",
                    value = leadMinutes,
                    unit = "min",
                    min = 0,
                    max = 60,
                    step = 5,
                    onValueChange = onLeadChange,
                )
                UnitStepperRow(
                    label = "Sleep Goal",
                    value = targetHours.toInt(),
                    unit = "h",
                    min = 5,
                    max = 10,
                    step = 1,
                    onValueChange = { onTargetHoursChange(it.toFloat()) },
                )
            }
        }
    }
}

@Composable
internal fun PartnerSharingSetting(
    config: PartnerSharingConfig,
    partnerSharingManager: PartnerSharingManager? = null,
    onConfigChange: (PartnerSharingConfig) -> Unit,
    onGeneratePairingKey: () -> Unit,
    onRevokeAll: () -> Unit,
) {
    val context = LocalContext.current
    val partners = config.activePartners()
    var selectedIdx by remember(partners.size) { mutableIntStateOf(0) }
    val selectedPartner = partners.getOrNull(selectedIdx.coerceIn(0, (partners.size - 1).coerceAtLeast(0)))
    var showQrDialog by remember { mutableStateOf(false) }

    val qrScannerLauncher =
        rememberLauncherForActivityResult(ScanContract()) { result ->
            val contents = result.contents ?: return@rememberLauncherForActivityResult
            val parsed = QrCodeHelper.decodePairingQr(contents)
            if (parsed != null && partnerSharingManager?.pairFromQrPayload(parsed) == true) {
                android.widget.Toast.makeText(
                        context,
                        "Paired with ${parsed.name} via QR!",
                        android.widget.Toast.LENGTH_SHORT,
                    )
                    .show()
            } else {
                android.widget.Toast.makeText(
                        context,
                        "Invalid Lux Alarm QR code",
                        android.widget.Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Accountability Partners (${partners.size}/${PartnerSharingManager.MAX_PARTNERS})",
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Encrypted Internet Push Alerts", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Serverless AES-256-GCM alerts to up to 3 partners.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                Switch(
                    checked = config.pushEnabled,
                    onCheckedChange = { onConfigChange(config.copy(pushEnabled = it)) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Partner Receiver Mode", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Listen for partner's encrypted alerts and show notifications.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                Switch(
                    checked = config.receiverEnabled,
                    onCheckedChange = { enabled ->
                        onConfigChange(config.copy(receiverEnabled = enabled))
                        val svcIntent =
                            Intent(context, PartnerAlertReceiverService::class.java)
                        if (enabled) {
                            androidx.core.content.ContextCompat.startForegroundService(
                                context,
                                svcIntent,
                            )
                        } else {
                            context.stopService(svcIntent)
                        }
                    },
                )
            }

            if (config.pushEnabled || config.receiverEnabled) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    partners.forEachIndexed { idx, p ->
                        FilterChip(
                            selected = idx == selectedIdx,
                            onClick = { selectedIdx = idx },
                            label = { Text(p.name) },
                        )
                    }
                    if (partners.size < PartnerSharingManager.MAX_PARTNERS) {
                        OutlinedButton(onClick = onGeneratePairingKey) {
                            Text("+ Add Partner")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            if (selectedPartner == null) onGeneratePairingKey()
                            showQrDialog = true
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Show QR")
                    }
                    OutlinedButton(
                        onClick = {
                            val opts =
                                ScanOptions().apply {
                                    setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    setPrompt("Scan partner's Lux Alarm QR code")
                                    setBeepEnabled(false)
                                }
                            qrScannerLauncher.launch(opts)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Scan QR")
                    }
                }

                if (selectedPartner != null) {
                    OutlinedTextField(
                        value = selectedPartner.relayUrl,
                        onValueChange = { url ->
                            val updatedList =
                                partners.map {
                                    if (it.id == selectedPartner.id) it.copy(relayUrl = url) else it
                                }
                            onConfigChange(config.copy(partners = updatedList))
                        },
                        label = { Text("${selectedPartner.name} Relay URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectedPartner.pairingKeyBase64,
                        onValueChange = { key ->
                            val updatedList =
                                partners.map {
                                    if (it.id == selectedPartner.id) it.copy(pairingKeyBase64 = key)
                                    else it
                                }
                            onConfigChange(config.copy(partners = updatedList))
                        },
                        label = { Text("${selectedPartner.name} AES-256 Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val intent =
                                    partnerSharingManager?.buildSharePairingIntent(selectedPartner)
                                if (intent != null) {
                                    context.startActivity(
                                        Intent.createChooser(intent, "Share Pairing Info"),
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Share")
                        }
                        OutlinedButton(
                            onClick = {
                                kotlinx.coroutines.CoroutineScope(AppContainer.ioDispatcher).launch {
                                    val code =
                                        partnerSharingManager?.sendEncryptedPartnerAlert(
                                            eventType = "TEST_ALERT",
                                            alarmLabel = "Test",
                                            lux = 100f,
                                            streakDays = 1,
                                            forceSend = true,
                                        )
                                    withContext(Dispatchers.Main) {
                                        android.widget.Toast.makeText(
                                                context,
                                                if (code != null && code in 200..299)
                                                    "Test alert sent (HTTP $code)"
                                                else "Test alert failed (${code ?: "error"})",
                                                android.widget.Toast.LENGTH_SHORT,
                                            )
                                            .show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Test Alert")
                        }
                        TextButton(
                            onClick = { partnerSharingManager?.removePartner(selectedPartner.id) },
                        ) {
                            Text("Remove", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                HorizontalDivider()

                PartnerToggleRow(
                    label = "Delayed Escalation Alert",
                    checked = config.escalationEnabled,
                    onCheckedChange = { onConfigChange(config.copy(escalationEnabled = it)) },
                )
                if (config.escalationEnabled) {
                    UnitStepperRow(
                        label = "Escalate If Still Asleep After",
                        value = config.escalationDelayMinutes,
                        unit = "min",
                        min = 3,
                        max = 30,
                        step = 1,
                        onValueChange = {
                            onConfigChange(config.copy(escalationDelayMinutes = it))
                        },
                    )
                }

                PartnerToggleRow(
                    label = "Alert on Wake Confirmed",
                    checked = config.alertOnWake,
                    onCheckedChange = { onConfigChange(config.copy(alertOnWake = it)) },
                )
                PartnerToggleRow(
                    label = "Alert on Darkness Relapse",
                    checked = config.alertOnRelapse,
                    onCheckedChange = { onConfigChange(config.copy(alertOnRelapse = it)) },
                )
                PartnerToggleRow(
                    label = "Alert on Manual Dismissal",
                    checked = config.alertOnManual,
                    onCheckedChange = { onConfigChange(config.copy(alertOnManual = it)) },
                )
                PartnerToggleRow(
                    label = "Include Alarm Label",
                    checked = config.includeLabel,
                    onCheckedChange = { onConfigChange(config.copy(includeLabel = it)) },
                )

                TextButton(onClick = onRevokeAll, modifier = Modifier.align(Alignment.End)) {
                    Text("Revoke All Partners", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (showQrDialog && selectedPartner != null) {
        val qrPayload =
            remember(selectedPartner) {
                QrCodeHelper.encodePairingQr(
                    name = selectedPartner.name,
                    relayUrl = selectedPartner.relayUrl,
                    publicKeyBase64 = selectedPartner.myPublicKeyBase64,
                    sharedKeyBase64 = selectedPartner.pairingKeyBase64,
                )
            }
        val qrBitmap = remember(qrPayload) { QrCodeHelper.generateQrBitmap(qrPayload, 512) }
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text("Scan to Pair (${selectedPartner.name})") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Partner pairing QR code",
                        modifier = Modifier.size(220.dp),
                    )
                    Text(
                        text = "Have your partner open Lux Alarm Settings → Scan QR.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) { Text("Done") }
            },
        )
    }
}

@Composable
internal fun BackupRestoreSetting(
    settingsManager: SettingsManager,
    partnerSharingManager: PartnerSharingManager,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }

    val openBackupLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val bytes =
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes != null) {
                pendingRestoreBytes = bytes
            }
        }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Encrypted Backup & Restore",
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Export or restore all alarms, settings, partners, and wake-up stats in an AES-256 encrypted file.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { showExportDialog = true }, modifier = Modifier.weight(1f)) {
                    Text("Export Backup")
                }
                OutlinedButton(
                    onClick = { openBackupLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Restore")
                }
            }
        }
    }

    if (showExportDialog) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Encrypt Backup") },
            text = {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Backup password (min 4 chars)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (password.length < 4) return@TextButton
                        showExportDialog = false
                        scope.launch(Dispatchers.IO) {
                            try {
                                val file =
                                    BackupManager.exportToCacheFile(
                                        context,
                                        AppContainer.repository,
                                        settingsManager,
                                        partnerSharingManager,
                                        password,
                                    )
                                val uri =
                                    FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file,
                                    )
                                val share =
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "application/octet-stream"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                withContext(Dispatchers.Main) {
                                    context.startActivity(
                                        Intent.createChooser(share, "Save Encrypted Backup"),
                                    )
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                            context,
                                            "Backup failed: ${e.message}",
                                            android.widget.Toast.LENGTH_LONG,
                                        )
                                        .show()
                                }
                            }
                        }
                    },
                ) {
                    Text("Export")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("Cancel") }
            },
        )
    }

    pendingRestoreBytes?.let { bytes ->
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingRestoreBytes = null },
            title = { Text("Restore Backup") },
            text = {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Enter backup password") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRestoreBytes = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                val res =
                                    BackupManager.restoreFromEncryptedBytes(
                                        bytes,
                                        password,
                                        AppContainer.repository,
                                        settingsManager,
                                        partnerSharingManager,
                                    )
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                            context,
                                            "Restored ${res.alarmsCount} alarms & ${res.statsCount} stats!",
                                            android.widget.Toast.LENGTH_LONG,
                                        )
                                        .show()
                                }
                            } catch (_: Exception) {
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                            context,
                                            "Wrong password or invalid backup file",
                                            android.widget.Toast.LENGTH_LONG,
                                        )
                                        .show()
                                }
                            }
                        }
                    },
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreBytes = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun AboutAndPrivacyCard() {
    var showPrivacyDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Privacy & Permissions",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Offline-first · No ads · E2E encrypted sharing",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            OutlinedButton(onClick = { showPrivacyDialog = true }) {
                Text("Privacy Policy")
            }
        }
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Lux Alarm Privacy Policy") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "• All alarms, settings, and wake-up analytics are stored locally on your device.",
                        fontSize = 13.sp,
                    )
                    Text(
                        "• Ambient light readings are processed locally and never sent to any ad or analytics server.",
                        fontSize = 13.sp,
                    )
                    Text(
                        "• Camera permission is used only for scanning partner pairing QR codes.",
                        fontSize = 13.sp,
                    )
                    Text(
                        "• Partner alerts are encrypted locally with AES-256-GCM before leaving your device.",
                        fontSize = 13.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun PartnerToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
