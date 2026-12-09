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

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.dsalmun.luxalarm.data.AlarmItem
import com.dsalmun.luxalarm.data.AlarmStatEvent
import com.dsalmun.luxalarm.testing.FakeAlarmRepository
import java.util.Calendar
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NewFeaturesTest {
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("lux_alarm_settings", Context.MODE_PRIVATE).edit { clear() }
        context.getSharedPreferences("lux_alarm_partner_sharing", Context.MODE_PRIVATE).edit {
            clear()
        }
    }

    @Test
    fun qrCodeHelper_encodesDecodesAndGeneratesBitmap() {
        val raw =
            QrCodeHelper.encodePairingQr(
                name = "Partner 1",
                relayUrl = "https://ntfy.sh/luxalarm-abc",
                publicKeyBase64 = "PUB123",
                sharedKeyBase64 = "KEY123",
            )
        val decoded = QrCodeHelper.decodePairingQr(raw)
        assertNotNull(decoded)
        assertEquals("Partner 1", decoded.name)
        assertEquals("https://ntfy.sh/luxalarm-abc", decoded.relayUrl)
        assertEquals("PUB123", decoded.publicKeyBase64)
        assertEquals("KEY123", decoded.sharedKeyBase64)

        val bitmap = QrCodeHelper.generateQrBitmap(raw, 128)
        assertEquals(128, bitmap.width)
        assertEquals(128, bitmap.height)
    }

    @Test
    fun multiPartner_supportsUpToThreePartnersAndEscalationDelay() {
        val manager = PartnerSharingManager(context)
        manager.addPartnerWithServerlessChannel("Alice")
        manager.addPartnerWithServerlessChannel("Bob")
        manager.addPartnerWithServerlessChannel("Charlie")

        val cfg = manager.getConfig()
        assertEquals(3, cfg.partners.size)
        assertEquals(listOf("Alice", "Bob", "Charlie"), cfg.partners.map { it.name })
        assertTrue(cfg.escalationEnabled)
        assertEquals(10, cfg.escalationDelayMinutes)

        manager.removePartner(cfg.partners[1].id)
        assertEquals(2, manager.getConfig().partners.size)
    }

    @Test
    fun backupAndRestore_roundTripsAlarmsSettingsAndStats() = runTest {
        val repo = FakeAlarmRepository()
        val settings = SettingsManager(context)
        val partnerManager = PartnerSharingManager(context)

        val alarm =
            AlarmItem(
                id = 1,
                hour = 6,
                minute = 45,
                repeatDays = setOf(Calendar.MONDAY, Calendar.WEDNESDAY),
                label = "Gym",
                repeatLabel = "Weekday Gym",
            )
        val stat =
            AlarmStatEvent(
                id = 1,
                alarmId = 1,
                alarmLabel = "Weekday Gym",
                isRepeating = true,
                startedAtMillis = 1_700_000_000_000L,
                silencedAtMillis = 1_700_000_005_000L,
                endedAtMillis = 1_700_000_005_000L,
                reactionSeconds = 5,
                dismissalMethod = AlarmStatEvent.METHOD_AUTO_LIGHT,
                luxAtSilence = 210f,
                retriggerCount = 0,
                monitorDurationMinutes = 30,
            )
        repo.setAlarms(listOf(alarm))
        repo.recordAlarmStat(stat)
        settings.setRequiredLuxLevel(180f)
        settings.setBedtimeInsightsEnabled(false)
        settings.setBedtimeTime(23, 0)
        partnerManager.addPartnerWithServerlessChannel("Alice")

        val encryptedBytes =
            BackupManager.buildEncryptedBackupBytes(repo, settings, partnerManager, "pass1234")

        // Wipe everything before restoring
        val restoredRepo = FakeAlarmRepository()
        settings.setRequiredLuxLevel(50f)
        settings.setBedtimeInsightsEnabled(true)
        partnerManager.revokePartnerSharing()

        val result =
            BackupManager.restoreFromEncryptedBytes(
                encryptedBytes,
                "pass1234",
                restoredRepo,
                settings,
                partnerManager,
            )

        assertEquals(1, result.alarmsCount)
        assertEquals(1, result.statsCount)
        assertEquals(180f, settings.getRequiredLuxLevel())
        assertEquals(false, settings.getBedtimeInsightsEnabled())
        assertEquals(23, settings.getBedtimeHour())
        assertEquals("Alice", partnerManager.getConfig().partners.single().name)
        assertEquals("Weekday Gym", restoredRepo.getAllAlarmsSnapshot().single().repeatLabel)
    }

    @Test
    fun weeklyWakeWindows_groupsRecentSessionsByHour() {
        val now = 1_700_000_000_000L
        val events =
            listOf(
                AlarmStatEvent(
                    alarmId = 1,
                    startedAtMillis = now - 60_000L,
                    endedAtMillis = now,
                    reactionSeconds = 6,
                    dismissalMethod = AlarmStatEvent.METHOD_AUTO_LIGHT,
                    luxAtSilence = 240f,
                ),
            )
        val buckets = StatsCalculator.computeWeeklyWakeWindows(events, now)
        assertEquals(1, buckets.size)
        assertEquals(240, buckets.single().avgLux)
        assertEquals(6, buckets.single().avgReactionSeconds)
    }
}
