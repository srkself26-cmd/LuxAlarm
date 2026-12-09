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

import com.dsalmun.luxalarm.data.AlarmStatEvent
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StatsAndExcelTest {
    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun filterAndSummarize_computesExpectedMetrics() {
        val now = 1_700_000_000_000L
        val oneDayMs = 24 * 60 * 60 * 1000L
        val events =
            listOf(
                AlarmStatEvent(
                    id = 1,
                    alarmId = 1,
                    alarmLabel = "Morning Run",
                    isRepeating = true,
                    startedAtMillis = now - 2 * oneDayMs,
                    silencedAtMillis = now - 2 * oneDayMs + 10_000L,
                    endedAtMillis = now - 2 * oneDayMs + 10_000L,
                    reactionSeconds = 10,
                    dismissalMethod = AlarmStatEvent.METHOD_AUTO_LIGHT,
                    luxAtSilence = 150f,
                    retriggerCount = 0,
                    monitorDurationMinutes = 30,
                ),
                AlarmStatEvent(
                    id = 2,
                    alarmId = 2,
                    alarmLabel = "Nap",
                    isRepeating = false,
                    startedAtMillis = now - oneDayMs,
                    silencedAtMillis = null,
                    endedAtMillis = now - oneDayMs + 30_000L,
                    reactionSeconds = 30,
                    dismissalMethod = AlarmStatEvent.METHOD_MANUAL,
                    luxAtSilence = 20f,
                    retriggerCount = 1,
                    monitorDurationMinutes = 30,
                ),
            )

        val repeatingOnly =
            StatsCalculator.filterEvents(
                events,
                DateRangeFilter.ALL_TIME,
                AlarmTypeFilter.REPEATING,
                DismissalFilter.ALL,
                now,
            )
        assertEquals(1, repeatingOnly.size)
        assertEquals("Morning Run", repeatingOnly.single().alarmLabel)

        val summary = StatsCalculator.summarize(events)
        assertEquals(2, summary.totalSessions)
        assertEquals(1, summary.autoLightCount)
        assertEquals(1, summary.manualCount)
        assertEquals(50, summary.autoLightRatePercent)
        assertEquals(20, summary.avgReactionSeconds)
        assertEquals(10, summary.fastestReactionSeconds)
        assertEquals(30, summary.slowestReactionSeconds)
        assertEquals(1, summary.totalRetriggers)
        assertEquals(50, summary.relapseRatePercent)
    }

    @Test
    fun excelExporter_writesValidXlsxWithEmbeddedChart() {
        val outFile: File = tempFolder.newFile("stats.xlsx")
        val events =
            listOf(
                AlarmStatEvent(
                    id = 1,
                    alarmId = 7,
                    alarmLabel = "Wake Up",
                    isRepeating = true,
                    startedAtMillis = 1_700_000_000_000L,
                    silencedAtMillis = 1_700_000_012_000L,
                    endedAtMillis = 1_700_000_012_000L,
                    reactionSeconds = 12,
                    dismissalMethod = AlarmStatEvent.METHOD_AUTO_LIGHT,
                    luxAtSilence = 180f,
                    retriggerCount = 0,
                    monitorDurationMinutes = 30,
                ),
            )

        ExcelExporter.writeWorkbook(outFile, events)

        ZipFile(outFile).use { zip ->
            assertNotNull(zip.getEntry("xl/worksheets/sheet1.xml"))
            assertNotNull(zip.getEntry("xl/charts/chart1.xml"))
            assertNotNull(zip.getEntry("xl/drawings/drawing1.xml"))

            val sheetXml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).reader().readText()
            assertTrue(sheetXml.contains("Wake Up"))
            assertTrue(sheetXml.contains("Repeating"))

            val chartXml = zip.getInputStream(zip.getEntry("xl/charts/chart1.xml")).reader().readText()
            assertTrue(chartXml.contains("Lux Alarm Wake-up Timeline"))
            assertTrue(chartXml.contains("c:barChart"))
        }
    }

    @Test
    fun encryptedAlertCrypto_roundTripsPayloadAndGeneratesTopic() {
        val topic = EncryptedAlertCrypto.generateSecureTopicId()
        assertTrue(topic.startsWith("luxalarm-"))
        assertTrue(topic.length > 20)

        val key = EncryptedAlertCrypto.generatePairingKeyBase64()
        val plaintext = """{"event":"WAKE_CONFIRMED","lux":180,"streakDays":3}"""
        val ciphertext = EncryptedAlertCrypto.encryptPayload(plaintext, key)
        val decrypted = EncryptedAlertCrypto.decryptPayload(ciphertext, key)
        assertEquals(plaintext, decrypted)
    }

    @Test
    fun ecdhKeyExchange_derivesIdenticalSharedSecretOnBothSides() {
        val alice = EncryptedAlertCrypto.generateEcKeyPair()
        val bob = EncryptedAlertCrypto.generateEcKeyPair()

        val aliceShared =
            EncryptedAlertCrypto.deriveSharedAesKeyBase64(alice.privateKeyBase64, bob.publicKeyBase64)
        val bobShared =
            EncryptedAlertCrypto.deriveSharedAesKeyBase64(bob.privateKeyBase64, alice.publicKeyBase64)
        assertEquals(aliceShared, bobShared)

        val msg = """{"event":"DARK_RELAPSE","lux":5,"streakDays":2}"""
        val encrypted = EncryptedAlertCrypto.encryptPayload(msg, aliceShared)
        assertEquals(msg, EncryptedAlertCrypto.decryptPayload(encrypted, bobShared))
    }
}
