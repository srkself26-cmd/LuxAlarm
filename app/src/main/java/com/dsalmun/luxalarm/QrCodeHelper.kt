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

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject

data class PairingQrPayload(
    val name: String,
    val relayUrl: String,
    val publicKeyBase64: String,
    val sharedKeyBase64: String,
)

object QrCodeHelper {
    fun encodePairingQr(
        name: String,
        relayUrl: String,
        publicKeyBase64: String,
        sharedKeyBase64: String,
    ): String =
        JSONObject()
            .apply {
                put("v", 1)
                put("name", name)
                put("relay", relayUrl)
                put("pub", publicKeyBase64)
                put("key", sharedKeyBase64)
            }
            .toString()

    fun decodePairingQr(raw: String): PairingQrPayload? {
        return try {
            val obj = JSONObject(raw.trim())
            val relay = obj.optString("relay")
            if (relay.isBlank()) return null
            PairingQrPayload(
                name = obj.optString("name", "Partner").ifBlank { "Partner" },
                relayUrl = relay,
                publicKeyBase64 = obj.optString("pub", ""),
                sharedKeyBase64 = obj.optString("key", ""),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }
}
