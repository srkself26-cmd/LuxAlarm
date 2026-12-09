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

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.dsalmun.luxalarm.data.AlarmStatEvent
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class AlarmService : Service(), SensorEventListener {
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var alarmStopped = false
    private var forcedAlarmVolume: Int? = null
    private var alarmVolumeWatcher: ContentObserver? = null
    private val prepareDeadlines = Handler(Looper.getMainLooper())
    private val monitoringHandler = Handler(Looper.getMainLooper())
    private val fadeHandler = Handler(Looper.getMainLooper())
    private var latestStartId = 0

    private var activeAlarmId = -1
    private var activeRingtoneUri: String? = null
    private var activeVolume = 1f
    private var activeVibrationEnabled = true
    private var activeLabel = ""
    private var activeSubLabel = ""
    private var activeIsRepeating = false

    private var sessionStartedAtMillis = 0L
    private var firstSilencedAtMillis: Long? = null
    private var firstSilenceLux = 0f
    private var firstDismissalMethod: String? = null
    private var retriggerCount = 0
    private var lastKnownLux = 0f

    private var sensorManager: SensorManager? = null
    private var lightSensor: Sensor? = null
    private var monitoringStarted = false
    private var autoSilenceScheduled = false
    private var retriggerScheduled = false
    private var monitoringWakeLock: PowerManager.WakeLock? = null

    private val autoSilenceRunnable = Runnable {
        autoSilenceScheduled = false
        if (!alarmStopped && !isSilenced) {
            onAutoSilenceTriggered()
        }
    }

    private val retriggerRunnable = Runnable {
        retriggerScheduled = false
        if (!alarmStopped && isSilenced) {
            onRetriggerTriggered()
        }
    }

    private val monitoringEndRunnable = Runnable {
        if (!alarmStopped) {
            stopAlarm()
        }
    }

    private val escalationRunnable = Runnable {
        if (!alarmStopped && !isSilenced) {
            CoroutineScope(AppContainer.ioDispatcher).launch {
                val summary =
                    runCatching {
                        StatsCalculator.summarize(AppContainer.repository.getAllStatsSnapshot())
                    }.getOrNull()
                AppContainer.getPartnerSharingManagerOrNull()?.sendEncryptedPartnerAlert(
                    eventType = "ESCALATION_UNRESPONSIVE",
                    alarmLabel = activeLabel.ifBlank { activeSubLabel },
                    lux = lastKnownLux,
                    streakDays = summary?.currentStreakDays ?: 0,
                )
            }
        }
    }

    companion object {
        const val ACTION_STOP_ALARM = "com.dsalmun.luxalarm.STOP_ALARM"
        const val ACTION_ALARM_SILENCED = "com.dsalmun.luxalarm.ALARM_SILENCED"
        internal const val ALARM_CHANNEL_ID = "alarm_channel_id"
        const val ALARM_NOTIFICATION_ID = 1001

        /** prepareAsync never times out, and a stalled provider would otherwise never fall back. */
        private const val PREPARE_TIMEOUT_MS = 20_000L
        internal const val AUTO_SILENCE_BRIGHT_MS = 3_000L
        internal const val RETRIGGER_DARK_MS = 2 * 60_000L
        internal const val MONITORING_DURATION_MS = 30 * 60_000L
        private const val MONITORING_WAKE_LOCK_TIMEOUT_MS = 35 * 60_000L

        /** Read from receivers' IO coroutines, so writes on the main thread must be visible. */
        @Volatile
        var isRunning = false
            @VisibleForTesting internal set

        @Volatile
        var isSilenced = false
            @VisibleForTesting internal set

        @Volatile
        var activeRingingLabel: String = ""
            @VisibleForTesting internal set

        @Volatile
        var activeRingingSubLabel: String = ""
            @VisibleForTesting internal set
    }

    /** Started, never bound: the alarm outlives any client, so there is nothing to bind to. */
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        return when (intent?.action) {
            ACTION_STOP_ALARM -> {
                stopAlarm()
                START_NOT_STICKY
            }
            else -> {
                val alarmId = intent?.getIntExtra("alarm_id", -1) ?: -1
                val ringtoneUri = intent?.getStringExtra("ringtone_uri")
                val volume = intent?.getFloatExtra("volume", 1f) ?: 1f
                val vibrationEnabled = intent?.getBooleanExtra("vibration_enabled", true) ?: true
                val alarmLabel = intent?.getStringExtra("alarm_label").orEmpty()
                val alarmSubLabel = intent?.getStringExtra("alarm_sub_label").orEmpty()
                val isRepeating = intent?.getBooleanExtra("is_repeating", false) ?: false
                startAlarm(
                    alarmId,
                    ringtoneUri,
                    volume,
                    vibrationEnabled,
                    alarmLabel,
                    alarmSubLabel,
                    isRepeating,
                )
                START_STICKY
            }
        }
    }

    private fun startAlarm(
        alarmId: Int,
        ringtoneUri: String?,
        volume: Float,
        vibrationEnabled: Boolean,
        alarmLabel: String = "",
        alarmSubLabel: String = "",
        isRepeating: Boolean = false,
    ) {
        alarmStopped = false
        isRunning = true
        isSilenced = false
        monitoringStarted = false
        autoSilenceScheduled = false
        retriggerScheduled = false
        monitoringHandler.removeCallbacksAndMessages(null)

        activeAlarmId = alarmId
        activeRingtoneUri = ringtoneUri
        activeVolume = volume
        activeVibrationEnabled = vibrationEnabled
        activeLabel = alarmLabel
        activeSubLabel = alarmSubLabel
        activeIsRepeating = isRepeating
        activeRingingLabel = alarmLabel
        activeRingingSubLabel = alarmSubLabel

        sessionStartedAtMillis = System.currentTimeMillis()
        firstSilencedAtMillis = null
        firstSilenceLux = 0f
        firstDismissalMethod = null
        retriggerCount = 0
        lastKnownLux = 0f

        val audioAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()

        // Notification, ringtone and vibration are started independently so they also fail
        // independently: whatever survives is all that stands between the user and a missed alarm.
        independently("show the alarm notification") {
            createNotificationChannel()
            val notification = buildAlarmNotification(alarmId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    ALARM_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
                )
            } else {
                startForeground(ALARM_NOTIFICATION_ID, notification)
            }
        }
        independently("play the ringtone", onFailure = AlarmStartWakeLock::release) {
            startRingtone(ringtoneUri, volume, audioAttrs)
        }
        if (vibrationEnabled) {
            independently("vibrate") { startVibration(audioAttrs) }
        }
        independently("monitor the light sensor") { startLightSensorMonitoring() }
        independently("schedule partner escalation") { scheduleEscalationAlert() }
    }

    private fun scheduleEscalationAlert() {
        val partnerManager = AppContainer.getPartnerSharingManagerOrNull() ?: return
        val cfg = partnerManager.getConfig()
        if (cfg.pushEnabled && cfg.escalationEnabled) {
            val delayMs = cfg.escalationDelayMinutes.coerceIn(3, 30) * 60_000L
            monitoringHandler.postDelayed(escalationRunnable, delayMs)
        }
    }

    /** Runs one alarm signal, swallowing a failure so the others still get their turn. */
    private fun independently(
        signal: String,
        onFailure: () -> Unit = {},
        startSignal: () -> Unit,
    ) {
        try {
            startSignal()
        } catch (e: Exception) {
            // A failed notification means startForeground was never called, and the system kills
            // the service a few seconds later: the log is what ties that crash to its cause.
            Log.e("AlarmService", "Alarm failed to $signal", e)
            onFailure()
        }
    }

    private fun startRingtone(ringtoneUri: String?, volume: Float, audioAttrs: AudioAttributes) {
        // Audio focus keeps the system from ducking or stopping the alarm.
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioFocusRequest =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(audioAttrs)
                .build()
        audioManager?.requestAudioFocus(audioFocusRequest!!)

        overrideAlarmStreamVolume(volume)
        val playerVolume = if (forcedAlarmVolume != null) 1f else volume.coerceIn(0f, 1f)

        val defaultAlarmUri: Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val candidates = listOfNotNull(ringtoneUri?.toUri(), defaultAlarmUri).distinct()
        playFirstWorking(candidates, audioAttrs, playerVolume)
    }

    private fun overrideAlarmStreamVolume(volume: Float) {
        val audioManager = audioManager ?: return
        val alreadyRemembered = AppContainer.repository.rememberedDeviceAlarmVolume() != null
        try {
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val index =
                (volume.coerceIn(0f, 1f) * maxVolume).roundToInt().let {
                    if (volume > 0f) it.coerceAtLeast(1) else it
                }
            if (!alreadyRemembered) {
                AppContainer.repository.rememberDeviceAlarmVolume(
                    audioManager.getStreamVolume(AudioManager.STREAM_ALARM),
                )
            }
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, index, 0)
            if (audioManager.getStreamVolume(AudioManager.STREAM_ALARM) != index) {
                Log.w("AlarmService", "The device kept its own alarm stream volume")
                if (!alreadyRemembered) AppContainer.repository.forgetDeviceAlarmVolume()
                forcedAlarmVolume = null
                return
            }
            forcedAlarmVolume = index
            watchForVolumeChanges()
        } catch (e: Exception) {
            Log.w("AlarmService", "Failed to override the alarm stream volume", e)
            if (!alreadyRemembered) AppContainer.repository.forgetDeviceAlarmVolume()
            forcedAlarmVolume = null
        }
    }

    private fun watchForVolumeChanges() {
        val audioManager = audioManager ?: return
        val watcher =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    val forced = forcedAlarmVolume ?: return
                    try {
                        if (audioManager.getStreamVolume(AudioManager.STREAM_ALARM) == forced)
                            return
                        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, forced, 0)
                    } catch (e: Exception) {
                        Log.w("AlarmService", "Failed to hold the alarm stream volume", e)
                    }
                }
            }
        alarmVolumeWatcher = watcher
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, watcher)
    }

    private fun restoreAlarmStreamVolume() {
        val audioManager = audioManager ?: getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val previousVolume = AppContainer.repository.rememberedDeviceAlarmVolume()
        AppContainer.repository.forgetDeviceAlarmVolume()
        forcedAlarmVolume = null
        alarmVolumeWatcher?.let { contentResolver.unregisterContentObserver(it) }
        alarmVolumeWatcher = null
        if (audioManager == null || previousVolume == null) return
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0)
        } catch (e: Exception) {
            Log.w("AlarmService", "Failed to restore the alarm stream volume", e)
        }
    }

    /** [audioAttrs] is only read on pre-Tiramisu devices. */
    private fun startVibration(audioAttrs: AudioAttributes) {
        vibrator =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(VIBRATOR_SERVICE) as Vibrator
            }

        val vibrationPattern = longArrayOf(0, 1000, 500, 1000, 500)
        val vibrationEffect = VibrationEffect.createWaveform(vibrationPattern, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val vibrationAttrs =
                VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build()
            vibrator?.vibrate(vibrationEffect, vibrationAttrs)
        } else {
            @Suppress("DEPRECATION") vibrator?.vibrate(vibrationEffect, audioAttrs)
        }
    }

    /**
     * Falls back down [uris] on any failure, so a missing custom ringtone still leaves the default
     * ringing. Prepared asynchronously so a slow provider can't stall the alarm screen.
     */
    private fun playFirstWorking(uris: List<Uri>, audioAttrs: AudioAttributes, volume: Float) {
        val uri = uris.firstOrNull()
        if (uri == null) {
            Log.e("AlarmService", "No alarm audio could be played")
            AlarmStartWakeLock.release()
            return
        }
        val player = MediaPlayer()
        // Assigned before preparing so stopAlarm() can release a player still preparing.
        mediaPlayer = player
        fun fallBack() {
            if (mediaPlayer !== player) return
            prepareDeadlines.removeCallbacksAndMessages(player)
            player.release()
            mediaPlayer = null
            if (!alarmStopped) playFirstWorking(uris.drop(1), audioAttrs, volume)
        }
        try {
            player.setDataSource(applicationContext, uri)
            player.setAudioAttributes(audioAttrs)
            val fadeSeconds = AppContainer.settingsManager.getFadeInSeconds()
            val initialVol = if (fadeSeconds > 0) (volume * 0.08f).coerceAtLeast(0.05f) else volume
            player.setVolume(initialVol, initialVol)
            player.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            player.isLooping = true
            player.setOnPreparedListener { prepared ->
                prepareDeadlines.removeCallbacksAndMessages(prepared)
                if (!alarmStopped && mediaPlayer === prepared) {
                    prepared.start()
                    AlarmStartWakeLock.release()
                    if (fadeSeconds > 0) {
                        scheduleVolumeFadeIn(prepared, initialVol, volume, fadeSeconds)
                    }
                }
            }
            player.setOnErrorListener { _, what, extra ->
                Log.w("AlarmService", "Failed to play ringtone URI: $uri ($what, $extra)")
                fallBack()
                true
            }
            AlarmStartWakeLock.acquire(this)
            prepareDeadlines.postDelayed(
                {
                    Log.w("AlarmService", "Gave up preparing ringtone URI: $uri")
                    fallBack()
                },
                player,
                PREPARE_TIMEOUT_MS,
            )
            player.prepareAsync()
        } catch (e: Exception) {
            Log.w("AlarmService", "Failed to play ringtone URI: $uri", e)
            fallBack()
        }
    }

    private fun startLightSensorMonitoring() {
        val manager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return
        sensorManager = manager
        lightSensor = sensor
        manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun stopLightSensorMonitoring() {
        sensorManager?.unregisterListener(this)
        sensorManager = null
        lightSensor = null
        monitoringHandler.removeCallbacksAndMessages(null)
        autoSilenceScheduled = false
        retriggerScheduled = false
        monitoringStarted = false
        isSilenced = false
        releaseMonitoringWakeLock()
    }

    private fun acquireMonitoringWakeLock(monitorMinutes: Int) {
        if (monitoringWakeLock?.isHeld == true) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val timeoutMs = (monitorMinutes + 5L) * 60_000L
        monitoringWakeLock =
            powerManager
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LuxAlarm:monitoring")
                .apply {
                    setReferenceCounted(false)
                    acquire(timeoutMs)
                }
    }

    private fun releaseMonitoringWakeLock() {
        monitoringWakeLock?.let { if (it.isHeld) it.release() }
        monitoringWakeLock = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_LIGHT || alarmStopped) return
        lastKnownLux = event.values[0]
        val requiredLux = AppContainer.settingsManager.getRequiredLuxLevel()
        evaluateLightLevel(lastKnownLux, requiredLux)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    private fun evaluateLightLevel(lux: Float, requiredLux: Float) {
        if (!isSilenced) {
            if (retriggerScheduled) {
                monitoringHandler.removeCallbacks(retriggerRunnable)
                retriggerScheduled = false
            }
            if (lux >= requiredLux) {
                if (!autoSilenceScheduled) {
                    autoSilenceScheduled = true
                    val holdMs = AppContainer.settingsManager.getAutoSilenceSeconds() * 1_000L
                    monitoringHandler.postDelayed(autoSilenceRunnable, holdMs)
                }
            } else if (autoSilenceScheduled) {
                monitoringHandler.removeCallbacks(autoSilenceRunnable)
                autoSilenceScheduled = false
            }
        } else {
            if (autoSilenceScheduled) {
                monitoringHandler.removeCallbacks(autoSilenceRunnable)
                autoSilenceScheduled = false
            }
            if (lux < requiredLux) {
                if (!retriggerScheduled) {
                    retriggerScheduled = true
                    val retriggerDelayMs =
                        AppContainer.settingsManager.getRetriggerDarkMinutes() * 60_000L
                    monitoringHandler.postDelayed(retriggerRunnable, retriggerDelayMs)
                }
            } else if (retriggerScheduled) {
                monitoringHandler.removeCallbacks(retriggerRunnable)
                retriggerScheduled = false
            }
        }
    }

    private fun onAutoSilenceTriggered() {
        monitoringHandler.removeCallbacks(escalationRunnable)
        if (firstSilencedAtMillis == null) {
            firstSilencedAtMillis = System.currentTimeMillis()
            firstSilenceLux = lastKnownLux
            firstDismissalMethod = AlarmStatEvent.METHOD_AUTO_LIGHT
        }
        val monitorMinutes = AppContainer.settingsManager.getMonitorDurationMinutes()
        if (monitorMinutes <= 0) {
            sendBroadcast(Intent(ACTION_ALARM_SILENCED).setPackage(packageName))
            stopAlarm()
            return
        }

        isSilenced = true
        silenceAlarmSignals()
        if (!monitoringStarted) {
            monitoringStarted = true
            acquireMonitoringWakeLock(monitorMinutes)
            monitoringHandler.postDelayed(monitoringEndRunnable, monitorMinutes * 60_000L)
        }
        val notificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(
            ALARM_NOTIFICATION_ID,
            buildMonitoringNotification(activeAlarmId, monitorMinutes),
        )
        sendBroadcast(Intent(ACTION_ALARM_SILENCED).setPackage(packageName))
    }

    private fun onRetriggerTriggered() {
        isSilenced = false
        retriggerCount++
        CoroutineScope(AppContainer.ioDispatcher).launch {
            AppContainer.partnerSharingManager.sendEncryptedPartnerAlert(
                eventType = "DARK_RELAPSE",
                alarmLabel = activeLabel.ifBlank { activeSubLabel },
                lux = lastKnownLux,
                streakDays = 0,
            )
        }
        val audioAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        independently("play the ringtone", onFailure = AlarmStartWakeLock::release) {
            startRingtone(activeRingtoneUri, activeVolume, audioAttrs)
        }
        if (activeVibrationEnabled) {
            independently("vibrate") { startVibration(audioAttrs) }
        }
        val notificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(ALARM_NOTIFICATION_ID, buildAlarmNotification(activeAlarmId))
        try {
            val activityIntent =
                Intent(this, AlarmActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("alarm_id", activeAlarmId)
                    putExtra("alarm_label", activeLabel)
                    putExtra("alarm_sub_label", activeSubLabel)
                }
            startActivity(activityIntent, alarmActivityOptions())
        } catch (e: Exception) {
            Log.w("AlarmService", "Could not launch AlarmActivity on retrigger", e)
        }
    }

    private fun silenceAlarmSignals() {
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (e: IllegalStateException) {
                // Still preparing: there is nothing to stop, only to release.
            }
            player.release()
        }
        mediaPlayer = null
        prepareDeadlines.removeCallbacksAndMessages(null)
        fadeHandler.removeCallbacksAndMessages(null)

        vibrator?.cancel()
        vibrator = null
        AlarmStartWakeLock.release()

        restoreAlarmStreamVolume()
        audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        audioFocusRequest = null
        audioManager = null
    }

    private fun scheduleVolumeFadeIn(
        player: MediaPlayer,
        startVolume: Float,
        targetVolume: Float,
        fadeSeconds: Int,
    ) {
        fadeHandler.removeCallbacksAndMessages(null)
        val steps = (fadeSeconds * 2).coerceAtLeast(1)
        val stepMs = (fadeSeconds * 1000L) / steps
        for (step in 1..steps) {
            fadeHandler.postDelayed(
                {
                    if (!alarmStopped && mediaPlayer === player) {
                        val frac = step.toFloat() / steps
                        val v = startVolume + (targetVolume - startVolume) * frac
                        try {
                            player.setVolume(v, v)
                        } catch (_: IllegalStateException) {}
                    }
                },
                step * stepMs,
            )
        }
    }

    private fun stopAlarm() {
        if (alarmStopped) return
        alarmStopped = true
        isRunning = false
        activeRingingLabel = ""
        activeRingingSubLabel = ""

        recordSessionStats()

        stopLightSensorMonitoring()
        silenceAlarmSignals()

        AppContainer.repository.clearRingingAlarm()

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(latestStartId)
    }

    private fun recordSessionStats() {
        if (sessionStartedAtMillis <= 0L) return
        val endedAt = System.currentTimeMillis()
        val silencedAt = firstSilencedAtMillis ?: endedAt
        val reactionSeconds = ((silencedAt - sessionStartedAtMillis) / 1000L).toInt().coerceAtLeast(0)
        val method = firstDismissalMethod ?: AlarmStatEvent.METHOD_MANUAL
        val lux = if (firstDismissalMethod != null) firstSilenceLux else lastKnownLux
        val monitorMinutes = AppContainer.settingsManager.getMonitorDurationMinutes()
        val event =
            AlarmStatEvent(
                alarmId = activeAlarmId,
                alarmLabel = activeLabel.ifBlank { activeSubLabel },
                isRepeating = activeIsRepeating,
                startedAtMillis = sessionStartedAtMillis,
                silencedAtMillis = firstSilencedAtMillis,
                endedAtMillis = endedAt,
                reactionSeconds = reactionSeconds,
                dismissalMethod = method,
                luxAtSilence = lux,
                retriggerCount = retriggerCount,
                monitorDurationMinutes = monitorMinutes,
            )
        sessionStartedAtMillis = 0L
        CoroutineScope(AppContainer.ioDispatcher).launch {
            try {
                AppContainer.repository.recordAlarmStat(event)
                LuxAlarmStatsWidgetProvider.updateAllWidgets(applicationContext)
                val summary =
                    StatsCalculator.summarize(AppContainer.repository.getAllStatsSnapshot())
                val eventType =
                    when {
                        method == AlarmStatEvent.METHOD_MANUAL -> "MANUAL_DISMISS"
                        retriggerCount > 0 -> "WAKE_WITH_RELAPSE"
                        else -> "WAKE_CONFIRMED"
                    }
                AppContainer.partnerSharingManager.sendEncryptedPartnerAlert(
                    eventType = eventType,
                    alarmLabel = event.alarmLabel.ifBlank { "Alarm #$activeAlarmId" },
                    lux = lux,
                    streakDays = summary.currentStreakDays,
                )
            } catch (e: Exception) {
                Log.w("AlarmService", "Failed to record alarm statistics", e)
            }
        }
    }

    private fun createNotificationChannel() {
        val name = "Alarm notifications"
        val descriptionText = "Notifications for triggered alarms"
        val importance = NotificationManager.IMPORTANCE_HIGH
        val channel =
            NotificationChannel(ALARM_CHANNEL_ID, name, importance).apply {
                description = descriptionText
                setBypassDnd(true)
                enableVibration(false)
                setSound(null, null)
                setShowBadge(false)
            }
        val notificationManager: NotificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }

    private fun alarmActivityOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null

        val mode =
            if (Build.VERSION.SDK_INT >= 36) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                @Suppress("DEPRECATION") ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }

        return ActivityOptions.makeBasic()
            .setPendingIntentCreatorBackgroundActivityStartMode(mode)
            .toBundle()
    }

    // Alarm apps have FullScreenIntent enabled
    @SuppressLint("FullScreenIntentPolicy")
    private fun buildAlarmNotification(alarmId: Int): Notification {
        val fullScreenIntent =
            Intent(this, AlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("alarm_id", alarmId)
                putExtra("alarm_label", activeLabel)
                putExtra("alarm_sub_label", activeSubLabel)
            }
        val fullScreenPendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                alarmActivityOptions(),
            )

        return NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Alarm Ringing")
            .setContentText("Tap to open alarm screen")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setOngoing(true)
            .build()
    }

    private fun buildMonitoringNotification(alarmId: Int, monitorMinutes: Int): Notification {
        val stopIntent =
            Intent(this, AlarmService::class.java).apply {
                action = ACTION_STOP_ALARM
                putExtra("alarm_id", alarmId)
            }
        val stopPendingIntent =
            PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        return NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Alarm Silenced")
            .setContentText("Monitoring ambient light for $monitorMinutes minutes")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Dismiss", stopPendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAlarm()
    }
}
