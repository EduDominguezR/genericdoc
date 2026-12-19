package com.genericdoc.app

import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.online.GitHubUpdateService
import com.genericdoc.app.online.UpdateAssetInfo
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdatePure
import com.sun.net.httpserver.HttpServer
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
import java.util.concurrent.atomic.AtomicInteger

class GitHubUpdateServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val requestCount = AtomicInteger(0)

    @Before
    fun setUp() {
        NetworkGate.resetForTest()
        NetworkGate.setMode(AppOperationMode.ONLINE)
        requestCount.set(0)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        NetworkGate.resetForTest()
        server.stop(0)
    }

    @Test
    fun `checkForUpdates blocks request with zero HTTP calls when NetworkGate is OFFLINE`() = runBlocking {
        server.createContext("/latest") { exchange ->
            requestCount.incrementAndGet()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        NetworkGate.setMode(AppOperationMode.OFFLINE)

        val service = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest"
        )
        val outcome = service.checkForUpdates("1.0", listOf("arm64-v8a"))
        assertTrue(outcome is UpdateCheckOutcome.Failed)
        assertEquals(0, requestCount.get())
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `checkForUpdates parses newer release and selects compatible asset`() = runBlocking {
        val apkBytes = "fake-apk-bytes".toByteArray(Charsets.UTF_8)
        val sha256 = UpdatePure.computeSha256Hex(apkBytes)
        val json = """
            {
              "tag_name": "v2.0.0",
              "body": "Release notes",
              "html_url": "$baseUrl/releases/v2.0.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "GenericDoc-2.0.0-arm64-v8a.apk",
                  "browser_download_url": "$baseUrl/dl/app.apk",
                  "digest": "sha256:$sha256",
                  "size": ${apkBytes.size}
                }
              ]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        server.createContext("/latest") { exchange ->
            requestCount.incrementAndGet()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, json.size.toLong())
            exchange.responseBody.use { it.write(json) }
        }

        val service = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/latest"
        )
        val outcome = service.checkForUpdates("1.0.0", listOf("arm64-v8a"))
        assertTrue(outcome is UpdateCheckOutcome.UpdateAvailable)
        val avail = outcome as UpdateCheckOutcome.UpdateAvailable
        assertEquals("v2.0.0", avail.release.tagName)
        assertEquals(sha256, avail.expectedSha256)
        assertTrue(avail.compatibleApkAvailable)
        assertEquals(1, requestCount.get())
    }

    @Test
    fun `checkForUpdates maps HTTP 429 as rate limited`() = runBlocking {
        server.createContext("/ratelimited") { exchange ->
            requestCount.incrementAndGet()
            exchange.sendResponseHeaders(429, -1)
            exchange.close()
        }

        val service = GitHubUpdateService(
            allowLocalhostHttpForTest = true,
            releaseUrlOverrideForTest = "$baseUrl/ratelimited"
        )
        val outcome = service.checkForUpdates("1.0.0", listOf("arm64-v8a"))
        assertTrue(outcome is UpdateCheckOutcome.Failed)
        assertTrue((outcome as UpdateCheckOutcome.Failed).isRateLimited)
    }

    @Test
    fun `downloadUpdate verifies sha256 and deletes corrupted download`() = runBlocking {
        val goodBytes = "valid-update-apk".toByteArray(Charsets.UTF_8)
        val goodSha = UpdatePure.computeSha256Hex(goodBytes)
        server.createContext("/good.apk") { exchange ->
            requestCount.incrementAndGet()
            exchange.sendResponseHeaders(200, goodBytes.size.toLong())
            exchange.responseBody.use { it.write(goodBytes) }
        }

        val service = GitHubUpdateService(allowLocalhostHttpForTest = true)
        val dir = tempFolder.newFolder("dl")
        val asset = UpdateAssetInfo("GenericDoc-2.0.0-arm64-v8a.apk", "$baseUrl/good.apk")

        val ok = service.downloadUpdate(asset, goodSha, dir)
        assertTrue(ok is UpdateDownloadOutcome.Success)

        val bad = service.downloadUpdate(asset, "0".repeat(64), dir)
        assertTrue(bad is UpdateDownloadOutcome.Failed)
        assertTrue((bad as UpdateDownloadOutcome.Failed).sha256Mismatch)
    }
}
