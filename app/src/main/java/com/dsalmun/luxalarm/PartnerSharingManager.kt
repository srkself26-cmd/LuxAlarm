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
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class PartnerSharingConfig(
    val pushEnabled: Boolean = false,
    val relayUrl: String = "",
    val pairingKeyBase64: String = "",
    val alertOnWake: Boolean = true,
    val alertOnRelapse: Boolean = true,
    val alertOnManual: Boolean = true,
    val includeLabel: Boolean = false,
)

/**
 * Manages Option 1: Serverless end-to-end encrypted accountability partner push alerts
 * over the internet (using a public zero-knowledge relay like ntfy.sh or any HTTPS webhook).
 */
class PartnerSharingManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<PartnerSharingConfig> = _config.asStateFlow()

    fun getConfig(): PartnerSharingConfig = _config.value

    private fun loadConfig(): PartnerSharingConfig =
        PartnerSharingConfig(
            pushEnabled = prefs.getBoolean(KEY_PUSH_ENABLED, false),
            relayUrl = prefs.getString(KEY_RELAY_URL, "").orEmpty(),
            pairingKeyBase64 = prefs.getString(KEY_PAIRING_KEY, "").orEmpty(),
            alertOnWake = prefs.getBoolean(KEY_ALERT_ON_WAKE, true),
            alertOnRelapse = prefs.getBoolean(KEY_ALERT_ON_RELAPSE, true),
            alertOnManual = prefs.getBoolean(KEY_ALERT_ON_MANUAL, true),
            includeLabel = prefs.getBoolean(KEY_INCLUDE_LABEL, false),
        )

    fun updateConfig(updated: PartnerSharingConfig) {
        prefs.edit {
            putBoolean(KEY_PUSH_ENABLED, updated.pushEnabled)
            putString(KEY_RELAY_URL, updated.relayUrl.trim())
            putString(KEY_PAIRING_KEY, updated.pairingKeyBase64.trim())
            putBoolean(KEY_ALERT_ON_WAKE, updated.alertOnWake)
            putBoolean(KEY_ALERT_ON_RELAPSE, updated.alertOnRelapse)
            putBoolean(KEY_ALERT_ON_MANUAL, updated.alertOnManual)
            putBoolean(KEY_INCLUDE_LABEL, updated.includeLabel)
        }
        _config.value = updated
    }

    /** Generates both a private ntfy.sh channel URL and a 256-bit AES-GCM pairing key. */
    fun generateServerlessChannel(): PartnerSharingConfig {
        val topic = EncryptedAlertCrypto.generateSecureTopicId()
        val key = EncryptedAlertCrypto.generatePairingKeyBase64()
        val updated =
            _config.value.copy(
                pushEnabled = true,
                relayUrl = "https://ntfy.sh/$topic",
                pairingKeyBase64 = key,
            )
        updateConfig(updated)
        return updated
    }

    fun revokePartnerSharing() {
        updateConfig(PartnerSharingConfig())
    }

    fun buildSharePairingIntent(): Intent {
        val cfg = _config.value
        val text =
            "Lux Alarm Partner Pairing\n" +
                "Relay URL: ${cfg.relayUrl}\n" +
                "AES-256-GCM Key (Base64): ${cfg.pairingKeyBase64}\n\n" +
                "Subscribe to the Relay URL in ntfy or your Lux Alarm partner app and decrypt payloads with this key."
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Lux Alarm Partner Pairing")
            putExtra(Intent.EXTRA_TEXT, text)
        }
    }

    /** Sends an AES-256-GCM encrypted event payload to the configured HTTPS relay. */
    fun sendEncryptedPartnerAlert(
        eventType: String,
        alarmLabel: String,
        lux: Float,
        streakDays: Int,
        forceSend: Boolean = false,
    ): Int? {
        val cfg = _config.value
        if (!forceSend) {
            if (!cfg.pushEnabled) return null
            val allowed =
                when (eventType) {
                    "WAKE_CONFIRMED" -> cfg.alertOnWake
                    "DARK_RELAPSE", "WAKE_WITH_RELAPSE" -> cfg.alertOnRelapse
                    "MANUAL_DISMISS" -> cfg.alertOnManual
                    else -> true
                }
            if (!allowed) return null
        }
        if (cfg.relayUrl.isBlank() || cfg.pairingKeyBase64.isBlank()) return null

        return try {
            val payloadJson =
                JSONObject()
                    .apply {
                        put("event", eventType)
                        if (cfg.includeLabel && alarmLabel.isNotBlank()) {
                            put("label", alarmLabel)
                        }
                        put("lux", lux.toInt())
                        put("streakDays", streakDays)
                        put("timestamp", System.currentTimeMillis())
                    }
                    .toString()
            val ciphertext = EncryptedAlertCrypto.encryptPayload(payloadJson, cfg.pairingKeyBase64)
            val body =
                JSONObject()
                    .apply {
                        put("alg", "AES-256-GCM")
                        put("ciphertext", ciphertext)
                    }
                    .toString()

            val conn = (URL(cfg.relayUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Title", "Lux Alarm: $eventType")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            Log.i("PartnerSharing", "Encrypted alert sent ($eventType), HTTP $code")
            code
        } catch (e: Exception) {
            Log.w("PartnerSharing", "Failed to send encrypted partner alert", e)
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "lux_alarm_partner_sharing"
        private const val KEY_PUSH_ENABLED = "push_enabled"
        private const val KEY_RELAY_URL = "relay_url"
        private const val KEY_PAIRING_KEY = "pairing_key"
        private const val KEY_ALERT_ON_WAKE = "alert_on_wake"
        private const val KEY_ALERT_ON_RELAPSE = "alert_on_relapse"
        private const val KEY_ALERT_ON_MANUAL = "alert_on_manual"
        private const val KEY_INCLUDE_LABEL = "include_label"
    }
}
