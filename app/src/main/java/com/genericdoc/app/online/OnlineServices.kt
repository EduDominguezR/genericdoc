package com.genericdoc.app.online

import java.io.ByteArrayOutputStream

sealed interface OnlineActionResult {
    data class Success(val message: String, val payloadBytes: ByteArray? = null) : OnlineActionResult
    data class UnavailableInOfflineBuild(val reason: String) : OnlineActionResult
    data class Failed(val reason: String) : OnlineActionResult
}

/**
 * Contrato de servicios opcionales con red.
 * En el build offline (debug/release F-Droid) solo existe la implementacion vacia sin permisos ni clases de red.
 * En el build online solo se ofrece la mejora opcional por pagina.
 */
interface OnlineServices {
    val isOnlineFlavorSupported: Boolean
    val isConnectionActive: Boolean

    suspend fun enhancePageRemote(
        strippedJpegBytes: ByteArray,
        endpointUrl: String
    ): OnlineActionResult
}

object JpegMetadataSanitizer {
    /**
     * Elimina segmentos APP1 (EXIF/XMP), APP2..APP15 y COM de un buffer JPEG sin alterar los datos de imagen.
     */
    fun stripExifMetadata(jpegBytes: ByteArray): ByteArray {
        if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return jpegBytes
        }
        val out = ByteArrayOutputStream(jpegBytes.size)
        out.write(0xFF)
        out.write(0xD8)

        var pos = 2
        while (pos + 1 < jpegBytes.size) {
            if (jpegBytes[pos] != 0xFF.toByte()) {
                out.write(jpegBytes, pos, jpegBytes.size - pos)
                break
            }
            while (pos < jpegBytes.size && jpegBytes[pos] == 0xFF.toByte()) {
                pos++
            }
            if (pos >= jpegBytes.size) break
            val marker = jpegBytes[pos].toInt() and 0xFF
            pos++

            if (marker == 0xDA || marker == 0xD9) {
                out.write(0xFF)
                out.write(marker)
                if (pos < jpegBytes.size) {
                    out.write(jpegBytes, pos, jpegBytes.size - pos)
                }
                break
            }

            if (marker == 0x00 || marker in 0xD0..0xD7) {
                out.write(0xFF)
                out.write(marker)
                continue
            }

            if (pos + 1 >= jpegBytes.size) break
            val segLen = ((jpegBytes[pos].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > jpegBytes.size) {
                out.write(0xFF)
                out.write(marker)
                out.write(jpegBytes, pos, jpegBytes.size - pos)
                break
            }

            val isMetadataSegment = (marker in 0xE1..0xEF) || marker == 0xFE
            if (!isMetadataSegment) {
                out.write(0xFF)
                out.write(marker)
                out.write(jpegBytes, pos, segLen)
            }
            pos += segLen
        }
        return out.toByteArray()
    }

    fun hasExifApp1(jpegBytes: ByteArray): Boolean {
        if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return false
        }
        var pos = 2
        while (pos + 3 < jpegBytes.size) {
            if (jpegBytes[pos] != 0xFF.toByte()) break
            val marker = jpegBytes[pos + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) break
            if (marker == 0xE1) return true
            val segLen = ((jpegBytes[pos + 2].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 3].toInt() and 0xFF)
            if (segLen < 2) break
            pos += 2 + segLen
        }
        return false
    }
}
