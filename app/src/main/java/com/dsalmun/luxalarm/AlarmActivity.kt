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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dsalmun.luxalarm.ui.theme.LuxAlarmTheme
import java.text.SimpleDateFormat
import java.util.*

class AlarmActivity : ComponentActivity(), SensorEventListener {

    private var alarmId: Int = -1
    private var alarmLabel by mutableStateOf("")
    private var alarmSubLabel by mutableStateOf("")
    private lateinit var sensorManager: SensorManager
    private var lightSensor: Sensor? = null
    private var currentLightLevel by mutableFloatStateOf(0f)
    private var requiredLightLevel by mutableFloatStateOf(SettingsManager.DEFAULT_LUX_LEVEL)
    private var now by mutableStateOf(Date())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The background is always a dark gradient, whatever the system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    /* block back press while alarm is ringing */
                }
            },
        )

        alarmId = intent.getIntExtra("alarm_id", -1)
        alarmLabel =
            intent.getStringExtra("alarm_label")?.takeIf { it.isNotBlank() }
                ?: AlarmService.activeRingingLabel
        alarmSubLabel =
            intent.getStringExtra("alarm_sub_label")?.takeIf { it.isNotBlank() }
                ?: AlarmService.activeRingingSubLabel
        requiredLightLevel = AppContainer.settingsManager.getRequiredLuxLevel()
        val ringingTheme = AppContainer.settingsManager.getRingingTheme()
        val autoSilenceSeconds = AppContainer.settingsManager.getAutoSilenceSeconds()
        setupScreenWake()
        setupLightSensor()

        setContent {
            LuxAlarmTheme {
                AlarmRingingScreen(
                    currentLightLevel = { currentLightLevel },
                    requiredLightLevel = requiredLightLevel,
                    now = now,
                    alarmLabel = alarmLabel,
                    alarmSubLabel = alarmSubLabel,
                    ringingTheme = ringingTheme,
                    autoSilenceSeconds = autoSilenceSeconds,
                    onStopAlarm = { stopAlarm() },
                )
            }
        }
        setupFullscreen()
    }

    /** singleInstance: tapping the notification while this is open delivers its intent here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        alarmId = intent.getIntExtra("alarm_id", alarmId)
        alarmLabel =
            intent.getStringExtra("alarm_label")?.takeIf { it.isNotBlank() }
                ?: AlarmService.activeRingingLabel
        alarmSubLabel =
            intent.getStringExtra("alarm_sub_label")?.takeIf { it.isNotBlank() }
                ?: AlarmService.activeRingingSubLabel
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        isVolumeKey(keyCode) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        isVolumeKey(keyCode) || super.onKeyUp(keyCode, event)

    private fun isVolumeKey(keyCode: Int) =
        keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE

    private val clockReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now = Date()
            }
        }

    private val alarmSilencedReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                finish()
            }
        }

    override fun onStart() {
        super.onStart()
        now = Date()
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
        ContextCompat.registerReceiver(
            this,
            clockReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ContextCompat.registerReceiver(
            this,
            alarmSilencedReceiver,
            IntentFilter(AlarmService.ACTION_ALARM_SILENCED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStop() {
        unregisterReceiver(alarmSilencedReceiver)
        unregisterReceiver(clockReceiver)
        super.onStop()
    }

    private fun setupLightSensor() {
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    }

    override fun onResume() {
        super.onResume()
        lightSensor?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_LIGHT) {
            currentLightLevel = event.values[0]
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    private fun setupScreenWake() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** The compat controller also covers API 28-29, which the platform one does not. */
    private fun setupFullscreen() {
        window.decorView.post {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.statusBars())
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    private fun stopAlarm() {
        val stopIntent =
            Intent(this, AlarmService::class.java).apply {
                action = AlarmService.ACTION_STOP_ALARM
                putExtra("alarm_id", alarmId)
            }
        startService(stopIntent)
        finish()
    }
}

private val AlarmBackground =
    Brush.verticalGradient(
        listOf(
            Color(0xFF6366F1), // Soft indigo
            Color(0xFF8B5CF6), // Soft purple
            Color(0xFFA855F7), // Light purple
        ),
    )

/** [currentLightLevel] is read lazily: the sensor fires many times a second. */
@Composable
fun AlarmRingingScreen(
    currentLightLevel: () -> Float,
    requiredLightLevel: Float,
    onStopAlarm: () -> Unit,
    now: Date = remember { Date() },
    alarmLabel: String = "",
    alarmSubLabel: String = "",
    ringingTheme: SettingsManager.RingingTheme = SettingsManager.RingingTheme.AURORA,
    autoSilenceSeconds: Int = SettingsManager.DEFAULT_AUTO_SILENCE_SECONDS,
) {
    val isButtonEnabled by
        remember(currentLightLevel, requiredLightLevel) {
            derivedStateOf { currentLightLevel() >= requiredLightLevel }
        }
    val backgroundBrush =
        remember(ringingTheme) {
            Brush.verticalGradient(ringingTheme.colors.map { Color(it) })
        }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(brush = backgroundBrush),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxHeight < COMPACT_HEIGHT
        // The only control that stops the alarm must never end up under a bar or off screen.
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TimeDisplay(now, compact)
            if (alarmLabel.isNotBlank() || alarmSubLabel.isNotBlank()) {
                Spacer(modifier = Modifier.height(if (compact) 12.dp else 24.dp))
                AlarmLabelDisplay(alarmLabel, alarmSubLabel, compact)
            }
            Spacer(modifier = Modifier.height(if (compact) 16.dp else 40.dp))
            LightSensorIndicator(
                currentLightLevel,
                requiredLightLevel,
                isButtonEnabled,
                autoSilenceSeconds,
                compact,
            )
            AlarmControlButton(isButtonEnabled, onStopAlarm)
        }
    }
}

@Composable
private fun AlarmLabelDisplay(alarmLabel: String, alarmSubLabel: String, compact: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth(0.88f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (alarmLabel.isNotBlank()) {
            Text(
                text = alarmLabel,
                fontSize = if (compact) 26.sp else 34.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = if (compact) 32.sp else 40.sp,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
        if (alarmSubLabel.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = alarmSubLabel,
                fontSize = if (compact) 16.sp else 20.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

private val COMPACT_HEIGHT = 520.dp

@Composable
private fun TimeDisplay(now: Date, compact: Boolean) {
    val locale = LocalLocale.current.platformLocale
    val currentTime = remember(now) { SimpleDateFormat("HH:mm", locale).format(now) }
    val currentDate = remember(now) { SimpleDateFormat("EEEE, MMMM dd", locale).format(now) }
    val greeting = remember(now) { getTimeBasedGreeting(now) }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = greeting,
            fontSize = if (compact) 24.sp else 32.sp,
            fontWeight = FontWeight.Light,
            color = Color.White.copy(alpha = 0.9f),
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(if (compact) 4.dp else 8.dp))

        Text(
            text = currentDate,
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
            color = Color.White.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(if (compact) 8.dp else 32.dp))

        Text(
            text = currentTime,
            fontSize = if (compact) 48.sp else 64.sp,
            fontWeight = FontWeight.Light,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LightSensorIndicator(
    currentLightLevel: () -> Float,
    requiredLightLevel: Float,
    isButtonEnabled: Boolean,
    autoSilenceSeconds: Int,
    compact: Boolean,
) {
    val lux by remember(currentLightLevel) { derivedStateOf { currentLightLevel().toInt() } }
    val progress by
        remember(currentLightLevel, requiredLightLevel) {
            derivedStateOf {
                (currentLightLevel() / requiredLightLevel.coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }
    Card(
        modifier = Modifier.fillMaxWidth(0.84f).padding(bottom = if (compact) 12.dp else 24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Light Level",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.75f),
            )
            Text(
                text = "$lux lx",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = if (isButtonEnabled) Color(0xFF10B981) else Color.White,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (isButtonEnabled) Color(0xFF10B981) else Color.White,
                trackColor = Color.White.copy(alpha = 0.25f),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text =
                    if (isButtonEnabled)
                        "Bright enough! Auto-silencing after ${autoSilenceSeconds}s..."
                    else "Need ${requiredLightLevel.toInt()} lx minimum",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
            if (!isButtonEnabled) {
                Text(
                    text = "Go to a brighter area to turn off alarm",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AlarmControlButton(isButtonEnabled: Boolean, onStopAlarm: () -> Unit) {
    ElevatedButton(
        onClick = onStopAlarm,
        enabled = isButtonEnabled,
        modifier = Modifier.fillMaxWidth(0.6f).height(56.dp),
        shape = RoundedCornerShape(28.dp),
        colors =
            ButtonDefaults.elevatedButtonColors(
                containerColor =
                    if (isButtonEnabled) Color.White.copy(alpha = 0.95f)
                    else Color.Gray.copy(alpha = 0.5f),
                contentColor =
                    if (isButtonEnabled) Color(0xFF6366F1) else Color.White.copy(alpha = 0.6f),
                disabledContainerColor = Color.Gray.copy(alpha = 0.3f),
                disabledContentColor = Color.White.copy(alpha = 0.4f),
            ),
        elevation =
            ButtonDefaults.elevatedButtonElevation(
                defaultElevation = if (isButtonEnabled) 8.dp else 2.dp,
                pressedElevation = if (isButtonEnabled) 12.dp else 2.dp,
                disabledElevation = 0.dp,
            ),
    ) {
        Text(
            text = if (isButtonEnabled) "Turn Off Alarm" else "Need More Light",
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun getTimeBasedGreeting(now: Date): String {
    val calendar = Calendar.getInstance().apply { time = now }
    val hour = calendar[Calendar.HOUR_OF_DAY]

    return when (hour) {
        in 5..11 -> "Good Morning"
        in 12..17 -> "Good Afternoon"
        in 18..21 -> "Good Evening"
        else -> "Time to Wake Up" // Late night/early morning (22-4)
    }
}
