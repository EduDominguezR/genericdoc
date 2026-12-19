package com.genericdoc.app.ui.scan

import com.genericdoc.app.net.NetworkChecker
import com.genericdoc.app.net.NetworkState
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdatePure
import com.genericdoc.app.online.UpdateService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.coroutineContext

data class UpdateFlowStrings(
    val checking: String,
    val cancelled: String,
    val noCompatibleApk: String,
    val upToDate: String,
    val downloadProgressIndeterminate: String,
    val downloadProgress: (percent: Int) -> String,
    val noConnectionMessage: String,
    val networkLostMessage: String,
    val hostBlocked: String,
    val invalidApk: String
)

/**
 * Pure, JVM-testable controller implementing the manual update state machine
 * with [NetworkChecker] awareness (NONE / UNMETERED / METERED) and mid-download
 * network transition handling.
 */
internal class UpdateFlowController(
    private val scope: CoroutineScope,
    private val updateService: UpdateService,
    private val networkChecker: NetworkChecker,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val strings: UpdateFlowStrings,
    private val currentVersionName: String,
    private val supportedAbis: () -> List<String>,
    private val destinationDirProvider: () -> File,
    private val onVerifiedApk: suspend (File) -> Unit,
    private val onCleanupStaleApks: () -> Unit,
    private val onOpenWifiSettings: () -> Unit,
    private val onOpenExternalUrl: (String) -> Unit
) {
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null

    fun requestCheckForUpdates() {
        when (networkChecker.getNetworkState()) {
            NetworkState.NONE -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            showNoConnectionDialog = true,
                            showMeteredCheckConfirm = false,
                            statusMessage = strings.noConnectionMessage
                        )
                    )
                }
            }
            NetworkState.METERED -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            showMeteredCheckConfirm = true,
                            showNoConnectionDialog = false
                        )
                    )
                }
            }
            NetworkState.UNMETERED -> {
                performCheckForUpdates()
            }
        }
    }

    fun confirmMeteredCheck() {
        uiState.update {
            it.copy(update = it.update.copy(showMeteredCheckConfirm = false))
        }
        if (networkChecker.getNetworkState() == NetworkState.NONE) {
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        showNoConnectionDialog = true,
                        statusMessage = strings.noConnectionMessage
                    )
                )
            }
            return
        }
        performCheckForUpdates()
    }

    fun dismissMeteredCheck() {
        uiState.update {
            it.copy(update = it.update.copy(showMeteredCheckConfirm = false))
        }
    }

    fun dismissNoConnectionDialog() {
        uiState.update {
            it.copy(update = it.update.copy(showNoConnectionDialog = false))
        }
    }

    fun openWifiSettings() {
        uiState.update {
            it.copy(update = it.update.copy(showNoConnectionDialog = false))
        }
        onOpenWifiSettings()
    }

    private fun performCheckForUpdates() {
        updateCheckJob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        isChecking = true,
                        showNoConnectionDialog = false,
                        statusMessage = strings.checking
                    )
                )
            }
            try {
                val outcome = updateService.checkForUpdates(
                    currentVersionName = currentVersionName,
                    supportedAbis = supportedAbis()
                )
                if (updateCheckJob !== currentJob) return@launch
                handleCheckOutcome(outcome)
            } catch (_: CancellationException) {
                if (updateCheckJob === currentJob) {
                    uiState.update {
                        it.copy(update = it.update.copy(statusMessage = strings.cancelled))
                    }
                }
            } finally {
                if (updateCheckJob === currentJob) {
                    uiState.update {
                        it.copy(update = it.update.copy(isChecking = false))
                    }
                }
            }
        }
        updateCheckJob = job
        job.start()
    }

    private fun handleCheckOutcome(outcome: UpdateCheckOutcome) {
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val incompatMsg = if (!outcome.compatibleApkAvailable) {
                    strings.noCompatibleApk
                } else {
                    null
                }
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = incompatMsg,
                            availableUpdate = outcome,
                            downloadProgress = null,
                            downloadedBytes = 0L,
                            totalBytes = outcome.asset?.sizeBytes ?: 0L,
                            downloadedApkPath = null,
                            downloadedDisplayLocation = null,
                            pendingInstallApkPath = null,
                            awaitingInstallPermission = false,
                            showMeteredDownloadConfirm = false,
                            showMidDownloadMeteredPrompt = false,
                            meteredDownloadSizeBytes = outcome.asset?.sizeBytes ?: 0L
                        )
                    )
                }
            }
            UpdateCheckOutcome.UpToDate -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = strings.upToDate,
                            availableUpdate = null
                        )
                    )
                }
            }
            is UpdateCheckOutcome.Failed -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = outcome.reason
                        )
                    )
                }
            }
        }
    }

    fun requestDownloadUpdate(allowMetered: Boolean = false) {
        val available = uiState.value.update.availableUpdate ?: return
        val asset = available.asset ?: return
        val currentNet = networkChecker.getNetworkState()
        when {
            currentNet == NetworkState.NONE -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            showNoConnectionDialog = true,
                            showMeteredDownloadConfirm = false,
                            showMidDownloadMeteredPrompt = false,
                            statusMessage = strings.noConnectionMessage
                        )
                    )
                }
            }
            currentNet == NetworkState.METERED && !allowMetered -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            showMeteredDownloadConfirm = true,
                            meteredDownloadSizeBytes = asset.sizeBytes
                        )
                    )
                }
            }
            else -> {
                startDownload(allowMetered = allowMetered || currentNet == NetworkState.METERED)
            }
        }
    }

    fun confirmMeteredDownload() {
        uiState.update {
            it.copy(update = it.update.copy(showMeteredDownloadConfirm = false))
        }
        requestDownloadUpdate(allowMetered = true)
    }

    fun dismissMeteredDownload() {
        uiState.update {
            it.copy(update = it.update.copy(showMeteredDownloadConfirm = false))
        }
    }

    fun confirmMidDownloadMetered() {
        uiState.update {
            it.copy(update = it.update.copy(showMidDownloadMeteredPrompt = false))
        }
        requestDownloadUpdate(allowMetered = true)
    }

    fun dismissMidDownloadMetered() {
        uiState.update {
            it.copy(
                update = it.update.copy(
                    showMidDownloadMeteredPrompt = false,
                    downloadProgress = null,
                    downloadedBytes = 0L,
                    statusMessage = strings.cancelled
                )
            )
        }
    }

    private fun startDownload(allowMetered: Boolean) {
        val available = uiState.value.update.availableUpdate ?: return
        val asset = available.asset ?: return

        updateDownloadJob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        isDownloading = true,
                        showMeteredDownloadConfirm = false,
                        showMidDownloadMeteredPrompt = false,
                        showNoConnectionDialog = false,
                        downloadProgress = null,
                        downloadedBytes = 0L,
                        totalBytes = asset.sizeBytes,
                        downloadedApkPath = null,
                        downloadedDisplayLocation = null,
                        pendingInstallApkPath = null,
                        awaitingInstallPermission = false,
                        statusMessage = strings.downloadProgressIndeterminate
                    )
                )
            }
            try {
                val downloadDir = destinationDirProvider().apply { mkdirs() }
                val outcome = updateService.downloadUpdate(
                    asset = asset,
                    expectedSha256 = available.expectedSha256,
                    destinationDir = downloadDir,
                    allowMetered = allowMetered,
                    networkStateProvider = { networkChecker.getNetworkState() }
                ) { downloaded, total ->
                    if (updateDownloadJob !== currentJob) return@downloadUpdate
                    reportDownloadProgress(downloaded, total)
                }
                if (updateDownloadJob !== currentJob) return@launch
                when (outcome) {
                    is UpdateDownloadOutcome.Success -> onVerifiedApk(outcome.file)
                    UpdateDownloadOutcome.NetworkLost -> {
                        uiState.update { state ->
                            state.copy(
                                update = state.update.copy(
                                    downloadProgress = null,
                                    downloadedBytes = 0L,
                                    showNoConnectionDialog = true,
                                    statusMessage = strings.networkLostMessage
                                )
                            )
                        }
                    }
                    is UpdateDownloadOutcome.SwitchedToMetered -> {
                        uiState.update { state ->
                            state.copy(
                                update = state.update.copy(
                                    downloadProgress = null,
                                    downloadedBytes = 0L,
                                    showMidDownloadMeteredPrompt = true,
                                    meteredDownloadSizeBytes = asset.sizeBytes,
                                    statusMessage = null
                                )
                            )
                        }
                    }
                    is UpdateDownloadOutcome.Failed -> {
                        uiState.update { state ->
                            state.copy(
                                update = state.update.copy(
                                    downloadProgress = null,
                                    statusMessage = outcome.reason
                                )
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                if (updateDownloadJob === currentJob) {
                    uiState.update {
                        it.copy(
                            update = it.update.copy(
                                downloadProgress = null,
                                statusMessage = strings.cancelled
                            )
                        )
                    }
                }
            } finally {
                if (updateDownloadJob === currentJob) {
                    uiState.update {
                        it.copy(update = it.update.copy(isDownloading = false))
                    }
                }
            }
        }
        updateDownloadJob = job
        job.start()
    }

    private fun reportDownloadProgress(downloaded: Long, total: Long) {
        val fraction = if (total > 0L) {
            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        val progressText = if (fraction != null) {
            strings.downloadProgress((fraction * 100f).toInt())
        } else {
            strings.downloadProgressIndeterminate
        }
        uiState.update { state ->
            state.copy(
                update = state.update.copy(
                    downloadProgress = fraction,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    statusMessage = progressText
                )
            )
        }
    }

    fun openExternalUrl(url: String) {
        if (networkChecker.getNetworkState() == NetworkState.NONE) {
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        showNoConnectionDialog = true,
                        statusMessage = strings.noConnectionMessage
                    )
                )
            }
            return
        }
        if (!UpdatePure.isAllowedHttpsUrl(url)) {
            uiState.update {
                it.copy(update = it.update.copy(statusMessage = strings.hostBlocked))
            }
            return
        }
        onOpenExternalUrl(url)
    }

    fun cancelUpdateCheck() {
        updateCheckJob?.cancel()
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
    }

    fun dismissUpdateDialog() {
        updateDownloadJob?.cancel()
        val hadPending = uiState.value.update.pendingInstallApkPath != null
        uiState.update {
            it.copy(
                update = it.update.copy(
                    availableUpdate = null,
                    isDownloading = false,
                    downloadProgress = null,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    downloadedApkPath = null,
                    pendingInstallApkPath = null,
                    awaitingInstallPermission = false,
                    showMeteredDownloadConfirm = false,
                    showMidDownloadMeteredPrompt = false
                )
            )
        }
        if (hadPending) {
            onCleanupStaleApks()
        }
    }

    fun cancelJobs() {
        updateCheckJob?.cancel()
        updateDownloadJob?.cancel()
    }
}
