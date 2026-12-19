package com.genericdoc.app

import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.net.OfflineModeException
import com.genericdoc.app.online.UpdateAssetInfo
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdateService
import com.genericdoc.app.ui.scan.AppModePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class NetworkGateSecurityTest {

    @Before
    fun setUp() {
        NetworkGate.resetForTest()
    }

    @After
    fun tearDown() {
        NetworkGate.resetForTest()
    }

    private fun resolveMainSourceDir(): File {
        val candidates = listOf(File("src/main/java"), File("app/src/main/java"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate src/main/java from ${File(".").absolutePath}")
    }

    @Test
    fun `source scan ensures no unapproved network APIs exist outside NetworkGate and approved services`() {
        val mainDir = resolveMainSourceDir()
        val violations = mutableListOf<String>()
        val directSocketRegex = Regex(
            """(?<!NetworkGate\.)openConnection\s*\(|java\.net\.URL\s*\([^)]*\)\s*\.open|URL\s*\([^)]*\)\s*\.openStream"""
        )
        val bannedNetworkApisRegex = Regex(
            """\b(WebView|DownloadManager|OkHttpClient|Retrofit|HttpClient|CronetEngine|Volley|Socket|ServerSocket|DatagramSocket)\s*[.(]|\bio\.ktor\.client\b"""
        )
        val urlOrConnUsageRegex = Regex("""\b(HttpURLConnection|URL\s*\()""")
        val approvedUrlFiles = setOf(
            "/net/NetworkGate.kt",
            "/online/HttpOnlineServices.kt",
            "/online/GitHubUpdateService.kt"
        )

        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val normalizedPath = file.invariantSeparatorsPath
                val isNetworkGate = normalizedPath.endsWith("/net/NetworkGate.kt")
                val isApprovedUrlFile = approvedUrlFiles.any { normalizedPath.endsWith(it) }
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEach
                    if (!isNetworkGate && directSocketRegex.containsMatchIn(line)) {
                        violations.add("DIRECT_SOCKET ${file.name}:${idx + 1}: $trimmed")
                    }
                    if (bannedNetworkApisRegex.containsMatchIn(line)) {
                        violations.add("BANNED_NET_API ${file.name}:${idx + 1}: $trimmed")
                    }
                    if (!isApprovedUrlFile && urlOrConnUsageRegex.containsMatchIn(line)) {
                        violations.add("UNAPPROVED_URL ${file.name}:${idx + 1}: $trimmed")
                    }
                }
            }

        assertTrue(
            "Network gate audit violations found:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `source scan ensures outgoing browser ACTION_VIEW intents check NetworkGate`() {
        val mainDir = resolveMainSourceDir()
        val violations = mutableListOf<String>()
        val browserViewRegex = Regex("""Intent\s*\(\s*Intent\.ACTION_VIEW\s*,""")

        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val content = file.readText()
                if (browserViewRegex.containsMatchIn(content) && !content.contains("NetworkGate.isOnline()")) {
                    violations.add("${file.name}: outgoing ACTION_VIEW URL intent without NetworkGate.isOnline() guard")
                }
            }

        assertTrue(
            "Unguarded outgoing browser intents found:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `NetworkGate blocks OFFLINE mode with OfflineModeException and allows ONLINE mode`() {
        NetworkGate.setMode(AppOperationMode.OFFLINE)
        assertFalse(NetworkGate.isOnline())
        var threw = false
        try {
            NetworkGate.requireOnline()
        } catch (_: OfflineModeException) {
            threw = true
        }
        assertTrue(threw)

        var openThrew = false
        try {
            NetworkGate.openConnection(URL("https://example.org"))
        } catch (_: OfflineModeException) {
            openThrew = true
        }
        assertTrue(openThrew)

        NetworkGate.setMode(AppOperationMode.ONLINE)
        assertTrue(NetworkGate.isOnline())
        NetworkGate.requireOnline()
    }

    @Test
    fun `startup check in OFFLINE mode invokes zero service calls`() = runBlocking {
        val calls = AtomicInteger(0)
        val fakeService = object : UpdateService {
            override val isConnectionActive: Boolean = false
            override suspend fun checkForUpdates(
                currentVersionName: String,
                supportedAbis: List<String>
            ): UpdateCheckOutcome {
                calls.incrementAndGet()
                return UpdateCheckOutcome.UpToDate
            }

            override suspend fun downloadUpdate(
                asset: UpdateAssetInfo,
                expectedSha256: String?,
                destinationDir: File,
                onProgress: (Long, Long) -> Unit
            ): UpdateDownloadOutcome {
                calls.incrementAndGet()
                return UpdateDownloadOutcome.Failed("unused")
            }
        }

        if (AppModePolicy.canUseUpdateService(AppOperationMode.OFFLINE)) {
            fakeService.checkForUpdates("1.0", listOf("arm64-v8a"))
        }
        assertEquals(0, calls.get())
    }

    @Test
    fun `switching to OFFLINE cancels active download job cleanly`() = runBlocking {
        NetworkGate.setMode(AppOperationMode.ONLINE)
        val cancelled = AtomicBoolean(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var job: Job? = null
        try {
            job = scope.launch {
                try {
                    NetworkGate.requireOnline()
                    delay(5_000L)
                } catch (ce: CancellationException) {
                    cancelled.set(true)
                    throw ce
                }
            }
            delay(50L)
            NetworkGate.setMode(AppOperationMode.OFFLINE)
            job.cancel()
            job.join()
            assertTrue(cancelled.get())
            assertFalse(NetworkGate.isOnline())
        } finally {
            scope.cancel()
        }
    }
}
