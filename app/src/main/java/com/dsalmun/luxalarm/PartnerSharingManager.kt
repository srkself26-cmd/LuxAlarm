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
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.dsalmun.luxalarm.data.AlarmStatEvent
import java.io.File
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
    val emailEnabled: Boolean = false,
    val recipientEmail: String = "",
    val emailPassword: String = "",
)

/**
 * Manages Option 1 (E2E-encrypted accountability partner push alerts) and
 * Option 2 (password-encrypted Excel email reports).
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
            emailEnabled = prefs.getBoolean(KEY_EMAIL_ENABLED, false),
            recipientEmail = prefs.getString(KEY_RECIPIENT_EMAIL, "").orEmpty(),
            emailPassword = prefs.getString(KEY_EMAIL_PASSWORD, "").orEmpty(),
        )

    fun updateConfig(updated: PartnerSharingConfig) {
        prefs.edit {
            putBoolean(KEY_PUSH_ENABLED, updated.pushEnabled)
            putString(KEY_RELAY_URL, updated.relayUrl.trim())
            putString(KEY_PAIRING_KEY, updated.pairingKeyBase64.trim())
            putBoolean(KEY_EMAIL_ENABLED, updated.emailEnabled)
            putString(KEY_RECIPIENT_EMAIL, updated.recipientEmail.trim())
            putString(KEY_EMAIL_PASSWORD, updated.emailPassword)
        }
        _config.value = updated
    }

    fun generateNewPairingKey(): String {
        val key = EncryptedAlertCrypto.generatePairingKeyBase64()
        updateConfig(_config.value.copy(pairingKeyBase64 = key))
        return key
    }

    fun revokePartnerSharing() {
        updateConfig(PartnerSharingConfig())
    }

    /** Sends an AES-256-GCM encrypted event payload to the configured HTTPS relay. */
    fun sendEncryptedPartnerAlert(eventType: String, alarmLabel: String, lux: Float, streakDays: Int) {
        val cfg = _config.value
        if (!cfg.pushEnabled || cfg.relayUrl.isBlank() || cfg.pairingKeyBase64.isBlank()) return
        try {
            val payloadJson =
                JSONObject()
                    .apply {
                        put("event", eventType)
                        put("label", alarmLabel)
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
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            Log.i("PartnerSharing", "Encrypted alert sent ($eventType), HTTP $code")
        } catch (e: Exception) {
            Log.w("PartnerSharing", "Failed to send encrypted partner alert", e)
        }
    }

    /**
     * Generates an Excel (.xlsx) report, encrypts it with the user's configured password
     * (PBKDF2 + AES-256-GCM), and launches an email/share Intent pre-addressed to [recipientEmail].
     */
    fun buildEncryptedEmailIntent(context: Context, events: List<AlarmStatEvent>): Intent {
        val cfg = _config.value
        val xlsxFile = ExcelExporter.exportStatsToXlsx(context, events)
        val attachmentFile =
            if (cfg.emailPassword.isNotBlank()) {
                val encFile = File(xlsxFile.parentFile, "${xlsxFile.name}.enc")
                EncryptedAlertCrypto.encryptFileWithPassword(xlsxFile, encFile, cfg.emailPassword)
                encFile
            } else {
                xlsxFile
            }
        val uri =
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", attachmentFile)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            if (cfg.recipientEmail.isNotBlank()) {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(cfg.recipientEmail))
            }
            putExtra(Intent.EXTRA_SUBJECT, "Lux Alarm Encrypted Wake-up Report")
            putExtra(
                Intent.EXTRA_TEXT,
                if (cfg.emailPassword.isNotBlank())
                    "Attached is your AES-256-GCM encrypted Lux Alarm Excel report (.xlsx.enc)."
                else "Attached is your Lux Alarm Excel report (.xlsx).",
            )
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        private const val PREFS_NAME = "lux_alarm_partner_sharing"
        private const val KEY_PUSH_ENABLED = "push_enabled"
        private const val KEY_RELAY_URL = "relay_url"
        private const val KEY_PAIRING_KEY = "pairing_key"
        private const val KEY_EMAIL_ENABLED = "email_enabled"
        private const val KEY_RECIPIENT_EMAIL = "recipient_email"
        private const val KEY_EMAIL_PASSWORD = "email_password"
    }
}
