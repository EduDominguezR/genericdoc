package com.genericdoc.app.net

import com.genericdoc.app.online.UpdatePure
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class BlockedUpdaterUrlException(
    message: String = "URL rechazada: solo se permite HTTPS hacia GitHub."
) : IOException(message)

/**
 * Puerta central obligatoria para las peticiones de red del actualizador.
 * Ninguna clase fuera de este paquete puede invocar URL.openConnection().
 *
 * Solo permite conexiones HTTPS hacia los hosts autorizados de GitHub Releases
 * (api.github.com, github.com, objects.githubusercontent.com).
 */
object NetworkGate {
    val ALLOWED_HOSTS: Set<String>
        get() = UpdatePure.ALLOWED_HOSTS

    fun isAllowedUpdaterUrl(
        rawUrl: String,
        allowLocalhostHttpForTest: Boolean = false
    ): Boolean = UpdatePure.isAllowedHttpsUrl(rawUrl, allowLocalhostHttpForTest)

    fun validateUpdaterUrl(
        url: URL,
        allowLocalhostHttpForTest: Boolean = false
    ) {
        if (!isAllowedUpdaterUrl(url.toExternalForm(), allowLocalhostHttpForTest)) {
            throw BlockedUpdaterUrlException("URL rechazada: ${url.protocol}://${url.host}")
        }
    }

    fun openConnection(
        url: URL,
        allowLocalhostHttpForTest: Boolean = false
    ): HttpURLConnection {
        validateUpdaterUrl(url, allowLocalhostHttpForTest)
        return url.openConnection() as HttpURLConnection
    }
}
