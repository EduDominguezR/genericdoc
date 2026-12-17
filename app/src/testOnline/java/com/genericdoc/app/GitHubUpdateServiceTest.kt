package com.genericdoc.app

import com.genericdoc.app.online.GitHubUpdateService
import com.genericdoc.app.online.UpdateAssetInfo
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdatePure
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

class GitHubUpdateServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: HttpServer
    private var baseUrl: String = ""
    private val lastAcceptHeader = AtomicReference<String?>()

    private val apkPayload = ByteArray(150 * 1024) { (it % 251).toByte() }
    private val expectedOnlineHash = UpdatePure.computeSha256Hex(apkPayload)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()

        server.createContext("/latest-ok") { exchange ->
            lastAcceptHeader.set(exchange.requestHeaders.getFirst("Accept"))
            val body = """
                {
                  "tag_name": "v1.3",
                  "body": "Notas de versión",
                  "html_url": "$baseUrl/releases/v1.3",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {
                      "name": "GenericDoc-1.3-arm64-v8a.apk",
                      "browser_download_url": "$baseUrl/files/GenericDoc-1.3-arm64-v8a.apk"
                    },
                    {
                      "name": "GenericDoc-online-1.3-arm64-v8a.apk",
                      "browser_download_url": "$baseUrl/files/GenericDoc-online-1.3-arm64-v8a.apk"
                    },
                    {
                      "name": "SHA256SUMS",
                      "browser_download_url": "$baseUrl/files/SHA256SUMS"
                    }
                  ]
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/files/SHA256SUMS") { exchange ->
            val body = "$expectedOnlineHash  GenericDoc-online-1.3-arm64-v8a.apk\n".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/files/GenericDoc-online-1.3-arm64-v8a.apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            exchange.sendResponseHeaders(200, apkPayload.size.toLong())
            exchange.responseBody.use { it.write(apkPayload) }
        }

        server.createContext("/redirect-apk-ok") { exchange ->
            exchange.responseHeaders.add("Location", "$baseUrl/files/GenericDoc-online-1.3-arm64-v8a.apk")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }

        server.createContext("/latest-prerelease") { exchange ->
            val body = """
                {
                  "tag_name": "v2.0-rc1",
                  "body": "Pre-release",
                  "html_url": "$baseUrl/releases/v2.0-rc1",
                  "draft": false,
                  "prerelease": true,
                  "assets": []
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/latest-offline-only") { exchange ->
            val body = """
                {
                  "tag_name": "v1.4",
                  "body": "Solo offline",
                  "html_url": "$baseUrl/releases/v1.4",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {
                      "name": "GenericDoc-1.4-arm64-v8a.apk",
                      "browser_download_url": "$baseUrl/files/GenericDoc-1.4-arm64-v8a.apk"
                    }
                  ]
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/latest-403") { exchange ->
            exchange.sendResponseHeaders(403, -1)
            exchange.close()
        }

        server.createContext("/latest-429") { exchange ->
            exchange.sendResponseHeaders(429, -1)
            exchange.close()
        }

        server.createContext("/redirect-evil") { exchange ->
            exchange.responseHeaders.add("Location", "https://evil.com/fake.json")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }

        server.createContext("/latest-slow") { exchange ->
            Thread.sleep(700)
            val body = """{"tag_name":"v1.9","draft":false,"prerelease":false,"assets":[]}""".toByteArray()
            runCatching {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }

        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `checkForUpdates selects online ABI asset and resolves SHA256SUMS`() = runBlocking {
        val service = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-ok"
        )
        val outcome = service.checkForUpdates("1.0-online", listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("application/vnd.github+json", lastAcceptHeader.get())
        assertTrue(outcome is UpdateCheckOutcome.UpdateAvailable)
        val available = outcome as UpdateCheckOutcome.UpdateAvailable
        assertTrue(available.compatibleApkAvailable)
        assertEquals("GenericDoc-online-1.3-arm64-v8a.apk", available.asset?.name)
        assertEquals(expectedOnlineHash, available.expectedSha256)
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `checkForUpdates returns UpToDate when version matches or prerelease`() = runBlocking {
        val sameVersionService = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-ok"
        )
        assertEquals(
            UpdateCheckOutcome.UpToDate,
            sameVersionService.checkForUpdates("1.3-online", listOf("arm64-v8a"))
        )

        val prereleaseService = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-prerelease"
        )
        assertEquals(
            UpdateCheckOutcome.UpToDate,
            prereleaseService.checkForUpdates("1.0-online", listOf("arm64-v8a"))
        )
    }

    @Test
    fun `checkForUpdates marks incompatible when only offline APK exists`() = runBlocking {
        val service = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-offline-only"
        )
        val outcome = service.checkForUpdates("1.0-online", listOf("arm64-v8a"))
        assertTrue(outcome is UpdateCheckOutcome.UpdateAvailable)
        val available = outcome as UpdateCheckOutcome.UpdateAvailable
        assertFalse(available.compatibleApkAvailable)
        assertEquals(null, available.asset)
    }

    @Test
    fun `checkForUpdates handles 403 and 429 rate limits and blocked redirects`() = runBlocking {
        val svc403 = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-403"
        )
        val res403 = svc403.checkForUpdates("1.0-online", listOf("arm64-v8a"))
        assertTrue(res403 is UpdateCheckOutcome.Failed && res403.isRateLimited)

        val svc429 = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-429"
        )
        val res429 = svc429.checkForUpdates("1.0-online", listOf("arm64-v8a"))
        assertTrue(res429 is UpdateCheckOutcome.Failed && res429.isRateLimited)

        val svcEvil = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/redirect-evil"
        )
        val resEvil = svcEvil.checkForUpdates("1.0-online", listOf("arm64-v8a"))
        assertTrue(resEvil is UpdateCheckOutcome.Failed && !resEvil.isRateLimited)
        assertFalse(svcEvil.isConnectionActive)
    }

    @Test
    fun `checkForUpdates supports coroutine cancellation cleanly`() = runBlocking {
        val service = GitHubUpdateService(
            connectTimeoutMs = 2000,
            readTimeoutMs = 2000,
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest-slow"
        )
        var cancelled = false
        val job = launch {
            try {
                service.checkForUpdates("1.0-online", listOf("arm64-v8a"))
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        delay(80)
        job.cancel()
        job.join()

        assertTrue(cancelled)
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `downloadUpdate streams APK follows allowed redirects verifies SHA256 and reports progress`() = runBlocking {
        val service = GitHubUpdateService(allowLocalhostHttpForTest = true)
        val destDir = tempFolder.newFolder("updates_ok")
        val progressCalls = mutableListOf<Pair<Long, Long>>()
        val asset = UpdateAssetInfo(
            name = "GenericDoc-online-1.3-arm64-v8a.apk",
            downloadUrl = "$baseUrl/redirect-apk-ok",
            sizeBytes = apkPayload.size.toLong()
        )

        val outcome = service.downloadUpdate(
            asset = asset,
            expectedSha256 = expectedOnlineHash,
            destinationDir = destDir,
            onProgress = { downloaded, total -> progressCalls.add(downloaded to total) }
        )

        assertTrue(outcome is UpdateDownloadOutcome.Success)
        val success = outcome as UpdateDownloadOutcome.Success
        assertEquals(apkPayload.size.toLong(), success.sizeBytes)
        assertEquals(expectedOnlineHash, success.sha256Hex)
        assertTrue(success.file.exists())
        assertTrue(progressCalls.isNotEmpty())
        assertEquals(apkPayload.size.toLong(), progressCalls.last().first)
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `downloadUpdate rejects SHA256 mismatch missing checksum and disallowed redirects`() = runBlocking {
        val service = GitHubUpdateService(allowLocalhostHttpForTest = true)
        val destDir = tempFolder.newFolder("updates_fail")
        val asset = UpdateAssetInfo(
            name = "GenericDoc-online-1.3-arm64-v8a.apk",
            downloadUrl = "$baseUrl/files/GenericDoc-online-1.3-arm64-v8a.apk",
            sizeBytes = apkPayload.size.toLong()
        )

        val mismatch = service.downloadUpdate(asset, "f".repeat(64), destDir)
        assertTrue(mismatch is UpdateDownloadOutcome.Failed && mismatch.sha256Mismatch)
        assertTrue(destDir.listFiles().orEmpty().isEmpty())

        val missingHash = service.downloadUpdate(asset, null, destDir)
        assertTrue(missingHash is UpdateDownloadOutcome.Failed)

        val blockedRedirectAsset = asset.copy(downloadUrl = "$baseUrl/redirect-evil")
        val blocked = service.downloadUpdate(blockedRedirectAsset, expectedOnlineHash, destDir)
        assertTrue(blocked is UpdateDownloadOutcome.Failed)
        assertFalse(service.isConnectionActive)
    }
}
