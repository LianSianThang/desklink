package com.desklink.app.core.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Frames on the wire are `[uint32LE headerLength][UTF-8 JSON header][JPEG]`.
 * The header carries the capture size, sequence, fps and remote cursor.
 */
object FrameParser {
    data class Parsed(
        val header: JsonObject,
        val jpegOffset: Int,
        val jpegLength: Int
    ) {
        val width: Int get() = header["w"]?.jsonPrimitive?.intOrNull ?: 0
        val height: Int get() = header["h"]?.jsonPrimitive?.intOrNull ?: 0
        val fps: Double get() = header["fps"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val sequence: Long
            get() = header["seq"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        val cursorX: Float?
            get() = header["cursor"]?.let { element ->
                runCatching { element.jsonObject["x"]?.jsonPrimitive?.doubleOrNull?.toFloat() }.getOrNull()
            }
        val cursorY: Float?
            get() = header["cursor"]?.let { element ->
                runCatching { element.jsonObject["y"]?.jsonPrimitive?.doubleOrNull?.toFloat() }.getOrNull()
            }
    }

    fun parse(bytes: ByteArray): Parsed? {
        if (bytes.size < 8) return null
        val headerLength = (bytes[0].toInt() and 0xff) or
            ((bytes[1].toInt() and 0xff) shl 8) or
            ((bytes[2].toInt() and 0xff) shl 16) or
            ((bytes[3].toInt() and 0xff) shl 24)
        if (headerLength < 2 || headerLength > 8192) return null
        if (bytes.size < 4 + headerLength + 2) return null

        val header = runCatching {
            Json.parseToJsonElement(String(bytes, 4, headerLength, Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: return null

        val jpegOffset = 4 + headerLength
        if (bytes[jpegOffset] != 0xFF.toByte() || bytes[jpegOffset + 1] != 0xD8.toByte()) return null
        val width = header["w"]?.jsonPrimitive?.intOrNull ?: return null
        val height = header["h"]?.jsonPrimitive?.intOrNull ?: return null
        if (width <= 0 || height <= 0) return null

        return Parsed(header, jpegOffset, bytes.size - jpegOffset)
    }

    fun decode(bytes: ByteArray, frame: Parsed): ImageBitmap? {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inJustDecodeBounds = false
        }
        val bitmap: Bitmap = BitmapFactory.decodeByteArray(bytes, frame.jpegOffset, frame.jpegLength, options)
            ?: return null
        return bitmap.asImageBitmap()
    }
}
