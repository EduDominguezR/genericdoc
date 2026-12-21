package com.genericdoc.app

import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.logging.AppLogEnvironment
import com.genericdoc.app.logging.AppLogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppLogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testEnv = AppLogEnvironment(
        versionName = "1.0",
        versionCode = 1,
        deviceModel = "Pixel Test",
        androidVersion = "Android 15 (SDK 35)",
        abi = "arm64-v8a"
    )

    @Test
    fun `appendEvent rotates to keep only the last 30 events`() {
        val filesDir = tempFolder.newFolder("files_30")
        for (i in 1..45) {
            AppLog.appendEvent(
                filesDir = filesDir,
                level = AppLogLevel.ERROR,
                category = "pdf_tools",
                message = "Event $i",
                env = testEnv,
                timestampMs = 1_700_000_000_000L + i
            )
        }

        val report = AppLog.readReport(filesDir)
        val events = AppLog.parseEvents(report)
        assertEquals(AppLog.MAX_EVENTS, events.size)
        val lines = report.lines()
        assertFalse(lines.contains("Message: Event 1"))
        assertFalse(lines.contains("Message: Event 15"))
        assertTrue(lines.contains("Message: Event 16"))
        assertTrue(lines.contains("Message: Event 45"))
    }

    @Test
    fun `appendEvent enforces max 200 KB file size cap`() {
        val filesDir = tempFolder.newFolder("files_size")
        val bigText = "X".repeat(30_000)
        for (i in 1..15) {
            AppLog.appendEvent(
                filesDir = filesDir,
                level = AppLogLevel.ERROR,
                category = "export",
                message = "Item $i",
                throwable = RuntimeException(bigText),
                env = testEnv,
                timestampMs = 1_700_000_000_000L + i
            )
        }

        val file = AppLog.logFile(filesDir)
        assertTrue(file.exists())
        assertTrue(
            "Expected <= ${AppLog.MAX_FILE_BYTES} bytes, got ${file.length()}",
            file.length() <= AppLog.MAX_FILE_BYTES
        )
        assertTrue(AppLog.readReport(filesDir).contains("Item 15"))
    }

    @Test
    fun `formatEvent truncates oversized stack traces and includes environment metadata`() {
        val hugeMessage = "A".repeat(AppLog.MAX_STACK_TRACE_CHARS + 2_000)
        val formatted = AppLog.formatEvent(
            level = AppLogLevel.FATAL,
            category = "crash",
            message = "Crash de prueba",
            throwable = IllegalStateException(hugeMessage),
            env = testEnv,
            timestampMs = 1_700_000_000_000L
        )

        assertTrue(formatted.contains("[FATAL] [crash]"))
        assertTrue(formatted.contains("App: 1.0 (1)"))
        assertTrue(formatted.contains("Device: Pixel Test"))
        assertTrue(formatted.contains("Android 15 (SDK 35)"))
        assertTrue(formatted.contains("ABI: arm64-v8a"))
        assertTrue(formatted.contains("stack trace truncado"))
    }

    @Test
    fun `sanitize strips URIs filesystem paths user filenames and labeled document titles`() {
        val raw = """
            Failed opening /data/user/0/com.genericdoc.app/files/docs/Factura_Enero_2026.pdf
            and content://com.genericdoc.app.fileprovider/pdftools_inputs/Contrato_Privado.pdf
            and file:///storage/emulated/0/Download/DNI_Juan.jpg
            with title="Mi Documento Secreto" doc="Nomina_2026"
            extra file: Resumen_Fiscal.xlsx and foto_privada.png
        """.trimIndent()

        val clean = AppLog.sanitize(raw)
        assertFalse(clean.contains("Factura_Enero_2026"))
        assertFalse(clean.contains("Contrato_Privado"))
        assertFalse(clean.contains("DNI_Juan"))
        assertFalse(clean.contains("Mi Documento Secreto"))
        assertFalse(clean.contains("Nomina_2026"))
        assertFalse(clean.contains("Resumen_Fiscal"))
        assertFalse(clean.contains("foto_privada"))
        assertFalse(clean.contains("/data/user/0"))
        assertFalse(clean.contains("content://"))
        assertFalse(clean.contains("file://"))
        assertTrue(clean.contains("<file>"))
        assertTrue(clean.contains("title=<doc>"))
        assertTrue(clean.contains("doc=<doc>"))
    }

    @Test
    fun `clearLogs deletes persisted log file cleanly`() {
        val filesDir = tempFolder.newFolder("files_clear")
        assertFalse(AppLog.hasLogs(filesDir))

        AppLog.appendEvent(
            filesDir = filesDir,
            level = AppLogLevel.ERROR,
            category = "updates",
            message = "Network error",
            env = testEnv
        )
        assertTrue(AppLog.hasLogs(filesDir))

        AppLog.clearLogs(filesDir)
        assertFalse(AppLog.hasLogs(filesDir))
        assertEquals("", AppLog.readReport(filesDir))
    }
}
