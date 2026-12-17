package com.genericdoc.app

import com.genericdoc.app.online.OfflineUpdateService
import com.genericdoc.app.online.UpdateAssetInfo
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdatePure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdatePureTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parseGitHubReleaseJson parses release metadata and assets cleanly`() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "body": "Mejoras de estabilidad\n- Corrección en PDF",
              "html_url": "https://github.com/EduDominguezR/genericdoc/releases/tag/v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "GenericDoc-1.2.0-arm64-v8a.apk",
                  "browser_download_url": "https://github.com/EduDominguezR/genericdoc/releases/download/v1.2.0/GenericDoc-1.2.0-arm64-v8a.apk",
                  "size": 123456
                },
                {
                  "name": "GenericDoc-online-1.2.0-arm64-v8a.apk",
                  "browser_download_url": "https://github.com/EduDominguezR/genericdoc/releases/download/v1.2.0/GenericDoc-online-1.2.0-arm64-v8a.apk",
                  "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                  "size": 234567
                }
              ]
            }
        """.trimIndent()

        val release = UpdatePure.parseGitHubReleaseJson(json)
        assertEquals("v1.2.0", release.tagName)
        assertTrue(release.notes.contains("Mejoras de estabilidad"))
        assertFalse(release.isDraft)
        assertFalse(release.isPrerelease)
        assertEquals(2, release.assets.size)
        assertEquals(
            "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            release.assets[1].digest
        )
        assertEquals(234567L, release.assets[1].sizeBytes)
    }

    @Test
    fun `compareVersions and isRemoteNewer strip v prefix and online suffix`() {
        assertEquals(0, UpdatePure.compareVersions("v1.0", "1.0-online"))
        assertFalse(UpdatePure.isRemoteNewer("v1.0", "1.0-online"))
        assertTrue(UpdatePure.isRemoteNewer("v1.1", "1.0-online"))
        assertTrue(UpdatePure.isRemoteNewer("v1.10", "1.2-online"))
        assertTrue(UpdatePure.isRemoteNewer("v1.0.1", "1.0-online"))
        assertFalse(UpdatePure.isRemoteNewer("v0.9.9", "1.0-online"))
        assertFalse(UpdatePure.isRemoteNewer("nightly", "1.0-online"))
    }

    @Test
    fun `selectCompatibleOnlineAsset prefers matching ABI falls back to universal and ignores offline APKs`() {
        val offlineOnlyAssets = listOf(
            UpdateAssetInfo(
                name = "GenericDoc-1.1-arm64-v8a.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-1.1-arm64-v8a.apk"
            ),
            UpdateAssetInfo(
                name = "GenericDoc-1.1-universal.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-1.1-universal.apk"
            )
        )
        assertNull(
            UpdatePure.selectCompatibleOnlineAsset(
                assets = offlineOnlyAssets,
                supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
            )
        )

        val mixedAssets = offlineOnlyAssets + listOf(
            UpdateAssetInfo(
                name = "GenericDoc-online-1.1-armeabi-v7a.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-armeabi-v7a.apk"
            ),
            UpdateAssetInfo(
                name = "GenericDoc-online-1.1-arm64-v8a.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-arm64-v8a.apk"
            ),
            UpdateAssetInfo(
                name = "GenericDoc-online-1.1-universal.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-universal.apk"
            )
        )

        val arm64Preferred = UpdatePure.selectCompatibleOnlineAsset(
            assets = mixedAssets,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertEquals("GenericDoc-online-1.1-arm64-v8a.apk", arm64Preferred?.name)

        val universalFallback = UpdatePure.selectCompatibleOnlineAsset(
            assets = mixedAssets,
            supportedAbis = listOf("x86_64")
        )
        assertEquals("GenericDoc-online-1.1-universal.apk", universalFallback?.name)
    }

    @Test
    fun `resolveExpectedSha256 and verifyFileSha256 validate digest and SHA256SUMS`() {
        val sampleFile = tempFolder.newFile("sample.apk").apply {
            writeBytes("genericdoc-online-test-apk".toByteArray(Charsets.UTF_8))
        }
        val expectedHash = UpdatePure.computeSha256Hex("genericdoc-online-test-apk".toByteArray(Charsets.UTF_8))

        val assetWithDigest = UpdateAssetInfo(
            name = "GenericDoc-online-1.1-arm64-v8a.apk",
            downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-arm64-v8a.apk",
            digest = "sha256:$expectedHash"
        )
        assertEquals(expectedHash, UpdatePure.resolveExpectedSha256(assetWithDigest, null))

        val assetWithoutDigest = assetWithDigest.copy(digest = null)
        val sumsText = """
            aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  GenericDoc-1.1-arm64-v8a.apk
            $expectedHash  GenericDoc-online-1.1-arm64-v8a.apk
        """.trimIndent()
        val resolvedFromSums = UpdatePure.resolveExpectedSha256(assetWithoutDigest, sumsText)
        assertNotNull(resolvedFromSums)
        assertEquals(expectedHash, resolvedFromSums)

        assertTrue(UpdatePure.verifyFileSha256(sampleFile, expectedHash))
        assertFalse(UpdatePure.verifyFileSha256(sampleFile, "0".repeat(64)))
    }

    @Test
    fun `isAllowedHttpsUrl permits only GitHub release hosts over HTTPS`() {
        assertTrue(UpdatePure.isAllowedHttpsUrl("https://api.github.com/repos/EduDominguezR/genericdoc/releases/latest"))
        assertTrue(UpdatePure.isAllowedHttpsUrl("https://github.com/EduDominguezR/genericdoc/releases/latest"))
        assertTrue(UpdatePure.isAllowedHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset-123/app.apk"))

        assertFalse(UpdatePure.isAllowedHttpsUrl("http://github.com/EduDominguezR/genericdoc/releases/latest"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("https://evil.com/release.apk"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("https://api.github.com.evil.com/release"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("https://github.com@evil.com/release.apk"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("   "))
    }

    @Test
    fun `sanitizeApkFileName strips path traversal and unsafe characters`() {
        assertEquals(
            "GenericDoc-online-1.2-arm64-v8a.apk",
            UpdatePure.sanitizeApkFileName("../../dir/GenericDoc-online-1.2-arm64-v8a.apk")
        )
        assertEquals(
            "my_apk_1.apk",
            UpdatePure.sanitizeApkFileName("..my apk 1")
        )
    }

    @Test
    fun `OfflineUpdateService is unsupported and never active`() = runBlocking {
        val service = OfflineUpdateService()
        assertFalse(service.isSupported)
        assertFalse(service.isConnectionActive)
        val outcome = service.checkForUpdates("1.0", listOf("arm64-v8a"))
        assertTrue(outcome is UpdateCheckOutcome.UnavailableInOfflineBuild)
        val dlOutcome = service.downloadUpdate(
            asset = UpdateAssetInfo("GenericDoc-online-1.1-arm64-v8a.apk", "https://github.com/a.apk"),
            expectedSha256 = "a".repeat(64),
            destinationDir = tempFolder.newFolder("offline_dl")
        )
        assertTrue(dlOutcome is com.genericdoc.app.online.UpdateDownloadOutcome.UnavailableInOfflineBuild)
    }
}
