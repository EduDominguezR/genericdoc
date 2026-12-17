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
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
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

                    val scale = computeScaleFactor(width, height, VisionThresholds.LIVE_ANALYSIS_MAX_SIDE_PX)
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

                    val orientedGray = applyRotation(yResizedMat, yRotatedMat, rotationDegrees)
                    val kernel = morphKernel ?: Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
                        .also { morphKernel = it }

                    val quad = detectQuadFromGrayReusable(
                        gray = orientedGray,
                        blurred = blurredMat,
                        edges = edgesMat,
                        dilated = dilatedMat,
                        kernel = kernel,
                        hierarchy = hierarchyMat
                    )
                    val meanLuma = Core.mean(orientedGray).`val`[0]
                    val lapVariance = computeLaplacianVarianceReusable(orientedGray, lapMat, meanMat, stdDevMat)
                    val shadowRange = computeShadowGridRange(orientedGray, quad)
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
            val scale = computeScaleFactor(src.cols(), src.rows(), VisionThresholds.ANALYSIS_MAX_SIDE_PX)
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

            val quad = detectQuadFromGray(gray)
            val meanLuma = Core.mean(gray).`val`[0]
            val lapVariance = computeLaplacianVariance(gray)
            val shadowRange = computeShadowGridRange(gray, quad)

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
        rotationDegrees: Int = 0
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
                return warpPerspectiveSinglePass(inputBitmap, quad, rotationDegrees)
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
        rotationDegrees: Int
    ): Bitmap {
        val src = Mat()
        val dst = Mat()
        val rotated = Mat()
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
            val targetWidth = max(64, max(widthTop, widthBottom).roundToInt())

            val heightLeft = hypot(bl.x - tl.x, bl.y - tl.y)
            val heightRight = hypot(br.x - tr.x, br.y - tr.y)
            val targetHeight = max(64, max(heightLeft, heightRight).roundToInt())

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

            val finalMat = applyRotation(dst, rotated, rotationDegrees)
            val result = Bitmap.createBitmap(finalMat.cols(), finalMat.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(finalMat, result)
            return result
        } finally {
            src.release()
            dst.release()
            rotated.release()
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
        contrastScale: Float = 1f
    ): Bitmap {
        if (!ensureInitialized()) return bitmap

        val src = Mat()
        val adjusted = Mat()
        val work = Mat()
        val out = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            // Ajuste lineal de contraste y brillo: dst = src * alpha + beta
            val alpha = contrastScale.toDouble().coerceIn(0.5, 2.2)
            val beta = (brightnessOffset * 100.0).coerceIn(-80.0, 80.0)
            src.convertTo(adjusted, -1, alpha, beta)

            when (preset) {
                FilterPreset.ORIGINAL -> {
                    adjusted.copyTo(out)
                }
                FilterPreset.GRAYSCALE -> {
                    Imgproc.cvtColor(adjusted, work, Imgproc.COLOR_RGBA2GRAY)
                    Imgproc.cvtColor(work, out, Imgproc.COLOR_GRAY2RGBA)
                }
                FilterPreset.BLACK_AND_WHITE -> {
                    Imgproc.cvtColor(adjusted, work, Imgproc.COLOR_RGBA2GRAY)
                    val bw = Mat()
                    try {
                        Imgproc.GaussianBlur(work, work, Size(3.0, 3.0), 0.0)
                        Imgproc.adaptiveThreshold(
                            work,
                            bw,
                            255.0,
                            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                            Imgproc.THRESH_BINARY,
                            VisionThresholds.ADAPTIVE_THRESH_BLOCK_SIZE,
                            VisionThresholds.ADAPTIVE_THRESH_C
                        )
                        Imgproc.cvtColor(bw, out, Imgproc.COLOR_GRAY2RGBA)
                    } finally {
                        bw.release()
                    }
                }
                FilterPreset.ENHANCED -> {
                    // Mejora contraste local con CLAHE en luminancia Lab y realce de nitidez
                    val bgr = Mat()
                    val lab = Mat()
                    val channels = ArrayList<Mat>(3)
                    val clahe = Imgproc.createCLAHE(VisionThresholds.ENHANCED_CLAHE_CLIP_LIMIT, Size(8.0, 8.0))
                    val sharp = Mat()
                    try {
                        Imgproc.cvtColor(adjusted, bgr, Imgproc.COLOR_RGBA2BGR)
                        Imgproc.cvtColor(bgr, lab, Imgproc.COLOR_BGR2Lab)
                        Core.split(lab, channels)
                        clahe.apply(channels[0], channels[0])
                        Core.merge(channels, lab)
                        Imgproc.cvtColor(lab, bgr, Imgproc.COLOR_Lab2BGR)
                        Imgproc.GaussianBlur(bgr, sharp, Size(0.0, 0.0), 1.5)
                        Core.addWeighted(bgr, 1.35, sharp, -0.35, 0.0, bgr)
                        Imgproc.cvtColor(bgr, out, Imgproc.COLOR_BGR2RGBA)
                    } finally {
                        bgr.release()
                        lab.release()
                        channels.forEach { it.release() }
                        sharp.release()
                    }
                }
            }

            val result = Bitmap.createBitmap(out.cols(), out.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(out, result)
            return result
        } catch (t: Throwable) {
            Log.e(TAG, "Error aplicando filtro $preset con OpenCV", t)
            return bitmap
        } finally {
            runCatching { src.release() }
            runCatching { adjusted.release() }
            runCatching { work.release() }
            runCatching { out.release() }
        }
    }

    private fun detectQuadFromGray(gray: Mat): DocumentQuad? {
        val blurred = Mat()
        val edges = Mat()
        val dilated = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        val hierarchy = Mat()
        try {
            return detectQuadFromGrayReusable(
                gray = gray,
                blurred = blurred,
                edges = edges,
                dilated = dilated,
                kernel = kernel,
                hierarchy = hierarchy
            )
        } finally {
            blurred.release()
            edges.release()
            dilated.release()
            kernel.release()
            hierarchy.release()
        }
    }

    private fun detectQuadFromGrayReusable(
        gray: Mat,
        blurred: Mat,
        edges: Mat,
        dilated: Mat,
        kernel: Mat,
        hierarchy: Mat
    ): DocumentQuad? {
        val contours = ArrayList<MatOfPoint>()
        try {
            Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(
                blurred,
                edges,
                VisionThresholds.CANNY_THRESHOLD_LOW,
                VisionThresholds.CANNY_THRESHOLD_HIGH
            )
            Imgproc.dilate(edges, dilated, kernel)
            Imgproc.findContours(
                dilated,
                contours,
                hierarchy,
                Imgproc.RETR_EXTERNAL,
                Imgproc.CHAIN_APPROX_SIMPLE
            )

            val imageArea = (gray.cols() * gray.rows()).toDouble()
            val minArea = imageArea * VisionThresholds.MIN_DOCUMENT_AREA_RATIO
            var bestArea = 0.0
            var bestQuad: Array<Point>? = null

            for (contour in contours) {
                val area = Imgproc.contourArea(contour)
                if (area < minArea || area <= bestArea) continue

                val contour2f = MatOfPoint2f(*contour.toArray())
                val approx2f = MatOfPoint2f()
                val approxInt = MatOfPoint()
                try {
                    val peri = Imgproc.arcLength(contour2f, true)
                    Imgproc.approxPolyDP(
                        contour2f,
                        approx2f,
                        VisionThresholds.QUAD_APPROX_EPSILON_FACTOR * peri,
                        true
                    )
                    val pts = approx2f.toArray()
                    if (pts.size == 4) {
                        approx2f.convertTo(approxInt, CvType.CV_32S)
                        if (Imgproc.isContourConvex(approxInt)) {
                            bestArea = area
                            bestQuad = pts
                        }
                    }
                } finally {
                    contour2f.release()
                    approx2f.release()
                    approxInt.release()
                }
            }

            val quadPts = bestQuad ?: return null
            return orderAndNormalizeQuad(quadPts, gray.cols().toFloat(), gray.rows().toFloat())
        } finally {
            contours.forEach { it.release() }
        }
    }

    private fun orderAndNormalizeQuad(
        pts: Array<Point>,
        width: Float,
        height: Float
    ): DocumentQuad {
        val sortedBySum = pts.sortedBy { it.x + it.y }
        val topLeft = sortedBySum.first()
        val bottomRight = sortedBySum.last()
        val remaining = pts.filter { it !== topLeft && it !== bottomRight }
        val sortedByDiff = remaining.sortedBy { it.y - it.x }
        val topRight = sortedByDiff.first()
        val bottomLeft = sortedByDiff.last()

        fun norm(p: Point) = NormalizedPoint(
            x = (p.x.toFloat() / width).coerceIn(0f, 1f),
            y = (p.y.toFloat() / height).coerceIn(0f, 1f)
        )

        return DocumentQuad(
            topLeft = norm(topLeft),
            topRight = norm(topRight),
            bottomRight = norm(bottomRight),
            bottomLeft = norm(bottomLeft)
        )
    }

    private fun computeLaplacianVariance(gray: Mat): Double {
        val lap = Mat()
        val mean = MatOfDouble()
        val stdDev = MatOfDouble()
        try {
            return computeLaplacianVarianceReusable(gray, lap, mean, stdDev)
        } finally {
            lap.release()
            mean.release()
            stdDev.release()
        }
    }

    private fun computeLaplacianVarianceReusable(
        gray: Mat,
        lap: Mat,
        mean: MatOfDouble,
        stdDev: MatOfDouble
    ): Double {
        Imgproc.Laplacian(gray, lap, CvType.CV_64F)
        Core.meanStdDev(lap, mean, stdDev)
        val sigma = stdDev.get(0, 0)?.get(0) ?: 0.0
        return sigma * sigma
    }

    private fun computeShadowGridRange(gray: Mat, quad: DocumentQuad?): Double {
        val roiRect = if (quad != null) {
            val xs = quad.asList().map { it.x }
            val ys = quad.asList().map { it.y }
            val left = ((xs.minOrNull() ?: 0f) * gray.cols()).roundToInt().coerceIn(0, gray.cols() - 1)
            val top = ((ys.minOrNull() ?: 0f) * gray.rows()).roundToInt().coerceIn(0, gray.rows() - 1)
            val right = ((xs.maxOrNull() ?: 1f) * gray.cols()).roundToInt().coerceIn(left + 1, gray.cols())
            val bottom = ((ys.maxOrNull() ?: 1f) * gray.rows()).roundToInt().coerceIn(top + 1, gray.rows())
            Rect(left, top, max(3, right - left), max(3, bottom - top))
        } else {
            Rect(
                gray.cols() / 6,
                gray.rows() / 6,
                max(3, (gray.cols() * 2) / 3),
                max(3, (gray.rows() * 2) / 3)
            )
        }

        val roi = Mat(gray, roiRect)
        try {
            val grid = VisionThresholds.SHADOW_GRID_SIZE
            val cellW = max(1, roi.cols() / grid)
            val cellH = max(1, roi.rows() / grid)
            var minCell = 255.0
            var maxCell = 0.0

            for (row in 0 until grid) {
                for (col in 0 until grid) {
                    val x = col * cellW
                    val y = row * cellH
                    val w = min(cellW, roi.cols() - x)
                    val h = min(cellH, roi.rows() - y)
                    if (w <= 0 || h <= 0) continue
                    val cell = Mat(roi, Rect(x, y, w, h))
                    val mean = Core.mean(cell).`val`[0]
                    cell.release()
                    minCell = min(minCell, mean)
                    maxCell = max(maxCell, mean)
                }
            }
            return (maxCell - minCell).coerceAtLeast(0.0)
        } finally {
            roi.release()
        }
    }

    private fun applyRotation(src: Mat, dst: Mat, degrees: Int): Mat {
        val norm = ((degrees % 360) + 360) % 360
        return when (norm) {
            90 -> {
                Core.rotate(src, dst, Core.ROTATE_90_CLOCKWISE)
                dst
            }
            180 -> {
                Core.rotate(src, dst, Core.ROTATE_180)
                dst
            }
            270 -> {
                Core.rotate(src, dst, Core.ROTATE_90_COUNTERCLOCKWISE)
                dst
            }
            else -> src
        }
    }

    private fun computeScaleFactor(width: Int, height: Int, maxSide: Int): Double {
        val longest = max(width, height)
        return if (longest > maxSide) maxSide.toDouble() / longest.toDouble() else 1.0
    }
}
