package com.genericdoc.app.net

import com.genericdoc.app.data.prefs.AppOperationMode
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class OfflineModeException(
    message: String = "Modo Offline activo: conexión bloqueada."
) : IOException(message)

/**
 * Puerta central obligatoria para toda petición de red saliente.
 * Ninguna clase fuera de este paquete puede invocar URL.openConnection().
 */
object NetworkGate {
    @Volatile
    private var currentMode: AppOperationMode = AppOperationMode.OFFLINE

    @Volatile
    private var modeReader: (() -> AppOperationMode)? = null

    fun setMode(mode: AppOperationMode) {
        currentMode = mode
    }

    fun getMode(): AppOperationMode = modeReader?.invoke() ?: currentMode

    fun bindModeReader(reader: (() -> AppOperationMode)?) {
        modeReader = reader
    }

    fun isOnline(): Boolean = getMode() == AppOperationMode.ONLINE

    fun requireOnline() {
        if (getMode() != AppOperationMode.ONLINE) {
            throw OfflineModeException()
        }
    }

    fun openConnection(url: URL): HttpURLConnection {
        requireOnline()
        return url.openConnection() as HttpURLConnection
    }

    fun resetForTest() {
        modeReader = null
        currentMode = AppOperationMode.OFFLINE
    }
}
