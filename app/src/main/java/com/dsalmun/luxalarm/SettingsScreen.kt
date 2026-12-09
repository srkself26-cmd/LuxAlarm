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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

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
    partnerSharingManager: PartnerSharingManager = AppContainer.partnerSharingManager,
    currentLightLevel: () -> Float = rememberLightSensorState().let { state -> { state.value } },
) {
    val requiredLuxLevel by settingsManager.requiredLuxLevel.collectAsState()
    val monitorDurationMinutes by settingsManager.monitorDurationMinutes.collectAsState()
    val retriggerDarkMinutes by settingsManager.retriggerDarkMinutes.collectAsState()
    val partnerConfig by partnerSharingManager.config.collectAsState()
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
        partnerConfig = partnerConfig,
        onPartnerConfigChange = { partnerSharingManager.updateConfig(it) },
        onGeneratePairingKey = { partnerSharingManager.generateServerlessChannel() },
        onRevokePartnerSharing = { partnerSharingManager.revokePartnerSharing() },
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
    partnerConfig: PartnerSharingConfig = PartnerSharingConfig(),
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
            PartnerSharingSetting(
                config = partnerConfig,
                onConfigChange = onPartnerConfigChange,
                onGeneratePairingKey = onGeneratePairingKey,
                onRevokeAll = onRevokePartnerSharing,
            )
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
internal fun PartnerSharingSetting(
    config: PartnerSharingConfig,
    onConfigChange: (PartnerSharingConfig) -> Unit,
    onGeneratePairingKey: () -> Unit,
    onRevokeAll: () -> Unit,
) {
    val context = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Accountability Partner Alerts",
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
                        "Serverless AES-256-GCM encrypted alerts over ntfy.sh or any HTTPS webhook.",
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
                            android.content.Intent(
                                context,
                                PartnerAlertReceiverService::class.java,
                            )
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
                Button(onClick = onGeneratePairingKey, modifier = Modifier.fillMaxWidth()) {
                    Text("Generate Secure ntfy.sh Channel & ECDH Key")
                }
                OutlinedTextField(
                    value = config.relayUrl,
                    onValueChange = { onConfigChange(config.copy(relayUrl = it)) },
                    label = { Text("HTTPS Relay URL (e.g. https://ntfy.sh/...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = config.myPublicKeyBase64,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("My ECDH Public Key (share with partner)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                var peerKeyInput by remember(config.peerPublicKeyBase64) {
                    mutableStateOf(config.peerPublicKeyBase64)
                }
                OutlinedTextField(
                    value = peerKeyInput,
                    onValueChange = { peerKeyInput = it },
                    label = { Text("Partner ECDH Public Key (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (peerKeyInput.isNotBlank() && peerKeyInput != config.peerPublicKeyBase64) {
                    OutlinedButton(
                        onClick = {
                            val ok = AppContainer.partnerSharingManager.completeEcdhPairing(peerKeyInput)
                            android.widget.Toast.makeText(
                                    context,
                                    if (ok) "ECDH shared secret derived!"
                                    else "Invalid partner public key",
                                    android.widget.Toast.LENGTH_SHORT,
                                )
                                .show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Derive ECDH Shared Key")
                    }
                }
                OutlinedTextField(
                    value = config.pairingKeyBase64,
                    onValueChange = { onConfigChange(config.copy(pairingKeyBase64 = it)) },
                    label = { Text("Shared 256-bit AES Key (Base64)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val intent = AppContainer.partnerSharingManager.buildSharePairingIntent()
                            context.startActivity(
                                android.content.Intent.createChooser(intent, "Share Pairing Info"),
                            )
                        },
                        enabled = config.relayUrl.isNotBlank() && config.pairingKeyBase64.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Share Pairing")
                    }
                    OutlinedButton(
                        onClick = {
                            kotlinx.coroutines.CoroutineScope(AppContainer.ioDispatcher).launch {
                                val code =
                                    AppContainer.partnerSharingManager.sendEncryptedPartnerAlert(
                                        eventType = "TEST_ALERT",
                                        alarmLabel = "Test",
                                        lux = 100f,
                                        streakDays = 1,
                                        forceSend = true,
                                    )
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                            context,
                                            if (code != null && code in 200..299)
                                                "Test alert sent (HTTP $code)"
                                            else "Test alert failed (${code ?: "network error"})",
                                            android.widget.Toast.LENGTH_SHORT,
                                        )
                                        .show()
                                }
                            }
                        },
                        enabled = config.relayUrl.isNotBlank() && config.pairingKeyBase64.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Test Alert")
                    }
                }

                HorizontalDivider()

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
                    Text("Revoke Partner Sharing", color = MaterialTheme.colorScheme.error)
                }
            }
        }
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
