package com.genericdoc.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.min

data class SignatureStroke(
    val points: List<NormalizedPoint>
)

object BitmapOverlayRenderer {
    /**
     * Nota: devuelve el mismo [source] sin copiar cuando no hay trazos de firma ni marca de agua
     * (o si falla `Bitmap.copy`). El llamador debe usar [BitmapLifecycle.recycleIfNotIn] antes de reciclar.
     */
    fun applyOverlays(
        source: Bitmap,
        signatureStrokes: List<SignatureStroke>,
        watermarkText: String
    ): Bitmap {
        check(!source.isRecycled) { "Bitmap de origen ya liberado al aplicar firma/marca de agua." }
        if (signatureStrokes.isEmpty() && watermarkText.isBlank()) {
            return source
        }

        val out = source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()

        if (watermarkText.isNotBlank()) {
            val cleanMark = watermarkText.trim()
            val textSize = (min(w, h) * 0.085f).coerceIn(28f, 140f)
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(68, 79, 70, 229)
                this.textSize = textSize
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            canvas.save()
            canvas.rotate(-32f, w * 0.5f, h * 0.5f)
            canvas.drawText(cleanMark, w * 0.5f, h * 0.5f, wmPaint)
            canvas.drawText(cleanMark, w * 0.5f, h * 0.25f, wmPaint)
            canvas.drawText(cleanMark, w * 0.5f, h * 0.78f, wmPaint)
            canvas.restore()
        }

        if (signatureStrokes.isNotEmpty()) {
            val sigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(20, 24, 82)
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = (min(w, h) * 0.0075f).coerceIn(3f, 14f)
            }
            // Coloca la firma en el cuadrante inferior derecho de la pagina
            val boxLeft = w * 0.54f
            val boxTop = h * 0.78f
            val boxW = w * 0.38f
            val boxH = h * 0.16f

            for (stroke in signatureStrokes) {
                if (stroke.points.size < 2) continue
                val path = Path()
                val first = stroke.points.first()
                path.moveTo(boxLeft + first.x * boxW, boxTop + first.y * boxH)
                for (i in 1 until stroke.points.size) {
                    val p = stroke.points[i]
                    path.lineTo(boxLeft + p.x * boxW, boxTop + p.y * boxH)
                }
                canvas.drawPath(path, sigPaint)
            }
        }
        return out
    }
}
