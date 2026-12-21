package com.genericdoc.app.ocr

import android.content.Context
import android.graphics.Bitmap
import com.genericdoc.app.R
import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.Closeable
import java.io.File
import java.io.InputStream

private class AndroidAssetTessdataSource(
    private val context: Context
) : AssetTessdataSource {
    override fun listTrainedDataAssets(): List<String> {
        return context.assets.list("tessdata").orEmpty().toList()
    }

    override fun openAsset(fileName: String): InputStream {
        return context.assets.open("tessdata/$fileName")
    }
}

private class AndroidTesseractSession : TesseractSession {
    private val tess = TessBaseAPI()

    override fun init(dataPath: String, language: String): Boolean {
        return tess.init(dataPath, language)
    }

    override fun setImage(bitmap: Bitmap) {
        tess.setImage(bitmap)
    }

    override fun extractText(): String {
        return tess.utF8Text?.trim().orEmpty()
    }

    override fun extractWords(): List<OcrWord> {
        val words = mutableListOf<OcrWord>()
        val iterator = tess.resultIterator ?: return words
        try {
            iterator.begin()
            val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
            while (true) {
                val wordText = iterator.getUTF8Text(level)?.trim()
                val box = iterator.getBoundingBox(level)
                if (!wordText.isNullOrEmpty() && box != null && box.size == 4) {
                    words.add(
                        OcrWord(
                            text = wordText,
                            left = box[0].toFloat(),
                            top = box[1].toFloat(),
                            right = box[2].toFloat(),
                            bottom = box[3].toFloat()
                        )
                    )
                }
                if (!iterator.next(level)) break
            }
        } finally {
            runCatching { iterator.delete() }
        }
        return words
    }

    override fun recycle() {
        runCatching { tess.recycle() }
    }
}

/**
 * Reusable Tesseract OCR session for a batch of pages.
 * Calls init() once on first recognition and recycle() once when closed.
 */
class OcrBatchSession internal constructor(
    private val sessionFactory: () -> TesseractSession,
    private val dataPath: String,
    private val installedLanguages: List<String>,
    private val missingBundledLanguages: List<String> = emptyList(),
    private val context: Context? = null,
    private val maxLongSidePx: Int = OcrEngine.OCR_MAX_LONG_SIDE_PX
) : Closeable {
    private var activeSession: TesseractSession? = null
    private var initAttempted = false
    private var initFailureResult: OcrPageResult? = null
    private var closed = false

    fun recognize(
        bitmap: Bitmap?,
        origWidth: Int = bitmap?.width ?: 0,
        origHeight: Int = bitmap?.height ?: 0
    ): OcrPageResult {
        check(!closed) { "La sesion OCR del lote ya fue cerrada." }
        val langSpec = TessdataManager.OCR_LANGUAGE_SPEC

        if (!installedLanguages.containsAll(TessdataManager.BUNDLED_LANGUAGES)) {
            val missingHint = if (missingBundledLanguages.isNotEmpty()) {
                missingBundledLanguages.joinToString(", ") { "$it.traineddata" }
            } else {
                "eng.traineddata, spa.traineddata"
            }
            return OcrPageResult(
                fullText = "",
                words = emptyList(),
                languageUsed = langSpec,
                engineMessage = context?.getString(R.string.ocr_missing_models, missingHint)
                    ?: "Missing OCR language models ($missingHint).",
                initSucceeded = false
            )
        }

        if (!initAttempted) {
            initAttempted = true
            try {
                val created = sessionFactory()
                activeSession = created
                val ok = created.init(dataPath, langSpec)
                if (!ok) {
                    TessdataManager.safeLogE(
                        OcrEngine.TAG,
                        "Tesseract init() devolvio false para $langSpec en $dataPath"
                    )
                    initFailureResult = OcrPageResult(
                        fullText = "",
                        words = emptyList(),
                        languageUsed = langSpec,
                        engineMessage = context?.getString(R.string.ocr_init_failed, langSpec)
                            ?: "OCR init failed ($langSpec).",
                        initSucceeded = false
                    )
                }
            } catch (t: Throwable) {
                TessdataManager.safeLogE(OcrEngine.TAG, "Error inicializando Tesseract OCR", t)
                AppLog.error("ocr", "Error inicializando Tesseract", t)
                initFailureResult = OcrPageResult(
                    fullText = "",
                    words = emptyList(),
                    languageUsed = langSpec,
                    engineMessage = context?.getString(R.string.ocr_runtime_error, t.javaClass.simpleName)
                        ?: "OCR unavailable (${t.javaClass.simpleName}).",
                    initSucceeded = false
                )
            }
        }

        initFailureResult?.let { return it }
        val session = activeSession ?: return OcrPageResult(
            fullText = "",
            words = emptyList(),
            languageUsed = langSpec,
            engineMessage = context?.getString(R.string.ocr_init_failed, langSpec)
                ?: "OCR init failed ($langSpec).",
            initSucceeded = false
        )

        if (bitmap == null || bitmap.isRecycled) {
            return OcrPageResult(
                fullText = "",
                words = emptyList(),
                languageUsed = langSpec,
                engineMessage = context?.getString(R.string.ocr_image_unavailable, langSpec)
                    ?: "Image unavailable for OCR ($langSpec).",
                initSucceeded = true
            )
        }

        val startNs = System.nanoTime()
        val targetDims = CaptureResolutionHelper.computeScaledDimensions(
            width = bitmap.width,
            height = bitmap.height,
            maxLongSidePx = maxLongSidePx
        )
        val scaledBitmap = if (targetDims.width != bitmap.width || targetDims.height != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, targetDims.width, targetDims.height, true)
        } else {
            bitmap
        }

        return try {
            session.setImage(scaledBitmap)
            val text = session.extractText()
            val rawWords = session.extractWords()
            val targetOrigW = origWidth.coerceAtLeast(bitmap.width).coerceAtLeast(1)
            val targetOrigH = origHeight.coerceAtLeast(bitmap.height).coerceAtLeast(1)
            val rescaledWords = OcrEngine.rescaleWords(
                words = rawWords,
                fromWidth = scaledBitmap.width,
                fromHeight = scaledBitmap.height,
                toWidth = targetOrigW,
                toHeight = targetOrigH
            )
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            TessdataManager.safeLogD(
                OcrEngine.TAG,
                "OCR pagina completado en ${elapsedMs}ms (${bitmap.width}x${bitmap.height} -> ${scaledBitmap.width}x${scaledBitmap.height}, ${rescaledWords.size} palabras)"
            )
            OcrPageResult(
                fullText = text,
                words = rescaledWords,
                languageUsed = langSpec,
                engineMessage = context?.getString(R.string.ocr_completed, langSpec, rescaledWords.size)
                    ?: "OCR completed ($langSpec, ${rescaledWords.size} words)",
                initSucceeded = true,
                sourceWidth = targetOrigW,
                sourceHeight = targetOrigH
            )
        } catch (t: Throwable) {
            TessdataManager.safeLogE(OcrEngine.TAG, "Error ejecutando Tesseract OCR", t)
            AppLog.error("ocr", "Error ejecutando Tesseract OCR", t)
            OcrPageResult(
                fullText = "",
                words = emptyList(),
                languageUsed = langSpec,
                engineMessage = context?.getString(R.string.ocr_runtime_error, t.javaClass.simpleName)
                    ?: "OCR unavailable (${t.javaClass.simpleName}).",
                initSucceeded = false
            )
        } finally {
            BitmapLifecycle.recycleIfNotIn(scaledBitmap, bitmap)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { activeSession?.recycle() }
        activeSession = null
    }
}

object OcrEngine {
    internal const val TAG = "GenericDocOcr"
    private const val TESSDATA_DIR = "tessdata"
    const val OCR_MAX_LONG_SIDE_PX = 2500

    fun tessdataDir(context: Context): File = File(context.filesDir, TESSDATA_DIR)

    fun ensureTessdataReady(context: Context): TessdataCopyReport {
        val dataDir = tessdataDir(context)
        return TessdataManager.ensureCopied(
            source = AndroidAssetTessdataSource(context),
            tessdataDir = dataDir
        )
    }

    fun availableLanguages(context: Context): List<String> {
        val report = ensureTessdataReady(context)
        return TessdataManager.listInstalledLanguages(report.tessdataDir)
    }

    fun rescaleWords(
        words: List<OcrWord>,
        fromWidth: Int,
        fromHeight: Int,
        toWidth: Int,
        toHeight: Int
    ): List<OcrWord> {
        if (words.isEmpty() || fromWidth <= 0 || fromHeight <= 0 || toWidth <= 0 || toHeight <= 0) {
            return words
        }
        if (fromWidth == toWidth && fromHeight == toHeight) {
            return words
        }
        val sx = toWidth.toFloat() / fromWidth.toFloat()
        val sy = toHeight.toFloat() / fromHeight.toFloat()
        return words.map { w ->
            OcrWord(
                text = w.text,
                left = (w.left * sx).coerceIn(0f, toWidth.toFloat()),
                top = (w.top * sy).coerceIn(0f, toHeight.toFloat()),
                right = (w.right * sx).coerceIn(0f, toWidth.toFloat()),
                bottom = (w.bottom * sy).coerceIn(0f, toHeight.toFloat())
            )
        }
    }

    fun openBatchSession(
        context: Context,
        maxLongSidePx: Int = OCR_MAX_LONG_SIDE_PX
    ): OcrBatchSession {
        val report = ensureTessdataReady(context)
        val installed = TessdataManager.listInstalledLanguages(report.tessdataDir)
        return OcrBatchSession(
            sessionFactory = { AndroidTesseractSession() },
            dataPath = context.filesDir.absolutePath,
            installedLanguages = installed,
            missingBundledLanguages = report.missingRequiredLanguages,
            context = context,
            maxLongSidePx = maxLongSidePx
        )
    }

    fun openBatchSessionWithFactory(
        sessionFactory: () -> TesseractSession,
        dataPath: String,
        installedLanguages: List<String>,
        missingBundledLanguages: List<String> = emptyList(),
        context: Context? = null,
        maxLongSidePx: Int = OCR_MAX_LONG_SIDE_PX
    ): OcrBatchSession = OcrBatchSession(
        sessionFactory = sessionFactory,
        dataPath = dataPath,
        installedLanguages = installedLanguages,
        missingBundledLanguages = missingBundledLanguages,
        context = context,
        maxLongSidePx = maxLongSidePx
    )

    fun checkHealth(context: Context): TesseractHealthStatus {
        val report = ensureTessdataReady(context)
        val installed = TessdataManager.listInstalledLanguages(report.tessdataDir)
        val dataPath = context.filesDir.absolutePath
        if (!report.hasAllRequiredLanguages) {
            return TesseractHealthStatus(
                dataPath = dataPath,
                availableLanguages = installed,
                missingBundledLanguages = report.missingRequiredLanguages,
                initLanguageSpec = TessdataManager.OCR_LANGUAGE_SPEC,
                initSucceeded = false,
                detailMessage = report.errors.firstOrNull()
                    ?: context.getString(R.string.ocr_health_missing, report.tessdataDir.absolutePath)
            )
        }

        var session: TesseractSession? = null
        return try {
            session = AndroidTesseractSession()
            val ok = session.init(dataPath, TessdataManager.OCR_LANGUAGE_SPEC)
            TesseractHealthStatus(
                dataPath = dataPath,
                availableLanguages = installed,
                missingBundledLanguages = emptyList(),
                initLanguageSpec = TessdataManager.OCR_LANGUAGE_SPEC,
                initSucceeded = ok,
                detailMessage = if (ok) {
                    context.getString(R.string.ocr_health_ok, TessdataManager.OCR_LANGUAGE_SPEC, dataPath)
                } else {
                    context.getString(R.string.ocr_health_false, TessdataManager.OCR_LANGUAGE_SPEC, dataPath)
                }
            )
        } catch (t: Throwable) {
            TessdataManager.safeLogE(TAG, "Fallo verificando Tesseract init()", t)
            AppLog.error("ocr", "Fallo verificando Tesseract init()", t)
            val detail = t.localizedMessage ?: t.javaClass.simpleName
            TesseractHealthStatus(
                dataPath = dataPath,
                availableLanguages = installed,
                missingBundledLanguages = report.missingRequiredLanguages,
                initLanguageSpec = TessdataManager.OCR_LANGUAGE_SPEC,
                initSucceeded = false,
                detailMessage = context.getString(R.string.ocr_health_error, detail)
            )
        } finally {
            session?.recycle()
        }
    }

    fun recognizePage(
        context: Context,
        bitmap: Bitmap,
        origWidth: Int = bitmap.width,
        origHeight: Int = bitmap.height
    ): OcrPageResult {
        return openBatchSession(context).use { batch ->
            batch.recognize(bitmap = bitmap, origWidth = origWidth, origHeight = origHeight)
        }
    }

    fun recognizeWithSession(
        sessionFactory: () -> TesseractSession,
        dataPath: String,
        installedLanguages: List<String>,
        missingBundledLanguages: List<String> = emptyList(),
        bitmap: Bitmap?,
        context: Context? = null,
        origWidth: Int = bitmap?.width ?: 0,
        origHeight: Int = bitmap?.height ?: 0
    ): OcrPageResult {
        return openBatchSessionWithFactory(
            sessionFactory = sessionFactory,
            dataPath = dataPath,
            installedLanguages = installedLanguages,
            missingBundledLanguages = missingBundledLanguages,
            context = context
        ).use { batch ->
            batch.recognize(bitmap = bitmap, origWidth = origWidth, origHeight = origHeight)
        }
    }
}
