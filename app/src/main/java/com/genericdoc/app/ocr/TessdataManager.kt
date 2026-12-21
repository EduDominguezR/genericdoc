package com.genericdoc.app.ocr

import android.graphics.Bitmap
import android.util.Log
import com.genericdoc.app.logging.AppLog
import java.io.File
import java.io.InputStream

interface AssetTessdataSource {
    fun listTrainedDataAssets(): List<String>
    fun openAsset(fileName: String): InputStream
}

interface TesseractSession {
    fun init(dataPath: String, language: String): Boolean
    fun setImage(bitmap: Bitmap)
    fun extractText(): String
    fun extractWords(): List<OcrWord>
    fun recycle()
}

data class TessdataCopyReport(
    val tessdataDir: File,
    val copiedFiles: List<String>,
    val skippedExistingFiles: List<String>,
    val missingRequiredLanguages: List<String>,
    val corruptFiles: List<String>,
    val errors: List<String>
) {
    val hasAllRequiredLanguages: Boolean
        get() = missingRequiredLanguages.isEmpty() && corruptFiles.isEmpty()
}

object TessdataManager {
    private const val TAG = "GenericDocTessdata"
    const val MIN_VALID_TRAINEDDATA_BYTES = 1024L
    val BUNDLED_LANGUAGES = listOf("eng", "spa")
    val BUNDLED_ASSET_FILES = setOf("eng.traineddata", "spa.traineddata")
    const val OCR_LANGUAGE_SPEC = "spa+eng"

    fun ensureCopied(
        source: AssetTessdataSource,
        tessdataDir: File,
        minValidBytes: Long = MIN_VALID_TRAINEDDATA_BYTES
    ): TessdataCopyReport {
        if (!tessdataDir.exists()) {
            tessdataDir.mkdirs()
        }

        val copied = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val corrupt = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val assetFiles = try {
            source.listTrainedDataAssets().filter { it in BUNDLED_ASSET_FILES }
        } catch (t: Throwable) {
            safeLogE(TAG, "No se pudieron listar eng.traineddata y spa.traineddata en assets/tessdata", t)
            AppLog.error("ocr", "No se pudieron listar modelos OCR", t)
            errors.add("No se pudieron leer los modelos de idioma incluidos: ${t.localizedMessage ?: t.javaClass.simpleName}")
            emptyList()
        }

        for (fileName in assetFiles) {
            val dest = File(tessdataDir, fileName)
            if (dest.exists() && dest.isFile && dest.length() >= minValidBytes) {
                skipped.add(fileName)
                continue
            }

            if (dest.exists() && dest.length() < minValidBytes) {
                dest.delete()
            }

            val tmp = File(tessdataDir, "$fileName.tmp")
            try {
                var totalBytes = 0L
                source.openAsset(fileName).use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            totalBytes += read
                        }
                    }
                }
                if (totalBytes < minValidBytes || !tmp.exists() || tmp.length() < minValidBytes) {
                    tmp.delete()
                    corrupt.add(fileName)
                    errors.add("El archivo $fileName parece incompleto o corrupto ($totalBytes bytes).")
                } else {
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                    copied.add(fileName)
                }
            } catch (t: Throwable) {
                tmp.delete()
                safeLogE(TAG, "Error copiando $fileName desde assets", t)
                AppLog.error("ocr", "Error copiando modelo OCR", t)
                errors.add("Error copiando $fileName: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }
        }

        val installed = listInstalledLanguages(tessdataDir, minValidBytes)
        val missingRequired = BUNDLED_LANGUAGES.filterNot { installed.contains(it) }
        if (missingRequired.isNotEmpty()) {
            val missingNames = missingRequired.joinToString(", ") { "$it.traineddata" }
            errors.add("Faltan archivos de idioma en assets/tessdata: $missingNames")
        }

        return TessdataCopyReport(
            tessdataDir = tessdataDir,
            copiedFiles = copied,
            skippedExistingFiles = skipped,
            missingRequiredLanguages = missingRequired,
            corruptFiles = corrupt,
            errors = errors
        )
    }

    fun listInstalledLanguages(
        tessdataDir: File,
        minValidBytes: Long = MIN_VALID_TRAINEDDATA_BYTES
    ): List<String> {
        return tessdataDir.listFiles()
            ?.filter {
                it.isFile &&
                    it.name in BUNDLED_ASSET_FILES &&
                    it.length() >= minValidBytes
            }
            ?.map { it.name.removeSuffix(".traineddata") }
            ?.sorted()
            .orEmpty()
    }

    internal fun safeLogE(tag: String, message: String, tr: Throwable? = null) {
        try {
            if (tr != null) Log.e(tag, message, tr) else Log.e(tag, message)
        } catch (_: Throwable) {
            // Pure JVM unit test stub ignores android.util.Log
        }
    }

    internal fun safeLogD(tag: String, message: String) {
        try {
            Log.d(tag, message)
        } catch (_: Throwable) {
            // Pure JVM unit test stub ignores android.util.Log
        }
    }
}
