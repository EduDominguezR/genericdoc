package com.genericdoc.app.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.camera.core.ImageProxy
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

object VisionEngine {
    private const val TAG = "GenericDocVision"
    const val UI_DISPLAY_MAX_SIDE_PX = 1280

    @Volatile
    private var initialized = false

    fun ensureInitialized(): Boolean {
        if (initialized) return true
        val ok = try {
            OpenCVLoader.initLocal()
        } catch (t: Throwable) {
            Log.e(TAG, "Error inicializando OpenCV (posible UnsatisfiedLinkError)", t)
            false
        }
        initialized = ok
        return ok
    }

    /**
     * Analizador reutilizable para ImageAnalysis: lee directamente el plano Y (luminancia)
     * del ImageProxy, escala a ~640 px en OpenCV y reutiliza buffers Mat entre fotogramas.
     */
    class LiveFrameAnalyzer : Closeable {
        private val lock = Any()
        private var released = false
        private var yBytes = ByteArray(0)
        private val yFullMat = Mat()
        private val yResizedMat = Mat()
        private val yRotatedMat = Mat()
        private val blurredMat = Mat()
        private val edgesMat = Mat()
        private val dilatedMat = Mat()
        private val hierarchyMat = Mat()
        private val lapMat = Mat()
        private val meanMat = MatOfDouble()
        private val stdDevMat = MatOfDouble()
        private var morphKernel: Mat? = null

        fun analyzeImageProxy(imageProxy: ImageProxy): FrameAnalysisResult {
            val plane = imageProxy.planes.firstOrNull()
                ?: return emptyResult()
            return analyzeYPlane(
                yBuffer = plane.buffer,
                width = imageProxy.width,
                height = imageProxy.height,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride,
                rotationDegrees = imageProxy.imageInfo.rotationDegrees
            )
        }

        fun analyzeYPlane(
            yBuffer: ByteBuffer,
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int,
            rotationDegrees: Int
        ): FrameAnalysisResult {
            if (!ensureInitialized() || width <= 0 || height <= 0) {
                return emptyResult()
            }
            synchronized(lock) {
                if (released) return emptyResult()
                try {
                    val required = width * height
                    if (yBytes.size < required) {
                        yBytes = ByteArray(required)
                    }
                    copyYPlaneBytes(yBuffer, width, height, rowStride, pixelStride, yBytes)

                    if (yFullMat.rows() != height || yFullMat.cols() != width || yFullMat.type() != CvType.CV_8UC1) {
                        yFullMat.create(height, width, CvType.CV_8UC1)
                    }
                    yFullMat.put(0, 0, yBytes, 0, required)

                    val scale = VisionOpenCvOps.computeScaleFactor(width, height, VisionThresholds.LIVE_ANALYSIS_MAX_SIDE_PX)
                    val targetW = max(1, (width * scale).roundToInt())
                    val targetH = max(1, (height * scale).roundToInt())
                    if (scale < 1.0) {
                        Imgproc.resize(
                            yFullMat,
                            yResizedMat,
                            Size(targetW.toDouble(), targetH.toDouble()),
                            0.0,
                            0.0,
                            Imgproc.INTER_AREA
                        )
                    } else {
                        yFullMat.copyTo(yResizedMat)
                    }

                    val orientedGray = VisionOpenCvOps.applyRotation(yResizedMat, yRotatedMat, rotationDegrees)
                    val kernel = morphKernel ?: Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
                        .also { morphKernel = it }

                    val quad = VisionOpenCvOps.detectQuadFromGrayReusable(
                        gray = orientedGray,
                        blurred = blurredMat,
                        edges = edgesMat,
                        dilated = dilatedMat,
                        kernel = kernel,
                        hierarchy = hierarchyMat
                    )
                    val meanLuma = Core.mean(orientedGray).`val`[0]
                    val lapVariance = VisionOpenCvOps.computeLaplacianVarianceReusable(orientedGray, lapMat, meanMat, stdDevMat)
                    val shadowRange = VisionOpenCvOps.computeShadowGridRange(orientedGray, quad)
                    val warning = VisionAnalyzerLogic.evaluateQualityWarning(
                        hasQuad = quad != null,
                        meanLuma = meanLuma,
                        laplacianVariance = lapVariance,
                        shadowRange = shadowRange
                    )
                    return FrameAnalysisResult(
                        quad = quad,
                        warning = warning,
                        meanLuma = meanLuma,
                        laplacianVariance = lapVariance,
                        shadowRange = shadowRange
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "Error analizando plano Y en vivo con OpenCV", t)
                    return emptyResult()
                }
            }
        }

        private fun copyYPlaneBytes(
            buffer: ByteBuffer,
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int,
            out: ByteArray
        ) {
            val dup = buffer.duplicate().apply { rewind() }
            if (pixelStride == 1 && rowStride == width) {
                dup.get(out, 0, width * height)
                return
            }
            val rowLimit = dup.limit()
            if (pixelStride == 1) {
                var dstOffset = 0
                for (row in 0 until height) {
                    val srcOffset = row * rowStride
                    if (srcOffset + width > rowLimit) break
                    dup.position(srcOffset)
                    dup.get(out, dstOffset, width)
                    dstOffset += width
                }
            } else {
                var dstOffset = 0
                for (row in 0 until height) {
                    val rowStart = row * rowStride
                    for (col in 0 until width) {
                        val idx = rowStart + col * pixelStride
                        out[dstOffset++] = if (idx < rowLimit) dup.get(idx) else 0
                    }
                }
            }
        }

        private fun emptyResult() = FrameAnalysisResult(
            quad = null,
            warning = QualityWarning.NO_DOCUMENT,
            meanLuma = 0.0,
            laplacianVariance = 0.0,
            shadowRange = 0.0
        )

        override fun close() {
            synchronized(lock) {
                if (released) return
                released = true
                runCatching { yFullMat.release() }
                runCatching { yResizedMat.release() }
                runCatching { yRotatedMat.release() }
                runCatching { blurredMat.release() }
                runCatching { edgesMat.release() }
                runCatching { dilatedMat.release() }
                runCatching { hierarchyMat.release() }
                runCatching { lapMat.release() }
                runCatching { meanMat.release() }
                runCatching { stdDevMat.release() }
                runCatching { morphKernel?.release() }
                morphKernel = null
                yBytes = ByteArray(0)
            }
        }
    }

    fun analyzeFrame(bitmap: Bitmap): FrameAnalysisResult {
        if (!ensureInitialized()) {
            return FrameAnalysisResult(
                quad = null,
                warning = QualityWarning.NO_DOCUMENT,
                meanLuma = 0.0,
                laplacianVariance = 0.0,
                shadowRange = 0.0
            )
        }

        val src = Mat()
        val resized = Mat()
        val gray = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            val scale = VisionOpenCvOps.computeScaleFactor(src.cols(), src.rows(), VisionThresholds.ANALYSIS_MAX_SIDE_PX)
            if (scale < 1.0) {
                Imgproc.resize(
                    src,
                    resized,
                    Size((src.cols() * scale).roundToInt().toDouble(), (src.rows() * scale).roundToInt().toDouble()),
                    0.0,
                    0.0,
                    Imgproc.INTER_AREA
                )
            } else {
                src.copyTo(resized)
            }

            Imgproc.cvtColor(resized, gray, Imgproc.COLOR_RGBA2GRAY)

            val quad = VisionOpenCvOps.detectQuadFromGray(gray)
            val meanLuma = Core.mean(gray).`val`[0]
            val lapVariance = VisionOpenCvOps.computeLaplacianVariance(gray)
            val shadowRange = VisionOpenCvOps.computeShadowGridRange(gray, quad)

            // Un solo aviso a la vez, priorizando legibilidad para el usuario
            val warning = VisionAnalyzerLogic.evaluateQualityWarning(
                hasQuad = quad != null,
                meanLuma = meanLuma,
                laplacianVariance = lapVariance,
                shadowRange = shadowRange
            )

            return FrameAnalysisResult(
                quad = quad,
                warning = warning,
                meanLuma = meanLuma,
                laplacianVariance = lapVariance,
                shadowRange = shadowRange
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Error analizando fotograma con OpenCV", t)
            return FrameAnalysisResult(
                quad = null,
                warning = QualityWarning.NO_DOCUMENT,
                meanLuma = 0.0,
                laplacianVariance = 0.0,
                shadowRange = 0.0
            )
        } finally {
            runCatching { src.release() }
            runCatching { resized.release() }
            runCatching { gray.release() }
        }
    }

    fun detectDocumentQuad(bitmap: Bitmap): DocumentQuad? {
        return analyzeFrame(bitmap).quad
    }

    fun decodeUriSampled(
        context: Context,
        uri: Uri,
        maxLongSidePx: Int = 4096
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val sample = CaptureResolutionHelper.computeInSampleSize(
                rawWidth = bounds.outWidth,
                rawHeight = bounds.outHeight,
                maxLongSidePx = maxLongSidePx
            )
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error decodificando imagen desde URI", t)
            null
        }
    }

    fun decodeFileSampled(
        filePath: String,
        maxLongSidePx: Int = UI_DISPLAY_MAX_SIDE_PX
    ): Bitmap? {
        val file = File(filePath)
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, bounds)
            val sample = CaptureResolutionHelper.computeInSampleSize(
                rawWidth = bounds.outWidth,
                rawHeight = bounds.outHeight,
                maxLongSidePx = maxLongSidePx
            )
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeFile(filePath, opts) ?: return null
            val scaled = downscaleToMaxSide(decoded, maxLongSidePx)
            BitmapLifecycle.recycleIfNotIn(decoded, scaled)
            scaled
        } catch (t: Throwable) {
            Log.e(TAG, "Error decodificando imagen reducida $filePath", t)
            null
        }
    }

    fun decodeFileFullResSafe(
        filePath: String,
        maxLongSidePx: Int = 4096
    ): Bitmap? {
        val file = File(filePath)
        if (!file.exists()) return null
        val limits = intArrayOf(maxLongSidePx, 2800, 1800, 1280)
        for (limit in limits) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(filePath, bounds)
                val sample = CaptureResolutionHelper.computeInSampleSize(
                    rawWidth = bounds.outWidth,
                    rawHeight = bounds.outHeight,
                    maxLongSidePx = limit
                )
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeFile(filePath, opts)
                if (bmp != null) return bmp
            } catch (oom: OutOfMemoryError) {
                Log.w(TAG, "OOM decodificando a $limit px, reintentando menor resolución", oom)
                System.gc()
            } catch (t: Throwable) {
                Log.e(TAG, "Error decodificando $filePath", t)
                return null
            }
        }
        return null
    }

    fun saveBitmapJpeg(bitmap: Bitmap, targetFile: File, quality: Int = 92): String {
        check(!bitmap.isRecycled) { "No se puede comprimir un bitmap ya liberado (${targetFile.name})." }
        check(bitmap.width > 0 && bitmap.height > 0) { "Bitmap con dimensiones inválidas (${targetFile.name})." }
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
        FileOutputStream(tmp).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 100), out)
        }
        if (!tmp.renameTo(targetFile)) {
            tmp.copyTo(targetFile, overwrite = true)
            tmp.delete()
        }
        return targetFile.absolutePath
    }

    /**
     * Nota: puede devolver el mismo [bitmap] de entrada sin copiar si sus dimensiones ya caben
     * dentro de [maxLongSidePx]. Usa siempre [BitmapLifecycle.recycleIfNotIn] antes de reciclar.
     */
    fun downscaleToMaxSide(bitmap: Bitmap, maxLongSidePx: Int): Bitmap {
        val target = CaptureResolutionHelper.computeScaledDimensions(
            width = bitmap.width,
            height = bitmap.height,
            maxLongSidePx = maxLongSidePx
        )
        if (target.width == bitmap.width && target.height == bitmap.height) {
            return bitmap
        }
        return Bitmap.createScaledBitmap(bitmap, target.width, target.height, true)
    }

    /**
     * Nota: puede devolver el mismo [bitmap] de entrada si OpenCV no está inicializado o si el
     * respaldo ante fallo devuelve la entrada. Usa siempre [BitmapLifecycle.recycleIfNotIn].
     */
    fun warpPerspective(
        bitmap: Bitmap,
        quad: DocumentQuad,
        rotationDegrees: Int = 0,
        flipHorizontal: Boolean = false,
        deskewAngleDegrees: Double = 0.0
    ): Bitmap {
        if (!ensureInitialized()) return bitmap

        val attemptScales = floatArrayOf(1.0f, 0.7f, 0.5f)
        for (scale in attemptScales) {
            var inputBitmap: Bitmap = bitmap
            try {
                inputBitmap = if (scale < 1.0f) {
                    val sw = (bitmap.width * scale).roundToInt().coerceAtLeast(64)
                    val sh = (bitmap.height * scale).roundToInt().coerceAtLeast(64)
                    Bitmap.createScaledBitmap(bitmap, sw, sh, true)
                } else {
                    bitmap
                }
                return warpPerspectiveSinglePass(
                    bitmap = inputBitmap,
                    quad = quad,
                    rotationDegrees = rotationDegrees,
                    flipHorizontal = flipHorizontal,
                    deskewAngleDegrees = deskewAngleDegrees
                )
            } catch (t: Throwable) {
                Log.e(TAG, "Error en warpPerspective a escala $scale", t)
                if (t is OutOfMemoryError) System.gc()
            } finally {
                BitmapLifecycle.recycleIfNotIn(inputBitmap, bitmap)
            }
        }
        return try {
            downscaleToMaxSide(bitmap, 1600)
        } catch (t: Throwable) {
            Log.e(TAG, "Error reduciendo imagen de respaldo", t)
            bitmap
        }
    }

    private fun warpPerspectiveSinglePass(
        bitmap: Bitmap,
        quad: DocumentQuad,
        rotationDegrees: Int,
        flipHorizontal: Boolean,
        deskewAngleDegrees: Double
    ): Bitmap {
        val src = Mat()
        val dst = Mat()
        val deskewed = Mat()
        val rotated = Mat()
        val flipped = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            val w = src.cols().toDouble()
            val h = src.rows().toDouble()

            val tl = Point(quad.topLeft.x * w, quad.topLeft.y * h)
            val tr = Point(quad.topRight.x * w, quad.topRight.y * h)
            val br = Point(quad.bottomRight.x * w, quad.bottomRight.y * h)
            val bl = Point(quad.bottomLeft.x * w, quad.bottomLeft.y * h)

            val widthTop = hypot(tr.x - tl.x, tr.y - tl.y)
            val widthBottom = hypot(br.x - bl.x, br.y - bl.y)
            val rawWidth = max(widthTop, widthBottom)

            val heightLeft = hypot(bl.x - tl.x, bl.y - tl.y)
            val heightRight = hypot(br.x - tr.x, br.y - tr.y)
            val rawHeight = max(heightLeft, heightRight)

            val (targetWidth, targetHeight) = AutoAdjust.clampAspectRatio(rawWidth, rawHeight)

            val srcPoints = MatOfPoint2f(tl, tr, br, bl)
            val dstPoints = MatOfPoint2f(
                Point(0.0, 0.0),
                Point((targetWidth - 1).toDouble(), 0.0),
                Point((targetWidth - 1).toDouble(), (targetHeight - 1).toDouble()),
                Point(0.0, (targetHeight - 1).toDouble())
            )
            val transform = Imgproc.getPerspectiveTransform(srcPoints, dstPoints)
            try {
                Imgproc.warpPerspective(
                    src,
                    dst,
                    transform,
                    Size(targetWidth.toDouble(), targetHeight.toDouble()),
                    Imgproc.INTER_CUBIC
                )
            } finally {
                srcPoints.release()
                dstPoints.release()
                transform.release()
            }

            val afterDeskew = if (kotlin.math.abs(deskewAngleDegrees) in VisionThresholds.DESKEW_MIN_ANGLE_DEG..VisionThresholds.DESKEW_MAX_ANGLE_DEG) {
                val center = Point(dst.cols() / 2.0, dst.rows() / 2.0)
                val rotMat = Imgproc.getRotationMatrix2D(center, deskewAngleDegrees, 1.0)
                try {
                    Imgproc.warpAffine(
                        dst,
                        deskewed,
                        rotMat,
                        Size(dst.cols().toDouble(), dst.rows().toDouble()),
                        Imgproc.INTER_CUBIC,
                        Core.BORDER_REPLICATE
                    )
                    deskewed
                } finally {
                    rotMat.release()
                }
            } else {
                dst
            }

            val afterRotate = VisionOpenCvOps.applyRotation(afterDeskew, rotated, rotationDegrees)
            val finalMat = if (flipHorizontal) {
                Core.flip(afterRotate, flipped, 1)
                flipped
            } else {
                afterRotate
            }
            val result = Bitmap.createBitmap(finalMat.cols(), finalMat.rows(), Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(finalMat, result)
            } catch (t: Throwable) {
                BitmapLifecycle.recycleIfNotIn(result)
                throw t
            }
            return result
        } finally {
            src.release()
            dst.release()
            deskewed.release()
            rotated.release()
            flipped.release()
        }
    }

    /**
     * Nota: puede devolver el mismo [bitmap] de entrada si OpenCV no está inicializado o si
     * ocurre un error al aplicar el filtro. Usa siempre [BitmapLifecycle.recycleIfNotIn].
     */
    fun applyFilter(
        bitmap: Bitmap,
        preset: FilterPreset,
        brightnessOffset: Float = 0f,
        contrastScale: Float = 1f,
        intensity: Int = ScanEnhancer.DEFAULT_INTENSITY,
        sharpness: Float = 0f,
        maxLongSidePx: Int = ScanEnhancer.PREVIEW_MAX_SIDE_PX
    ): Bitmap {
        return ScanEnhancer.enhance(
            bitmap = bitmap,
            preset = preset,
            intensity = intensity,
            brightnessOffset = brightnessOffset,
            contrastScale = contrastScale,
            sharpness = sharpness,
            maxLongSidePx = maxLongSidePx
        )
    }
}
