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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Partner Receiver Mode (User B): subscribes to the zero-knowledge relay's SSE stream,
 * decrypts incoming AES-256-GCM payloads locally, and posts native Android notifications.
 */
class PartnerAlertReceiverService : Service() {
    private var listenerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        createChannels()
        val notification = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                FOREGROUND_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
            )
        } else {
            startForeground(FOREGROUND_ID, notification)
        }

        startSseListener()
        return START_STICKY
    }

    private fun startSseListener() {
        listenerJob?.cancel()
        listenerJob =
            CoroutineScope(AppContainer.ioDispatcher).launch {
                while (isActive) {
                    val cfg = AppContainer.partnerSharingManager.getConfig()
                    if (!cfg.receiverEnabled || cfg.relayUrl.isBlank() || cfg.pairingKeyBase64.isBlank()) {
                        delay(5_000L)
                        continue
                    }
                    try {
                        val sseUrl = "${cfg.relayUrl.trimEnd('/')}/sse"
                        val conn =
                            (URL(sseUrl).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 10_000
                                readTimeout = 65_000
                                setRequestProperty("Accept", "text/event-stream")
                            }
                        BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                            while (isActive) {
                                val line = reader.readLine() ?: break
                                if (line.startsWith("data:")) {
                                    val raw = line.removePrefix("data:").trim()
                                    handleSseData(raw, cfg.pairingKeyBase64)
                                }
                            }
                        }
                        conn.disconnect()
                    } catch (e: Exception) {
                        Log.w("PartnerReceiver", "SSE connection interrupted, retrying", e)
                        delay(5_000L)
                    }
                }
            }
    }

    private fun handleSseData(rawJson: String, keyBase64: String) {
        try {
            val envelope = JSONObject(rawJson)
            if (envelope.optString("event") != "message") return
            val messageStr = envelope.optString("message")
            if (messageStr.isBlank()) return
            val inner = JSONObject(messageStr)
            val ciphertext = inner.optString("ciphertext")
            if (ciphertext.isBlank()) return

            val decryptedJson = EncryptedAlertCrypto.decryptPayload(ciphertext, keyBase64)
            val payload = JSONObject(decryptedJson)
            val eventType = payload.optString("event", "ALERT")
            val lux = payload.optInt("lux", 0)
            val streak = payload.optInt("streakDays", 0)
            val label = payload.optString("label", "")

            showPartnerAlertNotification(eventType, lux, streak, label)
        } catch (e: Exception) {
            Log.w("PartnerReceiver", "Could not decrypt/parse partner message", e)
        }
    }

    private fun showPartnerAlertNotification(
        eventType: String,
        lux: Int,
        streak: Int,
        label: String,
    ) {
        val title =
            when (eventType) {
                "DARK_RELAPSE" -> "Partner Alert: Darkness Relapse!"
                "ESCALATION_UNRESPONSIVE" -> "Partner Escalation: Still Asleep!"
                "WAKE_CONFIRMED" -> "Partner Wake-up Confirmed"
                "WAKE_WITH_RELAPSE" -> "Partner Awake (Had Relapse)"
                "MANUAL_DISMISS" -> "Partner Dismissed Manually"
                "TEST_ALERT" -> "Partner Test Alert (E2E Verified)"
                else -> "Partner Alert: $eventType"
            }
        val body =
            buildString {
                if (label.isNotBlank()) append("$label · ")
                append("Light: $lux lx · Streak: ${streak}d")
            }

        val tapIntent = Intent(this, MainActivity::class.java)
        val pendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify((System.currentTimeMillis() % 100_000).toInt() + 2000, notification)
    }

    private fun buildForegroundNotification(): Notification {
        val tapIntent = Intent(this, MainActivity::class.java)
        val pendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Builder(this, FOREGROUND_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Partner Alert Receiver Active")
            .setContentText("Listening for encrypted wake-up alerts")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                FOREGROUND_CHANNEL_ID,
                "Partner Receiver Status",
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID,
                "Partner Wake-up Alerts",
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    override fun onDestroy() {
        listenerJob?.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.dsalmun.luxalarm.STOP_PARTNER_RECEIVER"
        private const val FOREGROUND_ID = 1002
        private const val FOREGROUND_CHANNEL_ID = "partner_receiver_status"
        private const val ALERT_CHANNEL_ID = "partner_wakeup_alerts"
    }
}
