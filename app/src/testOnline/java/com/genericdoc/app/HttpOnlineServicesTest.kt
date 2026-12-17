package com.genericdoc.app

import com.genericdoc.app.online.HttpOnlineServices
import com.genericdoc.app.online.JpegMetadataSanitizer
import com.genericdoc.app.online.OnlineActionResult
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class HttpOnlineServicesTest {

    private lateinit var server: HttpServer
    private var baseUrl: String = ""
    private val receivedExifPresent = AtomicBoolean(false)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()

        val enhancedReply = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

        server.createContext("/enhance-ok") { exchange ->
            val reqBytes = exchange.requestBody.readBytes()
            receivedExifPresent.set(JpegMetadataSanitizer.hasExifApp1(reqBytes))
            exchange.sendResponseHeaders(200, enhancedReply.size.toLong())
            exchange.responseBody.use { it.write(enhancedReply) }
        }

        server.createContext("/enhance-500") { exchange ->
            exchange.requestBody.readBytes()
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }

        server.createContext("/enhance-slow") { exchange ->
            exchange.requestBody.readBytes()
            Thread.sleep(700)
            runCatching {
                exchange.sendResponseHeaders(200, enhancedReply.size.toLong())
                exchange.responseBody.use { it.write(enhancedReply) }
            }
        }

        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `enhancePageRemote succeeds and strips EXIF`() = runBlocking {
        val service = HttpOnlineServices(
            connectTimeoutMs = 2000,
            readTimeoutMs = 2000,
            allowLocalhostHttpForTest = true
        )
        val jpegWithExif = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xE1.toByte(), 0x00, 0x06, 0x45, 0x78, 0x69, 0x66,
            0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02,
            0xFF.toByte(), 0xD9.toByte()
        )
        val enhanceRes = service.enhancePageRemote(jpegWithExif, "$baseUrl/enhance-ok")
        assertTrue(enhanceRes is OnlineActionResult.Success)
        assertFalse(receivedExifPresent.get())
    }

    @Test
    fun `enhancePageRemote handles server 500 error cleanly`() = runBlocking {
        val service = HttpOnlineServices(allowLocalhostHttpForTest = true)
        val res = service.enhancePageRemote(byteArrayOf(0xFF.toByte(), 0xD8.toByte()), "$baseUrl/enhance-500")
        assertTrue(res is OnlineActionResult.Failed)
        assertEquals(false, service.isConnectionActive)
    }

    @Test
    fun `enhancePageRemote handles read timeout cleanly`() = runBlocking {
        val service = HttpOnlineServices(
            connectTimeoutMs = 150,
            readTimeoutMs = 150,
            allowLocalhostHttpForTest = true
        )
        val res = service.enhancePageRemote(byteArrayOf(0xFF.toByte(), 0xD8.toByte()), "$baseUrl/enhance-slow")
        assertTrue(res is OnlineActionResult.Failed)
        assertEquals(false, service.isConnectionActive)
    }

    @Test
    fun `enhancePageRemote supports coroutine cancellation cleanly`() = runBlocking {
        val service = HttpOnlineServices(
            connectTimeoutMs = 2000,
            readTimeoutMs = 2000,
            allowLocalhostHttpForTest = true
        )
        var sawCancellation = false
        val job = launch {
            try {
                service.enhancePageRemote(byteArrayOf(0xFF.toByte(), 0xD8.toByte()), "$baseUrl/enhance-slow")
            } catch (_: CancellationException) {
                sawCancellation = true
            }
        }
        delay(80)
        job.cancel()
        job.join()

        assertTrue(sawCancellation)
        assertFalse(service.isConnectionActive)
    }
}
