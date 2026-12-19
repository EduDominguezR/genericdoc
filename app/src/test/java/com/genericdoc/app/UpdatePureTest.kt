package com.genericdoc.app

import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.net.NetworkState
import com.genericdoc.app.online.GitHubUpdateService
import com.genericdoc.app.online.UpdateAssetInfo
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdateDownloadOutcome
import com.genericdoc.app.online.UpdatePure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdatePureTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parseGitHubReleaseJson parses release metadata and assets cleanly`() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "body": "Mejoras de estabilidad\n- Corrección en PDF",
              "html_url": "https://github.com/EduDominguezR/genericdoc/releases/tag/v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "GenericDoc-1.2.0-arm64-v8a.apk",
                  "browser_download_url": "https://github.com/EduDominguezR/genericdoc/releases/download/v1.2.0/GenericDoc-1.2.0-arm64-v8a.apk",
                  "size": 123456
                },
                {
                  "name": "GenericDoc-online-1.2.0-arm64-v8a.apk",
                  "browser_download_url": "https://github.com/EduDominguezR/genericdoc/releases/download/v1.2.0/GenericDoc-online-1.2.0-arm64-v8a.apk",
                  "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                  "size": 234567
                }
              ]
            }
        """.trimIndent()

        val release = UpdatePure.parseGitHubReleaseJson(json)
        assertEquals("v1.2.0", release.tagName)
        assertTrue(release.notes.contains("Mejoras de estabilidad"))
        assertFalse(release.isDraft)
        assertFalse(release.isPrerelease)
        assertEquals(2, release.assets.size)
        assertEquals(
            "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            release.assets[1].digest
        )
        assertEquals(234567L, release.assets[1].sizeBytes)
    }

    @Test
    fun `compareVersions and isRemoteNewer strip v prefix and online suffix`() {
        assertEquals(0, UpdatePure.compareVersions("v1.0", "1.0-online"))
        assertFalse(UpdatePure.isRemoteNewer("v1.0", "1.0-online"))
        assertTrue(UpdatePure.isRemoteNewer("v1.1", "1.0-online"))
        assertTrue(UpdatePure.isRemoteNewer("v1.10", "1.2-online"))
        assertTrue(UpdatePure.isRemoteNewer("v1.0.1", "1.0-online"))
        assertFalse(UpdatePure.isRemoteNewer("v0.9.9", "1.0-online"))
        assertFalse(UpdatePure.isRemoteNewer("nightly", "1.0-online"))
    }

    @Test
    fun `selectCompatibleAsset prefers matching ABI falls back to universal and ignores legacy online APKs`() {
        val legacyOnlyAssets = listOf(
            UpdateAssetInfo(
                name = "GenericDoc-online-1.1-arm64-v8a.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-arm64-v8a.apk"
            ),
            UpdateAssetInfo(
                name = "GenericDoc-online-1.1-universal.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-universal.apk"
            )
        )
        assertNull(
            UpdatePure.selectCompatibleAsset(
                assets = legacyOnlyAssets,
                supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
            )
        )

        val mixedAssets = legacyOnlyAssets + listOf(
            UpdateAssetInfo(
                name = "GenericDoc-1.1-armeabi-v7a.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-1.1-armeabi-v7a.apk"
            ),
            UpdateAssetInfo(
                name = "GenericDoc-1.1-arm64-v8a.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-1.1-arm64-v8a.apk"
            ),
            UpdateAssetInfo(
                name = "GenericDoc-1.1-universal.apk",
                downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-1.1-universal.apk"
            )
        )

        val arm64Preferred = UpdatePure.selectCompatibleAsset(
            assets = mixedAssets,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertEquals("GenericDoc-1.1-arm64-v8a.apk", arm64Preferred?.name)

        val universalFallback = UpdatePure.selectCompatibleAsset(
            assets = mixedAssets,
            supportedAbis = listOf("x86_64")
        )
        assertEquals("GenericDoc-1.1-universal.apk", universalFallback?.name)
    }

    @Test
    fun `resolveExpectedSha256 and verifyFileSha256 validate digest and SHA256SUMS`() {
        val sampleFile = tempFolder.newFile("sample.apk").apply {
            writeBytes("genericdoc-online-test-apk".toByteArray(Charsets.UTF_8))
        }
        val expectedHash = UpdatePure.computeSha256Hex("genericdoc-online-test-apk".toByteArray(Charsets.UTF_8))

        val assetWithDigest = UpdateAssetInfo(
            name = "GenericDoc-online-1.1-arm64-v8a.apk",
            downloadUrl = "https://github.com/EduDominguezR/genericdoc/releases/download/v1.1/GenericDoc-online-1.1-arm64-v8a.apk",
            digest = "sha256:$expectedHash"
        )
        assertEquals(expectedHash, UpdatePure.resolveExpectedSha256(assetWithDigest, null))

        val assetWithoutDigest = assetWithDigest.copy(digest = null)
        val sumsText = """
            aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  GenericDoc-1.1-arm64-v8a.apk
            $expectedHash  GenericDoc-online-1.1-arm64-v8a.apk
        """.trimIndent()
        val resolvedFromSums = UpdatePure.resolveExpectedSha256(assetWithoutDigest, sumsText)
        assertNotNull(resolvedFromSums)
        assertEquals(expectedHash, resolvedFromSums)

        assertTrue(UpdatePure.verifyFileSha256(sampleFile, expectedHash))
        assertFalse(UpdatePure.verifyFileSha256(sampleFile, "0".repeat(64)))
    }

    @Test
    fun `isAllowedHttpsUrl permits only GitHub release hosts over HTTPS`() {
        assertTrue(UpdatePure.isAllowedHttpsUrl("https://api.github.com/repos/EduDominguezR/genericdoc/releases/latest"))
        assertTrue(UpdatePure.isAllowedHttpsUrl("https://github.com/EduDominguezR/genericdoc/releases/latest"))
        assertTrue(UpdatePure.isAllowedHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset-123/app.apk"))

        assertFalse(UpdatePure.isAllowedHttpsUrl("http://github.com/EduDominguezR/genericdoc/releases/latest"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("https://evil.com/release.apk"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("https://api.github.com.evil.com/release"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("https://github.com@evil.com/release.apk"))
        assertFalse(UpdatePure.isAllowedHttpsUrl("   "))
    }

    @Test
    fun `sanitizeApkFileName strips path traversal and unsafe characters`() {
        assertEquals(
            "GenericDoc-online-1.2-arm64-v8a.apk",
            UpdatePure.sanitizeApkFileName("../../dir/GenericDoc-online-1.2-arm64-v8a.apk")
        )
        assertEquals(
            "my_apk_1.apk",
            UpdatePure.sanitizeApkFileName("..my apk 1")
        )
    }

    @Test
    fun `GitHubUpdateService blocks download when network state is NONE or host is disallowed`() = runBlocking {
        val service = GitHubUpdateService()
        assertFalse(service.isRequestActive)
        val noNetOutcome = service.downloadUpdate(
            asset = UpdateAssetInfo("GenericDoc-1.1-arm64-v8a.apk", "https://github.com/a.apk"),
            expectedSha256 = "a".repeat(64),
            destinationDir = tempFolder.newFolder("offline_dl"),
            networkStateProvider = { NetworkState.NONE }
        )
        assertTrue(noNetOutcome is UpdateDownloadOutcome.NetworkLost)

        val blockedHostOutcome = service.downloadUpdate(
            asset = UpdateAssetInfo("GenericDoc-1.1-arm64-v8a.apk", "https://evil.example/a.apk"),
            expectedSha256 = "a".repeat(64),
            destinationDir = tempFolder.newFolder("blocked_dl"),
            networkStateProvider = { NetworkState.UNMETERED }
        )
        assertTrue(blockedHostOutcome is UpdateDownloadOutcome.Failed)
        assertFalse(NetworkGate.isAllowedUpdaterUrl("https://evil.example/a.apk"))
        assertFalse(service.isRequestActive)
    }

    @Test
    fun `markdownNotesToPlainText formats real CHANGELOG 1_0 entry cleanly`() {
        val changelogEntry = """
            Fecha: 2026-12-18

            ### Novedades iniciales
            - **Escaneo de documentos:** detección automática de bordes y corrección de perspectiva con OpenCV, avisos de calidad en tiempo real (poca luz, sombras, desenfoque), recorte manual de cuatro esquinas, rotación, brillo, contraste, filtros (Original, Mejorado, Grises y Blanco y negro), firma y marca de agua.
            - **OCR sin conexión:** reconocimiento de texto local en español e inglés (`eng` y `spa` incluidos en la app) para crear PDFs buscables (A4, A5, Carta, Legal) y buscar dentro de la Biblioteca.
            - **12 herramientas PDF integradas:** PDF a imágenes, PDF a imagen larga, unir, extraer, reordenar, comprimir, proteger con contraseña, firmar, marca de agua y exportación básica a Word (`.docx`), PowerPoint (`.pptx`) y Excel (`.xlsx`).
            - **Visor de documentos guardados:** apertura y lectura interna de documentos escaneados y PDFs generados desde herramientas, con copia interna para compartir y editar de forma fiable.
            - **Edición de documentos y PDFs guardados:** agregar páginas (escaneo, galería u otro PDF con selección de rangos), borrar, reordenar, duplicar y rotar páginas sin sobrescribir hasta guardar.
            - **Modo Offline/Online unificado:** aplicación única (`com.genericdoc.app`) que funciona sin conexión por defecto. Todas las peticiones salientes pasan por `NetworkGate` y requieren activar Modo Online; las actualizaciones desde GitHub Releases verifican SHA-256, nombre de paquete, firma (con soporte de múltiples firmantes y rotación de claves en API 28+) y `versionCode` superior.
            - **Información de versión en Ajustes:** muestra la versión instalada (`versionName` y `versionCode`) y el modo activo (Offline/Online) sin realizar peticiones de red.
        """.trimIndent()

        val plain = UpdatePure.markdownNotesToPlainText(changelogEntry)
        assertTrue(plain.startsWith("Fecha: 2026-12-18\n\nNovedades iniciales\n• Escaneo de documentos:"))
        assertFalse(plain.contains("###"))
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("`"))
        assertTrue(plain.contains("• OCR sin conexión: reconocimiento de texto local en español e inglés (eng y spa incluidos en la app)"))
        assertTrue(plain.contains("(com.genericdoc.app)"))
        assertTrue(plain.contains("versionName y versionCode"))
    }

    @Test
    fun `markdownNotesToPlainText handles links code HTML nested lists underscores and plain text`() {
        val raw = """
            ## Título principal
            Revisa [la guía](https://github.com/EduDominguezR/genericdoc) y el archivo `GenericDoc_1.0_arm64-v8a.apk`.
            <b>Negrita HTML</b>, __negrita md__, *cursiva*, _otra cursiva_, ***ambas*** y ___también___.
            - Elemento 1
              - Sub-elemento A
              * Sub-elemento B
            ### Segunda sección
            Texto plano con mi_variable_interna y <!-- comentario --> fin.
            ```kotlin
            val x = 1
            ```
        """.trimIndent()

        val expected = """
            Título principal
            Revisa la guía y el archivo GenericDoc_1.0_arm64-v8a.apk.
            Negrita HTML, negrita md, cursiva, otra cursiva, ambas y también.
            • Elemento 1
              • Sub-elemento A
              • Sub-elemento B

            Segunda sección
            Texto plano con mi_variable_interna y  fin.
            val x = 1
        """.trimIndent()

        assertEquals(expected, UpdatePure.markdownNotesToPlainText(raw))

        val plainOnly = "Sin formato.\nSegunda línea normal."
        assertEquals(plainOnly, UpdatePure.markdownNotesToPlainText(plainOnly))
        assertEquals("", UpdatePure.markdownNotesToPlainText("   \n  "))
    }
}
