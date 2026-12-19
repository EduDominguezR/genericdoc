package com.genericdoc.app

import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.online.HttpOnlineServices
import com.genericdoc.app.online.OnlineActionResult
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class HttpOnlineServicesTest {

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
    fun `enhancePageRemote posts sanitized bytes and returns enhanced image on 200`() = runBlocking {
        val expectedResponse = byteArrayOf(9, 8, 7, 6)
        server.createContext("/enhance") { exchange ->
            requestCount.incrementAndGet()
            exchange.requestBody.readBytes()
            exchange.responseHeaders.add("Content-Type", "image/jpeg")
            exchange.sendResponseHeaders(200, expectedResponse.size.toLong())
            exchange.responseBody.use { it.write(expectedResponse) }
        }

        val service = HttpOnlineServices(allowLocalhostHttpForTest = true)
        val result = service.enhancePageRemote(byteArrayOf(1, 2, 3), "$baseUrl/enhance")
        assertTrue(result is OnlineActionResult.Success)
        assertArrayEquals(expectedResponse, (result as OnlineActionResult.Success).payloadBytes)
        assertEquals(1, requestCount.get())
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `enhancePageRemote blocks request and makes zero HTTP calls in OFFLINE mode`() = runBlocking {
        server.createContext("/enhance") { exchange ->
            requestCount.incrementAndGet()
            exchange.sendResponseHeaders(200, -1)
        }
        NetworkGate.setMode(AppOperationMode.OFFLINE)

        val service = HttpOnlineServices(allowLocalhostHttpForTest = true)
        val result = service.enhancePageRemote(byteArrayOf(1, 2, 3), "$baseUrl/enhance")
        assertTrue(result is OnlineActionResult.Failed)
        assertEquals(0, requestCount.get())
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `enhancePageRemote rejects plain HTTP when localhost test flag is disabled`() = runBlocking {
        val service = HttpOnlineServices(allowLocalhostHttpForTest = false)
        val result = service.enhancePageRemote(byteArrayOf(1, 2, 3), "$baseUrl/enhance")
        assertTrue(result is OnlineActionResult.Failed)
        assertEquals(0, requestCount.get())
    }

    @Test
    fun `enhancePageRemote handles HTTP error status cleanly`() = runBlocking {
        server.createContext("/fail") { exchange ->
            requestCount.incrementAndGet()
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }

        val service = HttpOnlineServices(allowLocalhostHttpForTest = true)
        val result = service.enhancePageRemote(byteArrayOf(1, 2, 3), "$baseUrl/fail")
        assertTrue(result is OnlineActionResult.Failed)
        assertEquals(1, requestCount.get())
        assertFalse(service.isConnectionActive)
    }
}
