package com.genericdoc.app.ui.scan

import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.data.prefs.SettingsRepository
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.PdfCompression
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ScanSettingsCoordinator(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val onSettingsApplied: () -> Unit
) {
    fun observeSettings() {
        scope.launch {
            settingsRepository.settingsFlow.collect { prefs ->
                NetworkGate.setMode(prefs.appMode)
                uiState.update { state ->
                    state.copy(
                        settingsLoaded = true,
                        themeMode = prefs.themeMode,
                        settings = prefs,
                        save = state.save.copy(
                            format = prefs.defaultFormat,
                            pageSize = prefs.defaultPageSize,
                            compression = prefs.pdfCompression,
                            includeOcr = prefs.defaultIncludeOcr
                        )
                    )
                }
                onSettingsApplied()
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        scope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setDefaultPageSize(size: PdfPageSize) {
        scope.launch { settingsRepository.setDefaultPageSize(size) }
    }

    fun setDefaultFormat(format: ExportFormat) {
        scope.launch { settingsRepository.setDefaultFormat(format) }
    }

    fun setDefaultIncludeOcr(enabled: Boolean) {
        scope.launch { settingsRepository.setDefaultIncludeOcr(enabled) }
    }

    fun setCaptureQuality(quality: CaptureQuality) {
        scope.launch { settingsRepository.setCaptureQuality(quality) }
    }

    fun setPdfCompression(compression: PdfCompression) {
        scope.launch { settingsRepository.setPdfCompression(compression) }
    }

    fun setAppMode(mode: AppOperationMode) {
        NetworkGate.setMode(mode)
        scope.launch { settingsRepository.setAppMode(mode) }
    }

    fun setAppModeDialogShown(shown: Boolean) {
        scope.launch { settingsRepository.setAppModeDialogShown(shown) }
    }

    fun setLastUpdateCheckAt(timestampMs: Long) {
        scope.launch { settingsRepository.setLastUpdateCheckAt(timestampMs) }
    }

    fun setOnlineEnabled(enabled: Boolean) {
        scope.launch { settingsRepository.setOnlineEnabled(enabled) }
    }

    fun setCustomEnhanceUrl(url: String) {
        scope.launch { settingsRepository.setCustomEnhanceUrl(url) }
    }

    fun completeTutorial() {
        scope.launch { settingsRepository.setTutorialCompleted(true) }
    }

    fun dismissContextualTip(screen: String) {
        scope.launch { settingsRepository.markTipSeen(screen) }
    }

    fun setGenericDocStampEnabled(enabled: Boolean) {
        scope.launch { settingsRepository.setGenericDocStampEnabled(enabled) }
    }

    fun setAutoCaptureEnabled(enabled: Boolean) {
        scope.launch { settingsRepository.setAutoCaptureEnabled(enabled) }
    }

    fun setAutoCheckUpdatesEnabled(enabled: Boolean) {
        scope.launch { settingsRepository.setAutoCheckUpdatesEnabled(enabled) }
    }

    fun recordActualCameraResolution(width: Int, height: Int) {
        val label = CaptureResolutionHelper.formatResolutionLabel(width, height)
        if (label == uiState.value.settings.lastActualResolution) return
        scope.launch { settingsRepository.setLastActualResolution(label) }
    }
}
