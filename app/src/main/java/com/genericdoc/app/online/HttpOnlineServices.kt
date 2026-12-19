package com.genericdoc.app.online

import android.content.Context
import com.genericdoc.app.R
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.net.OfflineModeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

class HttpOnlineServices(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
    private val allowLocalhostHttpForTest: Boolean = false,
    private val context: Context? = null
) : OnlineServices {

    private val activeRequests = AtomicInteger(0)

    override val isConnectionActive: Boolean
        get() = activeRequests.get() > 0

    override suspend fun enhancePageRemote(
        strippedJpegBytes: ByteArray,
        endpointUrl: String
    ): OnlineActionResult = withContext(Dispatchers.IO) {
        try {
            NetworkGate.requireOnline()
        } catch (_: OfflineModeException) {
            return@withContext OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_mode_required)
                    ?: "Switch to Online mode to use internet features."
            )
        }

        val cleanUrl = endpointUrl.trim()
        if (cleanUrl.isEmpty()) {
            return@withContext OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_bad_url)
                    ?: "Configure an HTTPS URL in Settings first."
            )
        }
        if (strippedJpegBytes.isEmpty()) {
            return@withContext OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_no_image)
                    ?: "No valid image to send."
            )
        }

        val payloadNoExif = JpegMetadataSanitizer.stripExifMetadata(strippedJpegBytes)
        var conn: HttpURLConnection? = null
        activeRequests.incrementAndGet()
        try {
            val url = URL(cleanUrl)
            validateUrl(url)
            conn = NetworkGate.openConnection(url).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("Accept", "image/jpeg, image/png")
                setRequestProperty("X-GenericDoc-Exif", "stripped")
            }

            conn.outputStream.use { out ->
                currentCoroutineContext().ensureActive()
                out.write(payloadNoExif)
                out.flush()
            }

            val status = conn.responseCode
            if (status !in 200..299) {
                return@withContext OnlineActionResult.Failed(
                    context?.getString(R.string.vm_online_http_error, status)
                        ?: "Server returned HTTP $status."
                )
            }

            val resultBytes = readStreamCancellable(conn)
            if (resultBytes.isEmpty()) {
                return@withContext OnlineActionResult.Failed(
                    context?.getString(R.string.vm_online_empty_response)
                        ?: "Empty server response."
                )
            }

            OnlineActionResult.Success(
                message = context?.getString(R.string.vm_online_success)
                    ?: "Page enhanced online.",
                payloadBytes = resultBytes
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OfflineModeException) {
            OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_mode_required)
                    ?: "Switch to Online mode to use internet features."
            )
        } catch (_: SocketTimeoutException) {
            OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_timeout)
                    ?: "Connection timed out."
            )
        } catch (_: UnknownHostException) {
            OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_no_network)
                    ?: "No internet connection."
            )
        } catch (io: IOException) {
            val detail = io.localizedMessage
                ?: context?.getString(R.string.vm_online_network_unavailable)
                ?: "network unavailable"
            OnlineActionResult.Failed(
                context?.getString(R.string.vm_online_io_error, detail)
                    ?: "Connection error ($detail)."
            )
        } catch (t: Throwable) {
            OnlineActionResult.Failed(
                t.localizedMessage
                    ?: context?.getString(R.string.vm_online_failed)
                    ?: "Online enhancement failed."
            )
        } finally {
            activeRequests.updateAndGet { (it - 1).coerceAtLeast(0) }
            runCatching { conn?.disconnect() }
        }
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

    private fun validateUrl(url: URL) {
        val protocol = url.protocol.lowercase()
        if (protocol == "https") return
        val isLocalTestHost = allowLocalhostHttpForTest &&
            protocol == "http" &&
            (url.host == "127.0.0.1" || url.host == "localhost")
        if (!isLocalTestHost) {
            throw IllegalArgumentException(
                context?.getString(R.string.vm_online_https_only)
                    ?: "Only HTTPS URLs are allowed."
            )
        }
    }
}
