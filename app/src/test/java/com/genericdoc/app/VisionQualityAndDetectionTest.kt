package com.genericdoc.app

import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.PointF2D
import com.genericdoc.app.vision.QualityWarning
import com.genericdoc.app.vision.RecyclableHandle
import com.genericdoc.app.vision.VisionAnalyzerLogic
import com.genericdoc.app.vision.VisionThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionQualityAndDetectionTest {

    @Test
    fun `detecta hoja clara centrada sobre fondo oscuro y ordena cuatro esquinas`() {
        val w = 100
        val h = 120
        val sample = createSampleDocumentLuma(
            width = w,
            height = h,
            docLeft = 18,
            docTop = 20,
            docRight = 82,
            docBottom = 102,
            bgLuma = 25.0,
            docLuma = 230.0
        )

        val quad = VisionAnalyzerLogic.detectBrightSheetQuadFromLuma(sample, w, h)
        assertNotNull(quad)
        quad!!
        assertTrue(quad.topLeft.x < quad.topRight.x)
        assertTrue(quad.topLeft.y < quad.bottomLeft.y)
        assertTrue(quad.bottomLeft.x < quad.bottomRight.x)
        assertEquals(0.18f, quad.topLeft.x, 0.02f)
        assertEquals(0.81f, quad.bottomRight.x, 0.02f)
    }

    @Test
    fun `devuelve null cuando no hay documento visible en fondo uniforme`() {
        val w = 80
        val h = 80
        val blankDark = DoubleArray(w * h) { 35.0 }

        val quad = VisionAnalyzerLogic.detectBrightSheetQuadFromLuma(blankDark, w, h)
        assertNull(quad)

        val warning = VisionAnalyzerLogic.evaluateQualityWarning(
            hasQuad = false,
            meanLuma = 120.0,
            laplacianVariance = 150.0,
            shadowRange = 10.0
        )
        assertEquals(QualityWarning.NO_DOCUMENT, warning)
    }

    @Test
    fun `aviso de poca luz cuando luminancia media es menor al umbral`() {
        val warning = VisionAnalyzerLogic.evaluateQualityWarning(
            hasQuad = true,
            meanLuma = VisionThresholds.LOW_LIGHT_MEAN_LUMA - 10.0,
            laplacianVariance = 160.0,
            shadowRange = 12.0
        )
        assertEquals(QualityWarning.LOW_LIGHT, warning)
    }

    @Test
    fun `aviso de imagen borrosa cuando varianza del Laplaciano es baja`() {
        val w = 60
        val h = 60
        val smoothGrad = DoubleArray(w * h) { idx ->
            val x = idx % w
            120.0 + (x * 0.25)
        }
        val lapVar = VisionAnalyzerLogic.computeLaplacianVarianceFromLuma(smoothGrad, w, h)
        assertTrue(lapVar < VisionThresholds.BLUR_LAPLACIAN_VARIANCE_THRESHOLD)

        val warning = VisionAnalyzerLogic.evaluateQualityWarning(
            hasQuad = true,
            meanLuma = 140.0,
            laplacianVariance = lapVar,
            shadowRange = 10.0
        )
        assertEquals(QualityWarning.BLURRY, warning)
    }

    @Test
    fun `aviso de sombra al comparar cuadricula 3x3 sobre el area del documento`() {
        val w = 90
        val h = 90
        val shadowed = DoubleArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            // Esquina inferior derecha con sombra marcada frente a esquina superior izquierda iluminada
            if (x >= 55 && y >= 55) 75.0 else 210.0
        }
        val quad = DocumentQuad(
            topLeft = NormalizedPoint(0.1f, 0.1f),
            topRight = NormalizedPoint(0.9f, 0.1f),
            bottomRight = NormalizedPoint(0.9f, 0.9f),
            bottomLeft = NormalizedPoint(0.1f, 0.9f)
        )

        val shadowRange = VisionAnalyzerLogic.computeShadowGridRangeFromLuma(shadowed, w, h, quad)
        assertTrue(shadowRange > VisionThresholds.SHADOW_MAX_MIN_DIFF_THRESHOLD)

        val warning = VisionAnalyzerLogic.evaluateQualityWarning(
            hasQuad = true,
            meanLuma = 160.0,
            laplacianVariance = 140.0,
            shadowRange = shadowRange
        )
        assertEquals(QualityWarning.SHADOW, warning)
    }

    @Test
    fun `documento nitido e iluminado de forma uniforme no emite avisos`() {
        val w = 60
        val h = 60
        // Patron de alto contraste nitido (texto simulado) con iluminacion uniforme
        val sharpDoc = DoubleArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (y % 6 == 0 && x in 10..50) 40.0 else 215.0
        }
        val lapVar = VisionAnalyzerLogic.computeLaplacianVarianceFromLuma(sharpDoc, w, h)
        val shadowRange = VisionAnalyzerLogic.computeShadowGridRangeFromLuma(sharpDoc, w, h, null)

        val warning = VisionAnalyzerLogic.evaluateQualityWarning(
            hasQuad = true,
            meanLuma = 180.0,
            laplacianVariance = lapVar,
            shadowRange = shadowRange
        )
        assertEquals(QualityWarning.NONE, warning)
    }

    @Test
    fun `ordena correctamente cuatro vertices desordenados`() {
        val shuffled = listOf(
            PointF2D(80f, 95f), // bottomRight
            PointF2D(10f, 15f), // topLeft
            PointF2D(12f, 92f), // bottomLeft
            PointF2D(85f, 10f)  // topRight
        )
        val ordered = VisionAnalyzerLogic.orderAndNormalizeQuad(shuffled, 100f, 100f)
        assertEquals(0.10f, ordered.topLeft.x, 0.001f)
        assertEquals(0.85f, ordered.topRight.x, 0.001f)
        assertEquals(0.80f, ordered.bottomRight.x, 0.001f)
        assertEquals(0.12f, ordered.bottomLeft.x, 0.001f)
    }

    private class FakeRecyclableHandle : RecyclableHandle {
        override var isRecycled: Boolean = false
            private set
        var recycleCalls: Int = 0
            private set

        override fun recycle() {
            recycleCalls++
            isRecycled = true
        }
    }

    @Test
    fun `recycleHandleIfNotIn nunca recicla cuando entrada y salida son el mismo objeto`() {
        val original = FakeRecyclableHandle()
        val warpedSame = original
        val finalResult = warpedSame

        val recycled = BitmapLifecycle.recycleHandleIfNotIn(
            original,
            warpedSame,
            finalResult
        )

        assertFalse(recycled)
        assertFalse(original.isRecycled)
        assertEquals(0, original.recycleCalls)
        assertFalse(finalResult.isRecycled)
    }

    @Test
    fun `recycleHandleIfNotIn recicla instancia intermedia distinta y evita doble reciclado`() {
        val original = FakeRecyclableHandle()
        val warped = FakeRecyclableHandle()
        val finalResult = FakeRecyclableHandle()

        val firstRecycle = BitmapLifecycle.recycleHandleIfNotIn(warped, original, finalResult)
        val secondRecycle = BitmapLifecycle.recycleHandleIfNotIn(warped, original, finalResult)

        assertTrue(firstRecycle)
        assertTrue(warped.isRecycled)
        assertEquals(1, warped.recycleCalls)
        assertFalse(secondRecycle)
        assertFalse(original.isRecycled)
        assertFalse(finalResult.isRecycled)
    }

    @Test
    fun `recycleHandleIfNotIn admite nulos sin fallar`() {
        val keep = FakeRecyclableHandle()
        assertFalse(BitmapLifecycle.recycleHandleIfNotIn<FakeRecyclableHandle>(null, keep))
        assertFalse(keep.isRecycled)
    }

    private fun createSampleDocumentLuma(
        width: Int,
        height: Int,
        docLeft: Int,
        docTop: Int,
        docRight: Int,
        docBottom: Int,
        bgLuma: Double,
        docLuma: Double
    ): DoubleArray {
        return DoubleArray(width * height) { idx ->
            val x = idx % width
            val y = idx / width
            if (x in docLeft until docRight && y in docTop until docBottom) docLuma else bgLuma
        }
    }
}
