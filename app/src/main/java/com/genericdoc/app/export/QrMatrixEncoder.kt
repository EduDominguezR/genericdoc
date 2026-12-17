package com.genericdoc.app.export

import android.util.Log
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Offline QR Code encoder backed by ZXing Core (`com.google.zxing:core`, Apache 2.0).
 * Supports payloads of 80+ UTF-8 bytes across QR versions 1..40 with ECC Level M.
 */
object QrMatrixEncoder {
    private const val TAG = "QrMatrixEncoder"

    // Constante unica del sello: debe apuntar al repositorio real antes de publicar una release.
    const val STAMP_URL = "https://genericdoc.org"
    const val QUIET_ZONE_MODULES = 4

    fun encode(payload: String = STAMP_URL): Array<BooleanArray> {
        require(payload.isNotEmpty()) { "El contenido del QR no puede estar vacio." }
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 0
        )
        val bitMatrix = QRCodeWriter().encode(
            payload,
            BarcodeFormat.QR_CODE,
            0,
            0,
            hints
        )
        val width = bitMatrix.width
        val height = bitMatrix.height
        return Array(height) { r ->
            BooleanArray(width) { c ->
                bitMatrix[c, r]
            }
        }
    }

    fun encodeOrNull(payload: String = STAMP_URL): Array<BooleanArray>? {
        return try {
            encode(payload)
        } catch (t: Throwable) {
            runCatching { Log.w(TAG, "No se pudo codificar el QR del sello; se omitira el sello.", t) }
            null
        }
    }
}
