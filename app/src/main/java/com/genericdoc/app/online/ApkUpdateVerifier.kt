package com.genericdoc.app.online

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

sealed interface ApkVerifyResult {
    data object Valid : ApkVerifyResult
    data object Unreadable : ApkVerifyResult
    data object PackageMismatch : ApkVerifyResult
    data object SignatureMismatch : ApkVerifyResult
    data object VersionNotNewer : ApkVerifyResult
}

/**
 * Normalized SHA-256 certificate digests extracted from a [PackageInfo].
 * On API 28+, [currentSigners] mirrors `apkContentsSigners` and [historySigners] mirrors
 * `signingCertificateHistory` (empty when [hasMultipleSigners] is true).
 * On API 24–27, [currentSigners] mirrors `signatures` and [historySigners] is empty.
 */
data class SigningDigestSet(
    val hasMultipleSigners: Boolean = false,
    val currentSigners: Set<String> = emptySet(),
    val historySigners: Set<String> = emptySet()
)

object ApkUpdateVerifier {
    const val UPDATES_CACHE_SUBDIR = "updates"

    fun sha256Hex(certBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Pure certificate-set comparison using SHA-256 hex digests:
     * - Empty signers on either side (e.g., unsigned APK) -> false.
     * - If either side has multiple signers -> exact set equality of current signers (order-independent).
     * - Single signer -> installed current signer must match the archive's current signer OR any entry
     *   in the archive's signingCertificateHistory (supports Android API 28+ key rotation while
     *   rejecting revoked/older-only keys after rotation).
     */
    fun signaturesMatch(installed: SigningDigestSet, archive: SigningDigestSet): Boolean {
        val installedCurrent = normalizeDigests(installed.currentSigners)
        val archiveCurrent = normalizeDigests(archive.currentSigners)
        if (installedCurrent.isEmpty() || archiveCurrent.isEmpty()) return false

        if (installed.hasMultipleSigners || archive.hasMultipleSigners) {
            return installedCurrent == archiveCurrent
        }

        val archiveHistory = normalizeDigests(archive.historySigners)
        val archiveEligible = archiveCurrent + archiveHistory
        return installedCurrent.all { it in archiveEligible }
    }

    fun verifyArchiveMetadata(
        installedPackageName: String,
        installedVersionCode: Long,
        installedSigning: SigningDigestSet,
        archivePackageName: String?,
        archiveVersionCode: Long?,
        archiveSigning: SigningDigestSet
    ): ApkVerifyResult {
        if (archivePackageName.isNullOrBlank() || archiveVersionCode == null) {
            return ApkVerifyResult.Unreadable
        }
        if (archivePackageName != installedPackageName) {
            return ApkVerifyResult.PackageMismatch
        }
        if (!signaturesMatch(installedSigning, archiveSigning)) {
            return ApkVerifyResult.SignatureMismatch
        }
        if (archiveVersionCode <= installedVersionCode) {
            return ApkVerifyResult.VersionNotNewer
        }
        return ApkVerifyResult.Valid
    }

    fun verifyArchiveMetadata(
        installedPackageName: String,
        installedVersionCode: Long,
        installedCertDigests: Set<String>,
        archivePackageName: String?,
        archiveVersionCode: Long?,
        archiveCertDigests: Set<String>
    ): ApkVerifyResult = verifyArchiveMetadata(
        installedPackageName = installedPackageName,
        installedVersionCode = installedVersionCode,
        installedSigning = SigningDigestSet(
            hasMultipleSigners = installedCertDigests.size > 1,
            currentSigners = installedCertDigests
        ),
        archivePackageName = archivePackageName,
        archiveVersionCode = archiveVersionCode,
        archiveSigning = SigningDigestSet(
            hasMultipleSigners = archiveCertDigests.size > 1,
            currentSigners = archiveCertDigests
        )
    )

    fun verifyDownloadedApk(context: Context, apkFile: File): ApkVerifyResult {
        if (!apkFile.exists() || !apkFile.isFile) return ApkVerifyResult.Unreadable
        val pm = context.packageManager
        val flags = signingInfoFlags()
        val installedInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, flags)
            }
        }.getOrNull() ?: return ApkVerifyResult.Unreadable

        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }
        }.getOrNull() ?: return ApkVerifyResult.Unreadable

        return verifyArchiveMetadata(
            installedPackageName = context.packageName,
            installedVersionCode = longVersionCodeOf(installedInfo),
            installedSigning = extractSigningDigestSet(installedInfo),
            archivePackageName = archiveInfo.packageName,
            archiveVersionCode = longVersionCodeOf(archiveInfo),
            archiveSigning = extractSigningDigestSet(archiveInfo)
        )
    }

    fun updatesDir(cacheDir: File): File = File(cacheDir, UPDATES_CACHE_SUBDIR)

    fun cleanupStaleUpdateApks(cacheDir: File) {
        val dir = updatesDir(cacheDir)
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk", ignoreCase = true) ||
                    file.name.endsWith(".part", ignoreCase = true))
            ) {
                runCatching { file.delete() }
            }
        }
    }

    private fun signingInfoFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
    }

    private fun longVersionCodeOf(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun extractSigningDigestSet(info: PackageInfo): SigningDigestSet {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return SigningDigestSet()
            val multiple = signingInfo.hasMultipleSigners()
            val current = digestArray(signingInfo.apkContentsSigners.orEmpty())
            val history = if (multiple) {
                emptySet()
            } else {
                digestArray(signingInfo.signingCertificateHistory.orEmpty())
            }
            SigningDigestSet(
                hasMultipleSigners = multiple,
                currentSigners = current,
                historySigners = history
            )
        } else {
            @Suppress("DEPRECATION")
            val current = digestArray(info.signatures.orEmpty())
            SigningDigestSet(
                hasMultipleSigners = current.size > 1,
                currentSigners = current,
                historySigners = emptySet()
            )
        }
    }

    private fun digestArray(signatures: Array<out Signature>): Set<String> {
        return signatures.mapTo(LinkedHashSet()) { sig -> sha256Hex(sig.toByteArray()) }
    }

    private fun normalizeDigests(digests: Set<String>): Set<String> {
        return digests.mapNotNullTo(LinkedHashSet()) { raw ->
            raw.trim().lowercase().takeIf { it.isNotEmpty() }
        }
    }
}
