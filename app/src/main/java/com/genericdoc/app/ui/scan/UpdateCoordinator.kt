package com.genericdoc.app.ui.scan

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.online.ApkUpdateVerifier
import com.genericdoc.app.online.ApkVerifyResult
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdatePure
import com.genericdoc.app.online.UpdateService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

internal class UpdateCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val updateService: UpdateService,
    private val isOtherOnlineActive: () -> Boolean,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val onRecordUpdateCheck: (Long) -> Unit = {},
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var cleanupJob: Job? = null
    private var startupUpdateChecked = false

    fun maybeCheckUpdatesOnStartup() {
        val state = uiState.value
        if (startupUpdateChecked ||
            !state.settingsLoaded ||
            state.settings.appMode != AppOperationMode.ONLINE
        ) {
            return
        }
        startupUpdateChecked = true
        if (!state.settings.autoCheckUpdatesEnabled) return
        val now = clockMs()
        if (!UpdatePure.shouldRunAutoCheck(now, state.settings.lastUpdateCheckAt)) return
        checkForUpdates(manual = false)
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (uiState.value.settings.appMode != AppOperationMode.ONLINE) {
            if (manual) {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = app.getString(R.string.vm_online_mode_required)
                        )
                    )
                }
            }
            return
        }
        updateCheckJob?.cancel()
        updateCheckJob = scope.launch {
            val currentJob = coroutineContext[Job]
            uiState.update {
                it.copy(
                    isConnectionActive = true,
                    update = it.update.copy(
                        isChecking = true,
                        statusMessage = if (manual) app.getString(R.string.settings_updates_checking) else it.update.statusMessage
                    )
                )
            }
            try {
                val outcome = updateService.checkForUpdates(
                    currentVersionName = BuildConfig.VERSION_NAME,
                    supportedAbis = Build.SUPPORTED_ABIS.toList()
                )
                if (updateCheckJob !== currentJob) return@launch
                onRecordUpdateCheck(clockMs())
                handleCheckOutcome(outcome, manual)
            } catch (_: CancellationException) {
                if (updateCheckJob === currentJob) {
                    uiState.update {
                        it.copy(
                            update = it.update.copy(
                                statusMessage = if (manual) app.getString(R.string.vm_op_cancelled) else null
                            )
                        )
                    }
                }
            } finally {
                if (updateCheckJob === currentJob) {
                    uiState.update {
                        it.copy(
                            isConnectionActive = isOtherOnlineActive() || updateService.isConnectionActive,
                            update = it.update.copy(isChecking = false)
                        )
                    }
                }
            }
        }
    }

    private fun handleCheckOutcome(outcome: UpdateCheckOutcome, manual: Boolean) {
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val incompatMsg = if (!outcome.compatibleApkAvailable) {
                    app.getString(R.string.update_no_compatible_apk)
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
                            totalBytes = 0L,
                            downloadedApkPath = null,
                            downloadedDisplayLocation = null,
                            pendingInstallApkPath = null,
                            awaitingInstallPermission = false
                        )
                    )
                }
            }
            UpdateCheckOutcome.UpToDate -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = if (manual) app.getString(R.string.update_up_to_date) else null,
                            availableUpdate = null
                        )
                    )
                }
            }
            is UpdateCheckOutcome.Failed -> {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = if (manual || outcome.isRateLimited) outcome.reason else null
                        )
                    )
                }
            }
        }
    }

    fun downloadAvailableUpdate() {
        if (uiState.value.settings.appMode != AppOperationMode.ONLINE) return
        val available = uiState.value.update.availableUpdate ?: return
        val asset = available.asset ?: return

        cleanupJob?.cancel()
        updateDownloadJob?.cancel()
        updateDownloadJob = scope.launch {
            val currentJob = coroutineContext[Job]
            uiState.update {
                it.copy(
                    isConnectionActive = true,
                    update = it.update.copy(
                        isDownloading = true,
                        downloadProgress = null,
                        downloadedBytes = 0L,
                        totalBytes = asset.sizeBytes,
                        downloadedApkPath = null,
                        downloadedDisplayLocation = null,
                        pendingInstallApkPath = null,
                        awaitingInstallPermission = false,
                        statusMessage = app.getString(R.string.update_download_progress_indeterminate)
                    )
                )
            }
            try {
                val downloadDir = ApkUpdateVerifier.updatesDir(app.cacheDir).apply { mkdirs() }
                val outcome = updateService.downloadUpdate(
                    asset = asset,
                    expectedSha256 = available.expectedSha256,
                    destinationDir = downloadDir
                ) { downloaded, total ->
                    if (updateDownloadJob !== currentJob) return@downloadUpdate
                    reportDownloadProgress(downloaded, total)
                }
                if (updateDownloadJob !== currentJob) return@launch
                when (outcome) {
                    is UpdateDownloadOutcome.Success -> verifyAndInstall(outcome.file)
                    is UpdateDownloadOutcome.Failed -> {
                        uiState.update { state ->
                            state.copy(update = state.update.copy(statusMessage = outcome.reason))
                        }
                    }
                }
            } catch (_: CancellationException) {
                if (updateDownloadJob === currentJob) {
                    uiState.update {
                        it.copy(update = it.update.copy(statusMessage = app.getString(R.string.vm_op_cancelled)))
                    }
                }
            } finally {
                if (updateDownloadJob === currentJob) {
                    uiState.update {
                        it.copy(
                            isConnectionActive = isOtherOnlineActive() || updateService.isConnectionActive,
                            update = it.update.copy(isDownloading = false)
                        )
                    }
                }
            }
        }
    }

    private fun reportDownloadProgress(downloaded: Long, total: Long) {
        val fraction = if (total > 0L) {
            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        val progressText = if (fraction != null) {
            app.getString(R.string.update_download_progress, (fraction * 100f).toInt())
        } else {
            app.getString(R.string.update_download_progress_indeterminate)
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

    private suspend fun verifyAndInstall(apkFile: File) {
        val verification = withContext(Dispatchers.IO) {
            ApkUpdateVerifier.verifyDownloadedApk(app, apkFile)
        }
        if (verification != ApkVerifyResult.Valid) {
            withContext(Dispatchers.IO) { runCatching { apkFile.delete() } }
            val errRes = when (verification) {
                ApkVerifyResult.SignatureMismatch -> R.string.update_error_signature_mismatch
                ApkVerifyResult.PackageMismatch -> R.string.update_error_package_mismatch
                ApkVerifyResult.VersionNotNewer -> R.string.update_error_version_not_newer
                ApkVerifyResult.Unreadable, ApkVerifyResult.Valid -> R.string.update_error_invalid_apk
            }
            uiState.update { state ->
                state.copy(
                    update = state.update.copy(
                        downloadProgress = null,
                        downloadedApkPath = null,
                        pendingInstallApkPath = null,
                        awaitingInstallPermission = false,
                        statusMessage = app.getString(errRes)
                    )
                )
            }
            return
        }
        uiState.update { state ->
            state.copy(
                update = state.update.copy(
                    downloadProgress = 1f,
                    downloadedApkPath = apkFile.absolutePath,
                    pendingInstallApkPath = apkFile.absolutePath
                )
            )
        }
        installApkOrRequestPermission(apkFile)
    }

    fun installPendingUpdateApk() {
        val path = uiState.value.update.pendingInstallApkPath ?: return
        val file = File(path)
        if (!file.exists()) {
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        pendingInstallApkPath = null,
                        awaitingInstallPermission = false,
                        statusMessage = app.getString(R.string.update_error_invalid_apk)
                    )
                )
            }
            return
        }
        installApkOrRequestPermission(file)
    }

    fun resumePendingInstallIfAllowed() {
        val pendingPath = uiState.value.update.pendingInstallApkPath ?: return
        if (!uiState.value.update.awaitingInstallPermission) return
        val file = File(pendingPath)
        val canInstall = canRequestPackageInstalls()
        if (UpdatePure.shouldResumePendingInstall(pendingPath, file.exists(), canInstall)) {
            installApkOrRequestPermission(file)
        }
    }

    fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${app.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            app.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) {
            uiState.update {
                it.copy(update = it.update.copy(statusMessage = app.getString(R.string.update_error_settings_unavailable)))
            }
        }
    }

    private fun canRequestPackageInstalls(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            app.packageManager.canRequestPackageInstalls()
    }

    private fun installApkOrRequestPermission(apkFile: File) {
        if (!canRequestPackageInstalls()) {
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        pendingInstallApkPath = apkFile.absolutePath,
                        awaitingInstallPermission = true,
                        statusMessage = app.getString(R.string.update_install_permission_needed)
                    )
                )
            }
            return
        }

        val uri = runCatching {
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", apkFile)
        }.getOrNull()
        if (uri == null) {
            uiState.update {
                it.copy(update = it.update.copy(statusMessage = app.getString(R.string.update_error_invalid_apk)))
            }
            return
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            app.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launched) {
            uiState.update {
                it.copy(
                    update = it.update.copy(
                        awaitingInstallPermission = false,
                        statusMessage = app.getString(R.string.update_error_installer_unavailable)
                    )
                )
            }
            return
        }

        uiState.update {
            it.copy(
                update = it.update.copy(
                    awaitingInstallPermission = false,
                    pendingInstallApkPath = null,
                    downloadedApkPath = null,
                    statusMessage = app.getString(R.string.update_installer_launched)
                )
            )
        }
        schedulePostInstallCleanup()
    }

    private fun schedulePostInstallCleanup() {
        cleanupJob?.cancel()
        cleanupJob = scope.launch(Dispatchers.IO) {
            delay(POST_INSTALL_CLEANUP_DELAY_MS)
            ApkUpdateVerifier.cleanupStaleUpdateApks(app.cacheDir)
        }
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
                    awaitingInstallPermission = false
                )
            )
        }
        if (hadPending) {
            scope.launch(Dispatchers.IO) {
                ApkUpdateVerifier.cleanupStaleUpdateApks(app.cacheDir)
            }
        }
    }

    fun openUpdateExternalUrl(url: String) {
        if (!com.genericdoc.app.net.NetworkGate.isOnline()) {
            uiState.update {
                it.copy(update = it.update.copy(statusMessage = app.getString(R.string.vm_online_mode_required)))
            }
            return
        }
        if (!UpdatePure.isAllowedHttpsUrl(url)) {
            uiState.update {
                it.copy(update = it.update.copy(statusMessage = app.getString(R.string.update_error_host_blocked)))
            }
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            app.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) {
            uiState.update {
                it.copy(update = it.update.copy(statusMessage = app.getString(R.string.update_error_browser_unavailable)))
            }
        }
    }

    fun cancelJobs() {
        updateCheckJob?.cancel()
        updateDownloadJob?.cancel()
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val POST_INSTALL_CLEANUP_DELAY_MS = 15_000L
    }
}
