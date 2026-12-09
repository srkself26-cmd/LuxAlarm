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
import com.dsalmun.luxalarm.data.AlarmItem
import com.dsalmun.luxalarm.data.AlarmStatEvent
import com.dsalmun.luxalarm.data.IAlarmRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class BackupRestoreResult(val alarmsCount: Int, val statsCount: Int)

/**
 * Exports and restores all alarms, settings, and wake-up statistics as a password-encrypted
 * AES-256-GCM JSON backup (`.luxbackup`).
 */
object BackupManager {

    suspend fun buildEncryptedBackupBytes(
        repository: IAlarmRepository,
        settings: SettingsManager,
        partnerManager: PartnerSharingManager,
        password: String,
    ): ByteArray {
        require(password.length >= 4) { "Backup password must be at least 4 characters" }
        val alarms = repository.getAllAlarmsSnapshot()
        val stats = repository.getAllStatsSnapshot()
        val json = serializeBackupJson(alarms, stats, settings, partnerManager)
        return EncryptedAlertCrypto.encryptBytesWithPassword(json.toByteArray(Charsets.UTF_8), password)
    }

    suspend fun exportToCacheFile(
        context: Context,
        repository: IAlarmRepository,
        settings: SettingsManager,
        partnerManager: PartnerSharingManager,
        password: String,
    ): File {
        val bytes = buildEncryptedBackupBytes(repository, settings, partnerManager, password)
        val dir = File(context.cacheDir, "backups").apply { mkdirs() }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(dir, "lux_alarm_backup_$ts.luxbackup").apply { writeBytes(bytes) }
    }

    suspend fun restoreFromEncryptedBytes(
        encryptedBytes: ByteArray,
        password: String,
        repository: IAlarmRepository,
        settings: SettingsManager,
        partnerManager: PartnerSharingManager,
    ): BackupRestoreResult {
        val plainJson =
            String(
                EncryptedAlertCrypto.decryptBytesWithPassword(encryptedBytes, password),
                Charsets.UTF_8,
            )
        val root = JSONObject(plainJson)

        val alarms = parseAlarms(root.optJSONArray("alarms") ?: JSONArray())
        val stats = parseStats(root.optJSONArray("stats") ?: JSONArray())

        root.optJSONObject("settings")?.let { s ->
            settings.setRequiredLuxLevel(s.optDouble("requiredLuxLevel", 50.0).toFloat())
            settings.setMonitorDurationMinutes(s.optInt("monitorDurationMinutes", 30))
            settings.setRetriggerDarkMinutes(s.optInt("retriggerDarkMinutes", 2))
            settings.setAutoSilenceSeconds(s.optInt("autoSilenceSeconds", 3))
            settings.setFadeInSeconds(s.optInt("fadeInSeconds", 0))
            SettingsManager.RingingTheme.entries
                .find { it.name == s.optString("ringingTheme") }
                ?.let { settings.setRingingTheme(it) }
            SettingsManager.AppThemeMode.entries
                .find { it.name == s.optString("appThemeMode") }
                ?.let { settings.setAppThemeMode(it) }
            settings.setBedtimeInsightsEnabled(s.optBoolean("bedtimeInsightsEnabled", true))
            settings.setBedtimeTime(s.optInt("bedtimeHour", 22), s.optInt("bedtimeMinute", 30))
            settings.setBedtimeLeadMinutes(s.optInt("bedtimeLeadMinutes", 15))
            settings.setTargetSleepHours(s.optDouble("targetSleepHours", 8.0).toFloat())
        }

        root.optJSONObject("partnerSharing")?.let { p ->
            val partnersArr = p.optJSONArray("partners") ?: JSONArray()
            val partners =
                (0 until partnersArr.length()).map { i ->
                    val o = partnersArr.getJSONObject(i)
                    PartnerContact(
                        id = o.optString("id"),
                        name = o.optString("name", "Partner ${i + 1}"),
                        relayUrl = o.optString("relayUrl"),
                        pairingKeyBase64 = o.optString("pairingKeyBase64"),
                        myPublicKeyBase64 = o.optString("myPublicKeyBase64"),
                        myPrivateKeyBase64 = o.optString("myPrivateKeyBase64"),
                        peerPublicKeyBase64 = o.optString("peerPublicKeyBase64"),
                    )
                }
            partnerManager.updateConfig(
                PartnerSharingConfig(
                    pushEnabled = p.optBoolean("pushEnabled", false),
                    receiverEnabled = p.optBoolean("receiverEnabled", false),
                    partners = partners,
                    alertOnWake = p.optBoolean("alertOnWake", true),
                    alertOnRelapse = p.optBoolean("alertOnRelapse", true),
                    alertOnManual = p.optBoolean("alertOnManual", true),
                    escalationEnabled = p.optBoolean("escalationEnabled", true),
                    escalationDelayMinutes = p.optInt("escalationDelayMinutes", 10),
                    includeLabel = p.optBoolean("includeLabel", false),
                ),
            )
        }

        repository.replaceAllAlarmsAndStats(alarms, stats)
        return BackupRestoreResult(alarmsCount = alarms.size, statsCount = stats.size)
    }

    private fun serializeBackupJson(
        alarms: List<AlarmItem>,
        stats: List<AlarmStatEvent>,
        settings: SettingsManager,
        partnerManager: PartnerSharingManager,
    ): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())

        val alarmsArr = JSONArray()
        alarms.forEach { a ->
            alarmsArr.put(
                JSONObject().apply {
                    put("hour", a.hour)
                    put("minute", a.minute)
                    put("isActive", a.isActive)
                    put("repeatDays", JSONArray(a.repeatDays.toList()))
                    put("ringtoneUri", a.ringtoneUri ?: JSONObject.NULL)
                    put("volume", a.volume.toDouble())
                    put("vibrationEnabled", a.vibrationEnabled)
                    put("label", a.label)
                    put("repeatLabel", a.repeatLabel)
                },
            )
        }
        root.put("alarms", alarmsArr)

        val statsArr = JSONArray()
        stats.forEach { st ->
            statsArr.put(
                JSONObject().apply {
                    put("alarmId", st.alarmId)
                    put("alarmLabel", st.alarmLabel)
                    put("isRepeating", st.isRepeating)
                    put("startedAtMillis", st.startedAtMillis)
                    put("silencedAtMillis", st.silencedAtMillis ?: JSONObject.NULL)
                    put("endedAtMillis", st.endedAtMillis)
                    put("reactionSeconds", st.reactionSeconds)
                    put("dismissalMethod", st.dismissalMethod)
                    put("luxAtSilence", st.luxAtSilence.toDouble())
                    put("retriggerCount", st.retriggerCount)
                    put("monitorDurationMinutes", st.monitorDurationMinutes)
                },
            )
        }
        root.put("stats", statsArr)

        root.put(
            "settings",
            JSONObject().apply {
                put("requiredLuxLevel", settings.getRequiredLuxLevel().toDouble())
                put("monitorDurationMinutes", settings.getMonitorDurationMinutes())
                put("retriggerDarkMinutes", settings.getRetriggerDarkMinutes())
                put("autoSilenceSeconds", settings.getAutoSilenceSeconds())
                put("fadeInSeconds", settings.getFadeInSeconds())
                put("ringingTheme", settings.getRingingTheme().name)
                put("appThemeMode", settings.getAppThemeMode().name)
                put("bedtimeInsightsEnabled", settings.getBedtimeInsightsEnabled())
                put("bedtimeHour", settings.getBedtimeHour())
                put("bedtimeMinute", settings.getBedtimeMinute())
                put("bedtimeLeadMinutes", settings.getBedtimeLeadMinutes())
                put("targetSleepHours", settings.getTargetSleepHours().toDouble())
            },
        )

        val cfg = partnerManager.getConfig()
        val partnersArr = JSONArray()
        cfg.activePartners().forEach { p ->
            partnersArr.put(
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
        root.put(
            "partnerSharing",
            JSONObject().apply {
                put("pushEnabled", cfg.pushEnabled)
                put("receiverEnabled", cfg.receiverEnabled)
                put("partners", partnersArr)
                put("alertOnWake", cfg.alertOnWake)
                put("alertOnRelapse", cfg.alertOnRelapse)
                put("alertOnManual", cfg.alertOnManual)
                put("escalationEnabled", cfg.escalationEnabled)
                put("escalationDelayMinutes", cfg.escalationDelayMinutes)
                put("includeLabel", cfg.includeLabel)
            },
        )

        return root.toString()
    }

    private fun parseAlarms(arr: JSONArray): List<AlarmItem> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val daysArr = o.optJSONArray("repeatDays") ?: JSONArray()
            val days = (0 until daysArr.length()).map { daysArr.getInt(it) }.toSet()
            val uri = if (o.isNull("ringtoneUri")) null else o.optString("ringtoneUri")
            AlarmItem(
                hour = o.getInt("hour"),
                minute = o.getInt("minute"),
                isActive = o.optBoolean("isActive", true),
                repeatDays = days,
                ringtoneUri = uri,
                volume = o.optDouble("volume", 1.0).toFloat(),
                vibrationEnabled = o.optBoolean("vibrationEnabled", true),
                label = o.optString("label", ""),
                repeatLabel = o.optString("repeatLabel", ""),
            )
        }

    private fun parseStats(arr: JSONArray): List<AlarmStatEvent> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val silenced = if (o.isNull("silencedAtMillis")) null else o.optLong("silencedAtMillis")
            AlarmStatEvent(
                alarmId = o.optInt("alarmId", 0),
                alarmLabel = o.optString("alarmLabel", ""),
                isRepeating = o.optBoolean("isRepeating", false),
                startedAtMillis = o.getLong("startedAtMillis"),
                silencedAtMillis = silenced,
                endedAtMillis = o.getLong("endedAtMillis"),
                reactionSeconds = o.optInt("reactionSeconds", 0),
                dismissalMethod = o.optString("dismissalMethod", AlarmStatEvent.METHOD_MANUAL),
                luxAtSilence = o.optDouble("luxAtSilence", 0.0).toFloat(),
                retriggerCount = o.optInt("retriggerCount", 0),
                monitorDurationMinutes = o.optInt("monitorDurationMinutes", 30),
            )
        }
}
