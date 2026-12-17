package com.genericdoc.app.ui.scan

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdatePure
import com.genericdoc.app.online.UpdateService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.coroutineContext

internal class UpdateCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val updateService: UpdateService,
    private val isOtherOnlineActive: () -> Boolean,
    private val uiState: MutableStateFlow<ScanUiState>
) {
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var startupUpdateChecked = false

    fun maybeCheckUpdatesOnStartup() {
        val state = uiState.value
        if (startupUpdateChecked ||
            !state.settingsLoaded ||
            !updateService.isSupported ||
            state.settings.appMode != AppOperationMode.ONLINE
        ) {
            return
        }
        startupUpdateChecked = true
        if (state.settings.autoCheckUpdatesEnabled) {
            checkForUpdates(manual = false)
        }
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (!updateService.isSupported) {
            if (manual) {
                uiState.update {
                    it.copy(
                        update = it.update.copy(
                            statusMessage = app.getString(R.string.vm_offline_blocked)
                        )
                    )
                }
            }
            return
        }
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
                                    downloadedDisplayLocation = null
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
                                    statusMessage = if (manual) outcome.reason else null
                                )
                            )
                        }
                    }
                    UpdateCheckOutcome.UnavailableInOfflineBuild -> {
                        uiState.update {
                            it.copy(
                                update = it.update.copy(
                                    statusMessage = if (manual) app.getString(R.string.vm_offline_blocked) else null
                                )
                            )
                        }
                    }
                }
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

    fun downloadAvailableUpdate() {
        if (!updateService.isSupported || uiState.value.settings.appMode != AppOperationMode.ONLINE) return
        val available = uiState.value.update.availableUpdate ?: return
        val asset = available.asset ?: return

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
                        statusMessage = app.getString(R.string.update_download_progress_indeterminate)
                    )
                )
            }
            try {
                val downloadDir = File(app.cacheDir, "updates").apply { mkdirs() }
                val outcome = updateService.downloadUpdate(
                    asset = asset,
                    expectedSha256 = available.expectedSha256,
                    destinationDir = downloadDir
                ) { downloaded, total ->
                    if (updateDownloadJob !== currentJob) return@downloadUpdate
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
                if (updateDownloadJob !== currentJob) return@launch
                when (outcome) {
                    is UpdateDownloadOutcome.Success -> {
                        val (shareableFile, displayLocation) = withContext(Dispatchers.IO) {
                            persistVerifiedApk(outcome.file)
                        }
                        val successMsg = app.getString(R.string.update_download_verified_saved, displayLocation)
                        uiState.update { state ->
                            state.copy(
                                update = state.update.copy(
                                    downloadedApkPath = shareableFile.absolutePath,
                                    downloadedDisplayLocation = displayLocation,
                                    downloadProgress = 1f,
                                    statusMessage = successMsg
                                )
                            )
                        }
                    }
                    is UpdateDownloadOutcome.Failed -> {
                        uiState.update { state ->
                            state.copy(update = state.update.copy(statusMessage = outcome.reason))
                        }
                    }
                    UpdateDownloadOutcome.UnavailableInOfflineBuild -> {
                        uiState.update { state ->
                            state.copy(update = state.update.copy(statusMessage = app.getString(R.string.vm_offline_blocked)))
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

    fun cancelUpdateCheck() {
        updateCheckJob?.cancel()
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
    }

    fun dismissUpdateDialog() {
        updateDownloadJob?.cancel()
        uiState.update {
            it.copy(
                update = it.update.copy(
                    availableUpdate = null,
                    isDownloading = false,
                    downloadProgress = null,
                    downloadedBytes = 0L,
                    totalBytes = 0L
                )
            )
        }
    }

    fun shareDownloadedUpdateApk() {
        val path = uiState.value.update.downloadedApkPath ?: return
        val file = File(path)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        runCatching {
            DocumentExporter.launchShareChooser(
                context = app,
                uris = listOf(uri),
                mimeType = APK_MIME_TYPE,
                title = file.name
            )
        }
    }

    fun openUpdateExternalUrl(url: String) {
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

    private fun persistVerifiedApk(verifiedFile: File): Pair<File, String> {
        val shareDir = DocumentExporter.exportsCacheDir(app)
        val shareTarget = File(shareDir, verifiedFile.name)
        verifiedFile.copyTo(shareTarget, overwrite = true)
        verifiedFile.delete()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/GenericDoc"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, shareTarget.name)
                put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = app.contentResolver
            val inserted = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()
            if (inserted != null) {
                val wrote = runCatching {
                    resolver.openOutputStream(inserted)?.use { out ->
                        FileInputStream(shareTarget).use { input -> input.copyTo(out) }
                    } ?: error("OutputStream nulo")
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(inserted, values, null, null)
                    true
                }.getOrDefault(false)
                if (wrote) {
                    return shareTarget to "$relPath/${shareTarget.name}"
                }
                runCatching { resolver.delete(inserted, null, null) }
            }
        }

        val appDownloads = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.apply { mkdirs() }
        if (appDownloads != null) {
            val externalFile = File(appDownloads, shareTarget.name)
            shareTarget.copyTo(externalFile, overwrite = true)
            return shareTarget to externalFile.absolutePath
        }
        return shareTarget to shareTarget.name
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
