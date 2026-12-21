package com.genericdoc.app.online

import android.content.Context
import com.genericdoc.app.R
import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.net.BlockedUpdaterUrlException
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.net.NetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

class GitHubUpdateService(
    private val context: Context? = null,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
    private val allowLocalhostHttpForTest: Boolean = false,
    private val releaseUrlOverrideForTest: String? = null
) : UpdateService {

    private val activeRequests = AtomicInteger(0)

    override val isRequestActive: Boolean
        get() = activeRequests.get() > 0

    override suspend fun checkForUpdates(
        currentVersionName: String,
        supportedAbis: List<String>
    ): UpdateCheckOutcome = withContext(Dispatchers.IO) {
        val targetUrl = releaseUrlOverrideForTest ?: UpdatePure.GITHUB_LATEST_RELEASE_URL
        activeRequests.incrementAndGet()
        try {
            val jsonBytes = fetchBytesWithValidatedRedirects(
                initialUrl = targetUrl,
                acceptHeader = "application/vnd.github+json"
            )
            val release = UpdatePure.parseGitHubReleaseJson(jsonBytes.toString(Charsets.UTF_8))
            if (release.isDraft || release.isPrerelease) {
                return@withContext UpdateCheckOutcome.UpToDate
            }
            if (!UpdatePure.isRemoteNewer(release.tagName, currentVersionName)) {
                return@withContext UpdateCheckOutcome.UpToDate
            }

            val selectedAsset = UpdatePure.selectCompatibleAsset(
                assets = release.assets,
                supportedAbis = supportedAbis
            )?.takeIf { asset ->
                NetworkGate.isAllowedUpdaterUrl(asset.downloadUrl, allowLocalhostHttpForTest)
            }

            val sha256 = resolveSha256(selectedAsset, release.assets)

            val safeHtmlUrl = release.htmlUrl.takeIf {
                NetworkGate.isAllowedUpdaterUrl(it, allowLocalhostHttpForTest)
            } ?: UpdatePure.GITHUB_RELEASES_WEB_URL

            UpdateCheckOutcome.UpdateAvailable(
                release = release.copy(htmlUrl = safeHtmlUrl),
                asset = selectedAsset,
                expectedSha256 = sha256,
                compatibleApkAvailable = selectedAsset != null
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (rl: RateLimitedException) {
            UpdateCheckOutcome.Failed(
                reason = context?.getString(R.string.update_error_rate_limit, rl.statusCode)
                    ?: "GitHub rate limit reached (HTTP ${rl.statusCode}).",
                isRateLimited = true
            )
        } catch (t: Throwable) {
            AppLog.error("updates", "Error comprobando actualizaciones", t)
            UpdateCheckOutcome.Failed(reason = mapFailureReason(t))
        } finally {
            activeRequests.updateAndGet { (it - 1).coerceAtLeast(0) }
        }
    }

    private suspend fun resolveSha256(
        selectedAsset: UpdateAssetInfo?,
        allAssets: List<UpdateAssetInfo>
    ): String? {
        if (selectedAsset == null) return null
        UpdatePure.normalizeSha256Hex(selectedAsset.digest)?.let { return it }
        val sumsAsset = UpdatePure.findSha256SumsAsset(allAssets) ?: return null
        if (!NetworkGate.isAllowedUpdaterUrl(sumsAsset.downloadUrl, allowLocalhostHttpForTest)) return null
        return runCatching {
            val sumsBytes = fetchBytesWithValidatedRedirects(
                initialUrl = sumsAsset.downloadUrl,
                acceptHeader = "text/plain"
            )
            UpdatePure.parseSha256SumsLine(
                sha256SumsContent = sumsBytes.toString(Charsets.UTF_8),
                targetFileName = selectedAsset.name
            )
        }.getOrNull()
    }

    override suspend fun downloadUpdate(
        asset: UpdateAssetInfo,
        expectedSha256: String?,
        destinationDir: File,
        allowMetered: Boolean,
        networkStateProvider: () -> NetworkState,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): UpdateDownloadOutcome = withContext(Dispatchers.IO) {
        val initialNet = networkStateProvider()
        if (initialNet == NetworkState.NONE) {
            return@withContext UpdateDownloadOutcome.NetworkLost
        }
        if (initialNet == NetworkState.METERED && !allowMetered) {
            return@withContext UpdateDownloadOutcome.SwitchedToMetered(0L)
        }
        if (!NetworkGate.isAllowedUpdaterUrl(asset.downloadUrl, allowLocalhostHttpForTest)) {
            return@withContext UpdateDownloadOutcome.Failed(
                reason = context?.getString(R.string.update_error_host_blocked)
                    ?: "URL blocked: only HTTPS to GitHub is allowed."
            )
        }
        val normalizedExpected = UpdatePure.normalizeSha256Hex(expectedSha256)
            ?: return@withContext UpdateDownloadOutcome.Failed(
                reason = context?.getString(R.string.update_error_missing_sha256)
                    ?: "No SHA-256 checksum was found to verify the APK."
            )

        destinationDir.mkdirs()
        val safeName = UpdatePure.sanitizeApkFileName(asset.name)
        val targetFile = File(destinationDir, safeName)
        val partFile = File(destinationDir, "$safeName.part")
        if (partFile.exists()) partFile.delete()

        activeRequests.incrementAndGet()
        var conn: HttpURLConnection? = null
        try {
            conn = openValidatedConnection(
                initialUrl = asset.downloadUrl,
                acceptHeader = "application/vnd.android.package-archive, application/octet-stream"
            )
            val headerLength = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val totalBytes = when {
                headerLength > 0L -> headerLength
                asset.sizeBytes > 0L -> asset.sizeBytes
                else -> -1L
            }
            if (totalBytes > MAX_APK_SIZE_BYTES) {
                throw FileTooLargeException()
            }

            val downloaded = streamToFile(
                conn = conn,
                partFile = partFile,
                totalBytes = totalBytes,
                startedUnmetered = initialNet == NetworkState.UNMETERED,
                allowMetered = allowMetered,
                networkStateProvider = networkStateProvider,
                onProgress = onProgress
            )
            onProgress(downloaded, totalBytes)

            val shaValid = UpdatePure.verifyFileSha256(partFile, normalizedExpected)
            if (!shaValid) {
                partFile.delete()
                return@withContext UpdateDownloadOutcome.Failed(
                    reason = context?.getString(R.string.update_error_sha256_mismatch)
                        ?: "SHA-256 verification failed. The downloaded file was deleted.",
                    sha256Mismatch = true
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            UpdateDownloadOutcome.Success(
                file = targetFile,
                sha256Hex = normalizedExpected,
                sizeBytes = targetFile.length()
            )
        } catch (ce: CancellationException) {
            runCatching { partFile.delete() }
            throw ce
        } catch (_: NetworkLostDuringDownloadException) {
            runCatching { partFile.delete() }
            UpdateDownloadOutcome.NetworkLost
        } catch (sm: SwitchedToMeteredDuringDownloadException) {
            runCatching { partFile.delete() }
            UpdateDownloadOutcome.SwitchedToMetered(sm.downloadedBytes)
        } catch (_: FileTooLargeException) {
            runCatching { partFile.delete() }
            UpdateDownloadOutcome.Failed(
                reason = context?.getString(R.string.update_error_file_too_large)
                    ?: "The APK file exceeds the maximum allowed size."
            )
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            AppLog.error("updates", "Error descargando actualización", t)
            UpdateDownloadOutcome.Failed(reason = mapFailureReason(t))
        } finally {
            runCatching { conn?.disconnect() }
            activeRequests.updateAndGet { (it - 1).coerceAtLeast(0) }
        }
    }

    private suspend fun streamToFile(
        conn: HttpURLConnection,
        partFile: File,
        totalBytes: Long,
        startedUnmetered: Boolean,
        allowMetered: Boolean,
        networkStateProvider: () -> NetworkState,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Long {
        var downloaded = 0L
        var lastReported = -PROGRESS_STEP_BYTES
        val buf = ByteArray(16 * 1024)
        conn.inputStream.use { input ->
            FileOutputStream(partFile).use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val currentNet = networkStateProvider()
                    if (currentNet == NetworkState.NONE) {
                        throw NetworkLostDuringDownloadException()
                    }
                    if (startedUnmetered && !allowMetered && currentNet == NetworkState.METERED) {
                        throw SwitchedToMeteredDuringDownloadException(downloaded)
                    }
                    val read = input.read(buf)
                    if (read <= 0) break
                    downloaded += read
                    if (downloaded > MAX_APK_SIZE_BYTES) {
                        throw FileTooLargeException()
                    }
                    out.write(buf, 0, read)
                    if (downloaded - lastReported >= PROGRESS_STEP_BYTES) {
                        lastReported = downloaded
                        onProgress(downloaded, totalBytes)
                    }
                }
                out.flush()
            }
        }
        return downloaded
    }

    private suspend fun fetchBytesWithValidatedRedirects(
        initialUrl: String,
        acceptHeader: String
    ): ByteArray {
        val conn = openValidatedConnection(initialUrl, acceptHeader)
        return try {
            readStreamCancellable(conn)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private suspend fun openValidatedConnection(
        initialUrl: String,
        acceptHeader: String
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            currentCoroutineContext().ensureActive()
            if (!NetworkGate.isAllowedUpdaterUrl(currentUrl, allowLocalhostHttpForTest)) {
                throw BlockedUpdaterUrlException("URL no permitida: $currentUrl")
            }

            val url = URL(currentUrl)
            val conn = NetworkGate.openConnection(url, allowLocalhostHttpForTest).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("Accept", acceptHeader)
            }

            val status = try {
                conn.responseCode
            } catch (t: Throwable) {
                runCatching { conn.disconnect() }
                throw t
            }

            if (status in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location")?.trim().orEmpty()
                runCatching { conn.disconnect() }
                if (location.isEmpty()) {
                    throw HttpStatusException(status)
                }
                val resolved = URL(url, location).toExternalForm()
                if (!NetworkGate.isAllowedUpdaterUrl(resolved, allowLocalhostHttpForTest)) {
                    throw BlockedUpdaterUrlException("Redirección bloqueada: $resolved")
                }
                currentUrl = resolved
                continue
            }

            if (status == 403 || status == 429) {
                runCatching { conn.disconnect() }
                throw RateLimitedException(status)
            }
            if (status !in 200..299) {
                runCatching { conn.disconnect() }
                throw HttpStatusException(status)
            }

            return conn
        }
        throw IOException("Demasiadas redirecciones.")
    }

    private suspend fun readStreamCancellable(conn: HttpURLConnection): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        conn.inputStream.use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun mapFailureReason(t: Throwable): String {
        return when (t) {
            is RateLimitedException -> context?.getString(R.string.update_error_rate_limit, t.statusCode)
                ?: "GitHub rate limit reached (HTTP ${t.statusCode})."
            is HttpStatusException -> context?.getString(R.string.update_error_http, t.statusCode)
                ?: "GitHub returned HTTP error ${t.statusCode}."
            is BlockedUpdaterUrlException -> context?.getString(R.string.update_error_host_blocked)
                ?: "URL blocked: only HTTPS to GitHub is allowed."
            is SocketTimeoutException -> context?.getString(R.string.update_error_timeout)
                ?: "Connection timed out. Please try again."
            is UnknownHostException, is ConnectException -> context?.getString(R.string.update_error_no_real_connection)
                ?: "No internet connection available. Check your Wi-Fi or mobile data."
            is IOException -> {
                val detail = t.localizedMessage
                    ?: context?.getString(R.string.update_error_network_unavailable)
                    ?: "network unavailable"
                context?.getString(R.string.update_error_io, detail)
                    ?: "Connection error ($detail)."
            }
            else -> t.localizedMessage
                ?: context?.getString(R.string.update_error_failed)
                ?: "Could not check for updates."
        }
    }

    private class NetworkLostDuringDownloadException : IOException("Network lost")
    private class SwitchedToMeteredDuringDownloadException(val downloadedBytes: Long) : IOException("Switched to metered")
    private class RateLimitedException(val statusCode: Int) : IOException("HTTP $statusCode")
    private class HttpStatusException(val statusCode: Int) : IOException("HTTP $statusCode")
    private class FileTooLargeException : IOException("APK demasiado grande")

    companion object {
        private const val MAX_REDIRECTS = 5
        private const val MAX_APK_SIZE_BYTES = 256L * 1024L * 1024L
        private const val PROGRESS_STEP_BYTES = 64L * 1024L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
