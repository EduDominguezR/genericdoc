package com.genericdoc.app

import com.genericdoc.app.online.ApkUpdateVerifier
import com.genericdoc.app.online.ApkVerifyResult
import com.genericdoc.app.online.SigningDigestSet
import com.genericdoc.app.online.UpdatePure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ApkUpdateVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `signaturesMatch accepts identical single signer and normalizes hex case`() {
        val digest = ApkUpdateVerifier.sha256Hex("cert-a".toByteArray())
        assertEquals(64, digest.length)
        assertTrue(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(digest)),
                archive = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(digest.uppercase()))
            )
        )
    }

    @Test
    fun `signaturesMatch rejects different single signer`() {
        val certA = ApkUpdateVerifier.sha256Hex("cert-a".toByteArray())
        val certB = ApkUpdateVerifier.sha256Hex("cert-b".toByteArray())
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(certA)),
                archive = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(certB))
            )
        )
    }

    @Test
    fun `signaturesMatch accepts multiple signers regardless of order and rejects subset`() {
        val certA = ApkUpdateVerifier.sha256Hex("cert-a".toByteArray())
        val certB = ApkUpdateVerifier.sha256Hex("cert-b".toByteArray())
        assertTrue(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = true, currentSigners = linkedSetOf(certA, certB)),
                archive = SigningDigestSet(hasMultipleSigners = true, currentSigners = linkedSetOf(certB, certA))
            )
        )
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = true, currentSigners = linkedSetOf(certA, certB)),
                archive = SigningDigestSet(hasMultipleSigners = true, currentSigners = setOf(certA))
            )
        )
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(certA)),
                archive = SigningDigestSet(hasMultipleSigners = true, currentSigners = linkedSetOf(certA, certB))
            )
        )
    }

    @Test
    fun `signaturesMatch accepts key rotation via archive signingCertificateHistory and rejects unknown key`() {
        val oldKey = ApkUpdateVerifier.sha256Hex("old-key".toByteArray())
        val newKey = ApkUpdateVerifier.sha256Hex("new-key".toByteArray())
        val attackerKey = ApkUpdateVerifier.sha256Hex("attacker-key".toByteArray())

        // Installed app still uses oldKey; new APK rotated to newKey with oldKey in history
        assertTrue(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(oldKey)),
                archive = SigningDigestSet(
                    hasMultipleSigners = false,
                    currentSigners = setOf(newKey),
                    historySigners = linkedSetOf(oldKey, newKey)
                )
            )
        )

        // Installed app already on newKey must NOT accept APK signed only by oldKey
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(
                    hasMultipleSigners = false,
                    currentSigners = setOf(newKey),
                    historySigners = linkedSetOf(oldKey, newKey)
                ),
                archive = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(oldKey))
            )
        )

        // Attacker key not in history must fail
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(hasMultipleSigners = false, currentSigners = setOf(attackerKey)),
                archive = SigningDigestSet(
                    hasMultipleSigners = false,
                    currentSigners = setOf(newKey),
                    historySigners = linkedSetOf(oldKey, newKey)
                )
            )
        )
    }

    @Test
    fun `signaturesMatch rejects unsigned APK or missing installed signature`() {
        val certA = ApkUpdateVerifier.sha256Hex("cert-a".toByteArray())
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(currentSigners = setOf(certA)),
                archive = SigningDigestSet(currentSigners = emptySet())
            )
        )
        assertFalse(
            ApkUpdateVerifier.signaturesMatch(
                installed = SigningDigestSet(currentSigners = emptySet()),
                archive = SigningDigestSet(currentSigners = setOf(certA))
            )
        )
        assertEquals(
            ApkVerifyResult.SignatureMismatch,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedSigning = SigningDigestSet(currentSigners = setOf(certA)),
                archivePackageName = "com.genericdoc.app",
                archiveVersionCode = 11L,
                archiveSigning = SigningDigestSet(currentSigners = emptySet())
            )
        )
    }

    @Test
    fun `verifyArchiveMetadata accepts valid newer APK and rejects each failure distinctly`() {
        val certA = ApkUpdateVerifier.sha256Hex("cert-a".toByteArray())
        val certB = ApkUpdateVerifier.sha256Hex("cert-b".toByteArray())

        assertEquals(
            ApkVerifyResult.Valid,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedCertDigests = setOf(certA),
                archivePackageName = "com.genericdoc.app",
                archiveVersionCode = 11L,
                archiveCertDigests = setOf(certA)
            )
        )

        assertEquals(
            ApkVerifyResult.PackageMismatch,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedCertDigests = setOf(certA),
                archivePackageName = "com.evil.clone",
                archiveVersionCode = 11L,
                archiveCertDigests = setOf(certA)
            )
        )

        assertEquals(
            ApkVerifyResult.SignatureMismatch,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedCertDigests = setOf(certA),
                archivePackageName = "com.genericdoc.app",
                archiveVersionCode = 11L,
                archiveCertDigests = setOf(certB)
            )
        )

        assertEquals(
            ApkVerifyResult.VersionNotNewer,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedCertDigests = setOf(certA),
                archivePackageName = "com.genericdoc.app",
                archiveVersionCode = 10L,
                archiveCertDigests = setOf(certA)
            )
        )

        assertEquals(
            ApkVerifyResult.VersionNotNewer,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedCertDigests = setOf(certA),
                archivePackageName = "com.genericdoc.app",
                archiveVersionCode = 9L,
                archiveCertDigests = setOf(certA)
            )
        )

        assertEquals(
            ApkVerifyResult.Unreadable,
            ApkUpdateVerifier.verifyArchiveMetadata(
                installedPackageName = "com.genericdoc.app",
                installedVersionCode = 10L,
                installedCertDigests = setOf(certA),
                archivePackageName = null,
                archiveVersionCode = 11L,
                archiveCertDigests = setOf(certA)
            )
        )
    }

    @Test
    fun `shouldRunAutoCheck enforces 12 hour throttle`() {
        val twelveHoursMs = UpdatePure.AUTO_CHECK_INTERVAL_MS
        val baseTime = 1_700_000_000_000L

        assertTrue(UpdatePure.shouldRunAutoCheck(nowMs = baseTime, lastCheckAtMs = 0L))
        assertFalse(UpdatePure.shouldRunAutoCheck(nowMs = baseTime + twelveHoursMs - 1L, lastCheckAtMs = baseTime))
        assertTrue(UpdatePure.shouldRunAutoCheck(nowMs = baseTime + twelveHoursMs, lastCheckAtMs = baseTime))
        assertTrue(UpdatePure.shouldRunAutoCheck(nowMs = baseTime + twelveHoursMs + 60_000L, lastCheckAtMs = baseTime))
    }

    @Test
    fun `shouldResumePendingInstall resumes only when path exists and permission is granted`() {
        assertTrue(UpdatePure.shouldResumePendingInstall("/cache/updates/a.apk", apkExists = true, canInstallPackages = true))
        assertFalse(UpdatePure.shouldResumePendingInstall(null, apkExists = true, canInstallPackages = true))
        assertFalse(UpdatePure.shouldResumePendingInstall("/cache/updates/a.apk", apkExists = false, canInstallPackages = true))
        assertFalse(UpdatePure.shouldResumePendingInstall("/cache/updates/a.apk", apkExists = true, canInstallPackages = false))
    }

    @Test
    fun `cleanupStaleUpdateApks deletes apk and part files and leaves other files untouched`() {
        val cacheDir = tempFolder.newFolder("cache")
        val updatesDir = ApkUpdateVerifier.updatesDir(cacheDir).apply { mkdirs() }
        val apk = File(updatesDir, "GenericDoc-1.2-arm64-v8a.apk").apply { writeText("apk") }
        val part = File(updatesDir, "GenericDoc-1.2-arm64-v8a.apk.part").apply { writeText("part") }
        val other = File(updatesDir, "keep.txt").apply { writeText("keep") }

        ApkUpdateVerifier.cleanupStaleUpdateApks(cacheDir)

        assertFalse(apk.exists())
        assertFalse(part.exists())
        assertTrue(other.exists())
    }
}
