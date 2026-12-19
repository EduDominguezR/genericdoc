package com.genericdoc.app.ui.scan

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import com.genericdoc.app.net.AndroidNetworkCapabilitiesProvider
import com.genericdoc.app.net.NetworkChecker
import com.genericdoc.app.online.ApkUpdateVerifier
import com.genericdoc.app.online.ApkVerifyResult
import com.genericdoc.app.online.UpdatePure
import com.genericdoc.app.online.UpdateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class UpdateCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val updateService: UpdateService,
    private val uiState: MutableStateFlow<ScanUiState>
) {
    private val networkChecker = NetworkChecker(AndroidNetworkCapabilitiesProvider(app))
    private var cleanupJob: Job? = null

    private val controller = UpdateFlowController(
        scope = scope,
        updateService = updateService,
        networkChecker = networkChecker,
        uiState = uiState,
        strings = UpdateFlowStrings(
            checking = app.getString(R.string.settings_updates_checking),
            cancelled = app.getString(R.string.vm_op_cancelled),
            noCompatibleApk = app.getString(R.string.update_no_compatible_apk),
            upToDate = app.getString(R.string.update_up_to_date),
            downloadProgressIndeterminate = app.getString(R.string.update_download_progress_indeterminate),
            downloadProgress = { pct -> app.getString(R.string.update_download_progress, pct) },
            noConnectionMessage = app.getString(R.string.update_no_connection_body),
            networkLostMessage = app.getString(R.string.update_network_lost_body),
            hostBlocked = app.getString(R.string.update_error_host_blocked),
            invalidApk = app.getString(R.string.update_error_invalid_apk)
        ),
        currentVersionName = BuildConfig.VERSION_NAME,
        supportedAbis = { Build.SUPPORTED_ABIS.toList() },
        destinationDirProvider = { ApkUpdateVerifier.updatesDir(app.cacheDir) },
        onVerifiedApk = { file -> verifyAndInstall(file) },
        onCleanupStaleApks = {
            scope.launch(Dispatchers.IO) {
                ApkUpdateVerifier.cleanupStaleUpdateApks(app.cacheDir)
            }
        },
        onOpenWifiSettings = ::launchWifiSettings,
        onOpenExternalUrl = ::launchExternalBrowser
    )

    fun checkForUpdates() = controller.requestCheckForUpdates()
    fun confirmMeteredCheck() = controller.confirmMeteredCheck()
    fun dismissMeteredCheck() = controller.dismissMeteredCheck()
    fun dismissNoConnectionDialog() = controller.dismissNoConnectionDialog()
    fun openWifiSettings() = controller.openWifiSettings()

    fun downloadAvailableUpdate() {
        cleanupJob?.cancel()
        controller.requestDownloadUpdate(allowMetered = false)
    }

    fun confirmMeteredDownload() {
        cleanupJob?.cancel()
        controller.confirmMeteredDownload()
    }

    fun dismissMeteredDownload() = controller.dismissMeteredDownload()

    fun confirmMidDownloadMetered() {
        cleanupJob?.cancel()
        controller.confirmMidDownloadMetered()
    }

    fun dismissMidDownloadMetered() = controller.dismissMidDownloadMetered()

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

    private fun launchWifiSettings() {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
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

    private fun launchExternalBrowser(url: String) {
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

    fun cancelUpdateCheck() = controller.cancelUpdateCheck()
    fun cancelUpdateDownload() = controller.cancelUpdateDownload()
    fun dismissUpdateDialog() = controller.dismissUpdateDialog()
    fun openUpdateExternalUrl(url: String) = controller.openExternalUrl(url)

    fun cancelJobs() {
        controller.cancelJobs()
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val POST_INSTALL_CLEANUP_DELAY_MS = 15_000L
    }
}
