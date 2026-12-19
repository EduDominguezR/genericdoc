package com.genericdoc.app

import com.genericdoc.app.net.NetworkCapabilitiesProvider
import com.genericdoc.app.net.NetworkChecker
import com.genericdoc.app.net.NetworkState
import com.genericdoc.app.online.UpdateAssetInfo
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdateReleaseInfo
import com.genericdoc.app.online.UpdateService
import com.genericdoc.app.ui.scan.ScanUiState
import com.genericdoc.app.ui.scan.UpdateFlowController
import com.genericdoc.app.ui.scan.UpdateFlowStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private class MutableNetProvider(
        var state: NetworkState
    ) : NetworkCapabilitiesProvider {
        override fun hasActiveNetwork(): Boolean = state != NetworkState.NONE
        override fun isValidated(): Boolean = state != NetworkState.NONE
        override fun isWifiOrEthernet(): Boolean = state == NetworkState.UNMETERED
        override fun isNotMetered(): Boolean = state == NetworkState.UNMETERED
    }

    private class FakeUpdateService(
        private val checkResult: UpdateCheckOutcome = UpdateCheckOutcome.UpToDate,
        private val downloadHandler: (allowMetered: Boolean, destDir: File) -> UpdateDownloadOutcome = { _, dir ->
            val f = File(dir, "GenericDoc-1.1-arm64-v8a.apk").apply { writeText("ok") }
            UpdateDownloadOutcome.Success(f, "a".repeat(64), f.length())
        }
    ) : UpdateService {
        var checkCalls = 0
            private set
        var downloadCalls = 0
            private set
        var lastAllowMetered: Boolean? = null
            private set

        override val isRequestActive: Boolean = false

        override suspend fun checkForUpdates(
            currentVersionName: String,
            supportedAbis: List<String>
        ): UpdateCheckOutcome {
            checkCalls++
            return checkResult
        }

        override suspend fun downloadUpdate(
            asset: UpdateAssetInfo,
            expectedSha256: String?,
            destinationDir: File,
            allowMetered: Boolean,
            networkStateProvider: () -> NetworkState,
            onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
        ): UpdateDownloadOutcome {
            downloadCalls++
            lastAllowMetered = allowMetered
            return downloadHandler(allowMetered, destinationDir)
        }
    }

    private fun sampleAvailable(sizeBytes: Long = 18L * 1024L * 1024L): UpdateCheckOutcome.UpdateAvailable {
        val asset = UpdateAssetInfo(
            name = "GenericDoc-1.1-arm64-v8a.apk",
            downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-1.1-arm64-v8a.apk",
            digest = "sha256:${"a".repeat(64)}",
            sizeBytes = sizeBytes
        )
        return UpdateCheckOutcome.UpdateAvailable(
            release = UpdateReleaseInfo(
                tagName = "v1.1",
                notes = "Novedades",
                htmlUrl = "https://github.com/EduDominguezR/genericdoc/releases/tag/v1.1",
                isDraft = false,
                isPrerelease = false,
                assets = listOf(asset)
            ),
            asset = asset,
            expectedSha256 = "a".repeat(64),
            compatibleApkAvailable = true
        )
    }

    private fun buildStrings() = UpdateFlowStrings(
        checking = "checking",
        cancelled = "cancelled",
        noCompatibleApk = "no_compat",
        upToDate = "up_to_date",
        downloadProgressIndeterminate = "dl_indet",
        downloadProgress = { "dl_$it" },
        noConnectionMessage = "no_conn",
        networkLostMessage = "net_lost",
        hostBlocked = "host_blocked",
        invalidApk = "invalid_apk"
    )

    private fun buildController(
        service: FakeUpdateService,
        netProvider: MutableNetProvider,
        uiState: MutableStateFlow<ScanUiState>,
        onVerified: (File) -> Unit = {},
        onOpenWifi: () -> Unit = {},
        onOpenExternal: (String) -> Unit = {}
    ): UpdateFlowController {
        val destDir = tempFolder.newFolder()
        return UpdateFlowController(
            scope = scope,
            updateService = service,
            networkChecker = NetworkChecker(netProvider),
            uiState = uiState,
            strings = buildStrings(),
            currentVersionName = "1.0",
            supportedAbis = { listOf("arm64-v8a") },
            destinationDirProvider = { destDir },
            onVerifiedApk = { onVerified(it) },
            onCleanupStaleApks = {},
            onOpenWifiSettings = onOpenWifi,
            onOpenExternalUrl = onOpenExternal
        )
    }

    @Test
    fun `check with NONE makes zero requests and opens no-connection dialog`() {
        val service = FakeUpdateService()
        val uiState = MutableStateFlow(ScanUiState())
        var wifiOpened = false
        val controller = buildController(
            service = service,
            netProvider = MutableNetProvider(NetworkState.NONE),
            uiState = uiState,
            onOpenWifi = { wifiOpened = true }
        )

        controller.requestCheckForUpdates()
        assertEquals(0, service.checkCalls)
        assertTrue(uiState.value.update.showNoConnectionDialog)
        assertEquals("no_conn", uiState.value.update.statusMessage)

        controller.openWifiSettings()
        assertFalse(uiState.value.update.showNoConnectionDialog)
        assertTrue(wifiOpened)
    }

    @Test
    fun `check with METERED waits for confirmation and dismiss makes zero requests`() {
        val service = FakeUpdateService(checkResult = sampleAvailable())
        val net = MutableNetProvider(NetworkState.METERED)
        val uiState = MutableStateFlow(ScanUiState())
        val controller = buildController(service, net, uiState)

        controller.requestCheckForUpdates()
        assertEquals(0, service.checkCalls)
        assertTrue(uiState.value.update.showMeteredCheckConfirm)

        controller.dismissMeteredCheck()
        assertEquals(0, service.checkCalls)
        assertFalse(uiState.value.update.showMeteredCheckConfirm)

        controller.requestCheckForUpdates()
        controller.confirmMeteredCheck()
        assertEquals(1, service.checkCalls)
        assertFalse(uiState.value.update.showMeteredCheckConfirm)
        assertEquals("v1.1", uiState.value.update.availableUpdate?.release?.tagName)
    }

    @Test
    fun `check with UNMETERED runs immediately`() {
        val service = FakeUpdateService(checkResult = UpdateCheckOutcome.UpToDate)
        val uiState = MutableStateFlow(ScanUiState())
        val controller = buildController(service, MutableNetProvider(NetworkState.UNMETERED), uiState)

        controller.requestCheckForUpdates()
        assertEquals(1, service.checkCalls)
        assertEquals("up_to_date", uiState.value.update.statusMessage)
        assertFalse(uiState.value.update.isChecking)
    }

    @Test
    fun `download on METERED asks confirmation with APK size before starting`() {
        val available = sampleAvailable(sizeBytes = 20L * 1024L * 1024L)
        val service = FakeUpdateService(checkResult = available)
        val net = MutableNetProvider(NetworkState.UNMETERED)
        val uiState = MutableStateFlow(ScanUiState())
        var verifiedFile: File? = null
        val controller = buildController(service, net, uiState, onVerified = { verifiedFile = it })

        controller.requestCheckForUpdates()
        net.state = NetworkState.METERED

        controller.requestDownloadUpdate()
        assertEquals(0, service.downloadCalls)
        assertTrue(uiState.value.update.showMeteredDownloadConfirm)
        assertEquals(20L * 1024L * 1024L, uiState.value.update.meteredDownloadSizeBytes)

        controller.dismissMeteredDownload()
        assertEquals(0, service.downloadCalls)
        assertFalse(uiState.value.update.showMeteredDownloadConfirm)
        assertEquals("v1.1", uiState.value.update.availableUpdate?.release?.tagName)

        controller.requestDownloadUpdate()
        controller.confirmMeteredDownload()
        assertEquals(1, service.downloadCalls)
        assertEquals(true, service.lastAllowMetered)
        assertTrue(verifiedFile != null)
    }

    @Test
    fun `download NetworkLost shows no-connection dialog and clears progress`() {
        val service = FakeUpdateService(
            checkResult = sampleAvailable(),
            downloadHandler = { _, _ -> UpdateDownloadOutcome.NetworkLost }
        )
        val uiState = MutableStateFlow(ScanUiState())
        val controller = buildController(service, MutableNetProvider(NetworkState.UNMETERED), uiState)

        controller.requestCheckForUpdates()
        controller.requestDownloadUpdate()

        assertTrue(uiState.value.update.showNoConnectionDialog)
        assertNull(uiState.value.update.downloadProgress)
        assertEquals(0L, uiState.value.update.downloadedBytes)
        assertFalse(uiState.value.update.isDownloading)
        assertEquals("net_lost", uiState.value.update.statusMessage)
    }

    @Test
    fun `mid-download switch to METERED prompts user and resume passes allowMetered true`() {
        var firstAttempt = true
        val service = FakeUpdateService(
            checkResult = sampleAvailable(),
            downloadHandler = { allowMetered, dir ->
                if (firstAttempt) {
                    firstAttempt = false
                    UpdateDownloadOutcome.SwitchedToMetered(1024L)
                } else {
                    assertTrue(allowMetered)
                    val f = File(dir, "GenericDoc-1.1-arm64-v8a.apk").apply { writeText("resumed") }
                    UpdateDownloadOutcome.Success(f, "a".repeat(64), f.length())
                }
            }
        )
        val net = MutableNetProvider(NetworkState.UNMETERED)
        val uiState = MutableStateFlow(ScanUiState())
        var verifiedFile: File? = null
        val controller = buildController(service, net, uiState, onVerified = { verifiedFile = it })

        controller.requestCheckForUpdates()
        controller.requestDownloadUpdate()

        assertEquals(1, service.downloadCalls)
        assertTrue(uiState.value.update.showMidDownloadMeteredPrompt)
        assertFalse(uiState.value.update.isDownloading)
        assertNull(uiState.value.update.downloadProgress)

        net.state = NetworkState.METERED
        controller.confirmMidDownloadMetered()
        assertEquals(2, service.downloadCalls)
        assertEquals(true, service.lastAllowMetered)
        assertFalse(uiState.value.update.showMidDownloadMeteredPrompt)
        assertTrue(verifiedFile != null)
    }

    @Test
    fun `dismissMidDownloadMetered cancels cleanly without retrying`() {
        val service = FakeUpdateService(
            checkResult = sampleAvailable(),
            downloadHandler = { _, _ -> UpdateDownloadOutcome.SwitchedToMetered(512L) }
        )
        val uiState = MutableStateFlow(ScanUiState())
        val controller = buildController(service, MutableNetProvider(NetworkState.UNMETERED), uiState)

        controller.requestCheckForUpdates()
        controller.requestDownloadUpdate()
        assertTrue(uiState.value.update.showMidDownloadMeteredPrompt)

        controller.dismissMidDownloadMetered()
        assertFalse(uiState.value.update.showMidDownloadMeteredPrompt)
        assertEquals(1, service.downloadCalls)
        assertEquals("cancelled", uiState.value.update.statusMessage)
    }

    @Test
    fun `openExternalUrl blocks when NONE or when host is not GitHub HTTPS`() {
        val service = FakeUpdateService()
        val net = MutableNetProvider(NetworkState.NONE)
        val uiState = MutableStateFlow(ScanUiState())
        val openedUrls = mutableListOf<String>()
        val controller = buildController(service, net, uiState, onOpenExternal = { openedUrls.add(it) })

        controller.openExternalUrl("https://github.com/EduDominguezR/genericdoc/releases/latest")
        assertTrue(openedUrls.isEmpty())
        assertTrue(uiState.value.update.showNoConnectionDialog)

        net.state = NetworkState.UNMETERED
        controller.openExternalUrl("https://evil.example/file")
        assertTrue(openedUrls.isEmpty())
        assertEquals("host_blocked", uiState.value.update.statusMessage)

        controller.openExternalUrl("https://github.com/EduDominguezR/genericdoc/releases/latest")
        assertEquals(1, openedUrls.size)
    }
}
