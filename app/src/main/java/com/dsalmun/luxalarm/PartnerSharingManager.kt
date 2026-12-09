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
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class PartnerContact(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Partner",
    val relayUrl: String = "",
    val pairingKeyBase64: String = "",
    val myPublicKeyBase64: String = "",
    val myPrivateKeyBase64: String = "",
    val peerPublicKeyBase64: String = "",
)

data class PartnerSharingConfig(
    val pushEnabled: Boolean = false,
    val receiverEnabled: Boolean = false,
    val relayUrl: String = "",
    val pairingKeyBase64: String = "",
    val myPublicKeyBase64: String = "",
    val myPrivateKeyBase64: String = "",
    val peerPublicKeyBase64: String = "",
    val partners: List<PartnerContact> = emptyList(),
    val alertOnWake: Boolean = true,
    val alertOnRelapse: Boolean = true,
    val alertOnManual: Boolean = true,
    val escalationEnabled: Boolean = true,
    val escalationDelayMinutes: Int = 10,
    val includeLabel: Boolean = false,
) {
    /** All configured outgoing partner endpoints (multi-partner list + legacy primary). */
    fun activePartners(): List<PartnerContact> {
        if (partners.isNotEmpty()) return partners
        if (relayUrl.isNotBlank() && pairingKeyBase64.isNotBlank()) {
            return listOf(
                PartnerContact(
                    id = "primary",
                    name = "Primary Partner",
                    relayUrl = relayUrl,
                    pairingKeyBase64 = pairingKeyBase64,
                    myPublicKeyBase64 = myPublicKeyBase64,
                    myPrivateKeyBase64 = myPrivateKeyBase64,
                    peerPublicKeyBase64 = peerPublicKeyBase64,
                ),
            )
        }
        return emptyList()
    }
}

/**
 * Manages serverless end-to-end encrypted accountability partner push alerts:
 * - Multi-partner pairing (up to 3 partners) with QR / ECDH key exchange
 * - Delayed Escalation Alert if the user hasn't woken up after N minutes (default 10 min)
 */
class PartnerSharingManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<PartnerSharingConfig> = _config.asStateFlow()

    fun getConfig(): PartnerSharingConfig = _config.value

    private fun loadConfig(): PartnerSharingConfig {
        val partnersJson = prefs.getString(KEY_PARTNERS_JSON, "").orEmpty()
        val parsedPartners = parsePartnersJson(partnersJson)
        val relay = prefs.getString(KEY_RELAY_URL, "").orEmpty()
        val key = prefs.getString(KEY_PAIRING_KEY, "").orEmpty()
        val myPub = prefs.getString(KEY_MY_PUBLIC_KEY, "").orEmpty()
        val myPriv = prefs.getString(KEY_MY_PRIVATE_KEY, "").orEmpty()
        val peerPub = prefs.getString(KEY_PEER_PUBLIC_KEY, "").orEmpty()

        val effectivePartners =
            if (parsedPartners.isNotEmpty()) parsedPartners
            else if (relay.isNotBlank() && key.isNotBlank()) {
                listOf(
                    PartnerContact(
                        id = "primary",
                        name = "Partner 1",
                        relayUrl = relay,
                        pairingKeyBase64 = key,
                        myPublicKeyBase64 = myPub,
                        myPrivateKeyBase64 = myPriv,
                        peerPublicKeyBase64 = peerPub,
                    ),
                )
            } else emptyList()

        return PartnerSharingConfig(
            pushEnabled = prefs.getBoolean(KEY_PUSH_ENABLED, false),
            receiverEnabled = prefs.getBoolean(KEY_RECEIVER_ENABLED, false),
            relayUrl = relay,
            pairingKeyBase64 = key,
            myPublicKeyBase64 = myPub,
            myPrivateKeyBase64 = myPriv,
            peerPublicKeyBase64 = peerPub,
            partners = effectivePartners,
            alertOnWake = prefs.getBoolean(KEY_ALERT_ON_WAKE, true),
            alertOnRelapse = prefs.getBoolean(KEY_ALERT_ON_RELAPSE, true),
            alertOnManual = prefs.getBoolean(KEY_ALERT_ON_MANUAL, true),
            escalationEnabled = prefs.getBoolean(KEY_ESCALATION_ENABLED, true),
            escalationDelayMinutes =
                prefs.getInt(KEY_ESCALATION_DELAY_MINUTES, DEFAULT_ESCALATION_MINUTES).coerceIn(3, 30),
            includeLabel = prefs.getBoolean(KEY_INCLUDE_LABEL, false),
        )
    }

    fun updateConfig(updated: PartnerSharingConfig) {
        val primary = updated.partners.firstOrNull()
        val synced =
            if (primary != null) {
                updated.copy(
                    relayUrl = primary.relayUrl,
                    pairingKeyBase64 = primary.pairingKeyBase64,
                    myPublicKeyBase64 = primary.myPublicKeyBase64,
                    myPrivateKeyBase64 = primary.myPrivateKeyBase64,
                    peerPublicKeyBase64 = primary.peerPublicKeyBase64,
                )
            } else {
                updated
            }

        prefs.edit {
            putBoolean(KEY_PUSH_ENABLED, synced.pushEnabled)
            putBoolean(KEY_RECEIVER_ENABLED, synced.receiverEnabled)
            putString(KEY_RELAY_URL, synced.relayUrl.trim())
            putString(KEY_PAIRING_KEY, synced.pairingKeyBase64.trim())
            putString(KEY_MY_PUBLIC_KEY, synced.myPublicKeyBase64.trim())
            putString(KEY_MY_PRIVATE_KEY, synced.myPrivateKeyBase64.trim())
            putString(KEY_PEER_PUBLIC_KEY, synced.peerPublicKeyBase64.trim())
            putString(KEY_PARTNERS_JSON, serializePartners(synced.partners))
            putBoolean(KEY_ALERT_ON_WAKE, synced.alertOnWake)
            putBoolean(KEY_ALERT_ON_RELAPSE, synced.alertOnRelapse)
            putBoolean(KEY_ALERT_ON_MANUAL, synced.alertOnManual)
            putBoolean(KEY_ESCALATION_ENABLED, synced.escalationEnabled)
            putInt(KEY_ESCALATION_DELAY_MINUTES, synced.escalationDelayMinutes.coerceIn(3, 30))
            putBoolean(KEY_INCLUDE_LABEL, synced.includeLabel)
        }
        _config.value = synced
    }

    /** Adds a new partner (up to [MAX_PARTNERS]) with a fresh ntfy.sh topic & ECDH keypair. */
    fun addPartnerWithServerlessChannel(name: String = "Partner ${_config.value.partners.size + 1}"):
        PartnerSharingConfig {
        val current = _config.value
        val topic = EncryptedAlertCrypto.generateSecureTopicId()
        val key = EncryptedAlertCrypto.generatePairingKeyBase64()
        val ec = EncryptedAlertCrypto.generateEcKeyPair()
        val newPartner =
            PartnerContact(
                name = name.ifBlank { "Partner ${current.partners.size + 1}" },
                relayUrl = "https://ntfy.sh/$topic",
                pairingKeyBase64 = key,
                myPublicKeyBase64 = ec.publicKeyBase64,
                myPrivateKeyBase64 = ec.privateKeyBase64,
            )
        val updatedList = (current.partners + newPartner).takeLast(MAX_PARTNERS)
        val updated = current.copy(pushEnabled = true, partners = updatedList)
        updateConfig(updated)
        return updated
    }

    /** Backwards-compatible wrapper that initializes/updates the primary partner channel. */
    fun generateServerlessChannel(): PartnerSharingConfig {
        val current = _config.value
        return if (current.partners.size < MAX_PARTNERS) {
            addPartnerWithServerlessChannel("Partner ${current.partners.size + 1}")
        } else {
            val topic = EncryptedAlertCrypto.generateSecureTopicId()
            val key = EncryptedAlertCrypto.generatePairingKeyBase64()
            val ec = EncryptedAlertCrypto.generateEcKeyPair()
            val replaced =
                current.partners.drop(1) +
                    PartnerContact(
                        name = "Partner ${MAX_PARTNERS}",
                        relayUrl = "https://ntfy.sh/$topic",
                        pairingKeyBase64 = key,
                        myPublicKeyBase64 = ec.publicKeyBase64,
                        myPrivateKeyBase64 = ec.privateKeyBase64,
                    )
            val updated = current.copy(pushEnabled = true, partners = replaced)
            updateConfig(updated)
            updated
        }
    }

    /** Pairs from a scanned QR code payload, deriving ECDH shared secret if public key is present. */
    fun pairFromQrPayload(payload: PairingQrPayload): Boolean {
        return try {
            val current = _config.value
            val ec = EncryptedAlertCrypto.generateEcKeyPair()
            val aesKey =
                when {
                    payload.sharedKeyBase64.isNotBlank() -> payload.sharedKeyBase64
                    payload.publicKeyBase64.isNotBlank() ->
                        EncryptedAlertCrypto.deriveSharedAesKeyBase64(
                            ec.privateKeyBase64,
                            payload.publicKeyBase64,
                        )
                    else -> return false
                }
            val partner =
                PartnerContact(
                    name = payload.name,
                    relayUrl = payload.relayUrl,
                    pairingKeyBase64 = aesKey,
                    myPublicKeyBase64 = ec.publicKeyBase64,
                    myPrivateKeyBase64 = ec.privateKeyBase64,
                    peerPublicKeyBase64 = payload.publicKeyBase64,
                )
            val updatedList = (current.partners + partner).takeLast(MAX_PARTNERS)
            updateConfig(current.copy(pushEnabled = true, partners = updatedList))
            true
        } catch (e: Exception) {
            Log.w("PartnerSharing", "QR pairing failed", e)
            false
        }
    }

    fun removePartner(partnerId: String) {
        val current = _config.value
        val remaining = current.partners.filterNot { it.id == partnerId }
        updateConfig(
            current.copy(
                partners = remaining,
                relayUrl = remaining.firstOrNull()?.relayUrl.orEmpty(),
                pairingKeyBase64 = remaining.firstOrNull()?.pairingKeyBase64.orEmpty(),
            ),
        )
    }

    /** Completes ECDH pairing using [peerPublicKeyBase64] on the primary (or specified) partner. */
    fun completeEcdhPairing(peerPublicKeyBase64: String, partnerId: String? = null): Boolean {
        return try {
            val current = _config.value
            val target =
                current.partners.find { it.id == partnerId } ?: current.partners.firstOrNull()
            val ec =
                if (target != null && target.myPrivateKeyBase64.isNotBlank()) {
                    EncryptedAlertCrypto.EcKeyPairBase64(
                        target.myPublicKeyBase64,
                        target.myPrivateKeyBase64,
                    )
                } else {
                    EncryptedAlertCrypto.generateEcKeyPair()
                }
            val sharedAes =
                EncryptedAlertCrypto.deriveSharedAesKeyBase64(
                    ec.privateKeyBase64,
                    peerPublicKeyBase64,
                )
            val updatedPartner =
                (target ?: PartnerContact(name = "Partner 1")).copy(
                    myPublicKeyBase64 = ec.publicKeyBase64,
                    myPrivateKeyBase64 = ec.privateKeyBase64,
                    peerPublicKeyBase64 = peerPublicKeyBase64.trim(),
                    pairingKeyBase64 = sharedAes,
                )
            val updatedList =
                if (target == null) listOf(updatedPartner)
                else current.partners.map { if (it.id == target.id) updatedPartner else it }
            updateConfig(current.copy(partners = updatedList))
            true
        } catch (e: Exception) {
            Log.w("PartnerSharing", "ECDH pairing failed", e)
            false
        }
    }

    fun revokePartnerSharing() {
        updateConfig(PartnerSharingConfig())
    }

    fun buildSharePairingIntent(partner: PartnerContact? = _config.value.partners.firstOrNull()): Intent {
        val target = partner ?: PartnerContact(
            relayUrl = _config.value.relayUrl,
            pairingKeyBase64 = _config.value.pairingKeyBase64,
            myPublicKeyBase64 = _config.value.myPublicKeyBase64,
        )
        val text =
            "Lux Alarm Partner Pairing (${target.name})\n" +
                "Relay URL: ${target.relayUrl}\n" +
                "AES-256-GCM Key (Base64): ${target.pairingKeyBase64}\n" +
                "ECDH Public Key: ${target.myPublicKeyBase64}"
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Lux Alarm Partner Pairing")
            putExtra(Intent.EXTRA_TEXT, text)
        }
    }

    /** Sends an AES-256-GCM encrypted event payload to all configured partners. */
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
                    "ESCALATION_UNRESPONSIVE" -> cfg.escalationEnabled
                    else -> true
                }
            if (!allowed) return null
        }

        val targets = cfg.activePartners()
        if (targets.isEmpty()) return null

        var lastCode: Int? = null
        targets.forEach { partner ->
            val code =
                sendToSinglePartner(partner, cfg, eventType, alarmLabel, lux, streakDays)
            if (code != null) lastCode = code
        }
        return lastCode
    }

    private fun sendToSinglePartner(
        partner: PartnerContact,
        cfg: PartnerSharingConfig,
        eventType: String,
        alarmLabel: String,
        lux: Float,
        streakDays: Int,
    ): Int? {
        if (partner.relayUrl.isBlank() || partner.pairingKeyBase64.isBlank()) return null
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
            val ciphertext =
                EncryptedAlertCrypto.encryptPayload(payloadJson, partner.pairingKeyBase64)
            val body =
                JSONObject()
                    .apply {
                        put("alg", "AES-256-GCM")
                        put("ciphertext", ciphertext)
                    }
                    .toString()

            val conn =
                (URL(partner.relayUrl).openConnection() as HttpURLConnection).apply {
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
            Log.i("PartnerSharing", "Alert $eventType -> ${partner.name}, HTTP $code")
            code
        } catch (e: Exception) {
            Log.w("PartnerSharing", "Failed sending to ${partner.name}", e)
            null
        }
    }

    private fun serializePartners(partners: List<PartnerContact>): String {
        val arr = JSONArray()
        partners.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("relayUrl", p.relayUrl)
                    put("pairingKeyBase64", p.pairingKeyBase64)
                    put("myPublicKeyBase64", p.myPublicKeyBase64)
                    put("myPrivateKeyBase64", p.myPrivateKeyBase64)
                    put("peerPublicKeyBase64", p.peerPublicKeyBase64)
                },
            )
        }
        return arr.toString()
    }

    private fun parsePartnersJson(json: String): List<PartnerContact> {
        if (json.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                PartnerContact(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = obj.optString("name", "Partner ${idx + 1}"),
                    relayUrl = obj.optString("relayUrl"),
                    pairingKeyBase64 = obj.optString("pairingKeyBase64"),
                    myPublicKeyBase64 = obj.optString("myPublicKeyBase64"),
                    myPrivateKeyBase64 = obj.optString("myPrivateKeyBase64"),
                    peerPublicKeyBase64 = obj.optString("peerPublicKeyBase64"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        const val MAX_PARTNERS = 3
        const val DEFAULT_ESCALATION_MINUTES = 10
        private const val PREFS_NAME = "lux_alarm_partner_sharing"
        private const val KEY_PUSH_ENABLED = "push_enabled"
        private const val KEY_RECEIVER_ENABLED = "receiver_enabled"
        private const val KEY_RELAY_URL = "relay_url"
        private const val KEY_PAIRING_KEY = "pairing_key"
        private const val KEY_MY_PUBLIC_KEY = "my_public_key"
        private const val KEY_MY_PRIVATE_KEY = "my_private_key"
        private const val KEY_PEER_PUBLIC_KEY = "peer_public_key"
        private const val KEY_PARTNERS_JSON = "partners_json"
        private const val KEY_ALERT_ON_WAKE = "alert_on_wake"
        private const val KEY_ALERT_ON_RELAPSE = "alert_on_relapse"
        private const val KEY_ALERT_ON_MANUAL = "alert_on_manual"
        private const val KEY_ESCALATION_ENABLED = "escalation_enabled"
        private const val KEY_ESCALATION_DELAY_MINUTES = "escalation_delay_minutes"
        private const val KEY_INCLUDE_LABEL = "include_label"
    }
}
