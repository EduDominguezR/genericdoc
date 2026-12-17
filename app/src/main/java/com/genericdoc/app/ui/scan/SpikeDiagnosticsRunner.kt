package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.BitmapFactory
import android.util.Log
import com.genericdoc.app.R
import com.genericdoc.app.export.PdfBoxPdfGenerator
import com.genericdoc.app.export.PdfPageInput
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ocr.OcrEngine
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class SpikeDiagnosticsRunner(
    private val app: Application,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<ScanUiState>
) {
    fun runPhase0Spike() {
        uiState.update {
            it.copy(
                spike = it.spike.copy(
                    isRunning = true,
                    statusMessage = app.getString(R.string.vm_spike_running)
                )
            )
        }
        scope.launch(Dispatchers.IO) {
            try {
                executeSpikeDiagnostic()
            } catch (t: Throwable) {
                Log.e(TAG, "Error ejecutando diagnóstico Spike", t)
                val detail = t.localizedMessage ?: t.javaClass.simpleName
                uiState.update {
                    it.copy(
                        spike = it.spike.copy(
                            isRunning = false,
                            statusMessage = app.getString(R.string.vm_spike_error, detail)
                        )
                    )
                }
            }
        }
    }

    private fun executeSpikeDiagnostic() {
        val cvOk = VisionEngine.ensureInitialized()
        val health = OcrEngine.checkHealth(app)
        val langs = health.availableLanguages

        val sampleBitmap = runCatching {
            app.assets.open("sample_doc.png").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()

        if (sampleBitmap == null) {
            uiState.update {
                it.copy(
                    spike = it.spike.copy(
                        isRunning = false,
                        openCvOk = cvOk,
                        pdfBoxOk = false,
                        tesseractHealth = health,
                        statusMessage = app.getString(R.string.vm_spike_decode_fail)
                    ),
                    save = it.save.copy(availableLanguages = langs)
                )
            }
            return
        }

        val quad = VisionEngine.detectDocumentQuad(sampleBitmap) ?: DocumentQuad.defaultInset(0.05f)
        val warped = VisionEngine.warpPerspective(sampleBitmap, quad, 0)
        val enhanced = VisionEngine.applyFilter(warped, FilterPreset.ENHANCED)
        BitmapLifecycle.recycleIfNotIn(warped, sampleBitmap, enhanced)
        val ocr = OcrEngine.recognizePage(app, enhanced)
        val pdfTest = runCatching {
            PdfBoxPdfGenerator.buildSearchablePdf(
                pages = listOf(PdfPageInput(bitmap = enhanced, words = ocr.words)),
                pageSize = PdfPageSize.A4,
                includeOcrLayer = true
            ).bytes.isNotEmpty()
        }.getOrDefault(false)

        val summary = if (ocr.fullText.isNotBlank()) {
            app.getString(R.string.vm_spike_ok, ocr.words.size, ocr.languageUsed)
        } else {
            app.getString(R.string.vm_spike_partial, ocr.engineMessage)
        }

        uiState.update {
            it.copy(
                spike = SpikeState(
                    isRunning = false,
                    openCvOk = cvOk,
                    pdfBoxOk = pdfTest,
                    tesseractHealth = health,
                    originalBitmap = sampleBitmap,
                    warpedBitmap = enhanced,
                    detectedQuad = quad,
                    recognizedText = ocr.fullText,
                    statusMessage = summary
                ),
                save = it.save.copy(availableLanguages = langs)
            )
        }
    }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
