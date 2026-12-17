package com.genericdoc.app.online

import android.content.Context
import com.genericdoc.app.R

/**
 * Implementacion vacia usada en la compilacion offline (F-Droid).
 * No realiza ninguna llamada de red ni referencia clases HTTP.
 */
class OfflineOnlineServices(
    private val context: Context? = null
) : OnlineServices {
    override val isOnlineFlavorSupported: Boolean = false
    override val isConnectionActive: Boolean = false

    override suspend fun enhancePageRemote(
        strippedJpegBytes: ByteArray,
        endpointUrl: String
    ): OnlineActionResult {
        val message = context?.getString(R.string.vm_offline_blocked)
            ?: "Offline build without INTERNET permission."
        return OnlineActionResult.UnavailableInOfflineBuild(message)
    }
}
