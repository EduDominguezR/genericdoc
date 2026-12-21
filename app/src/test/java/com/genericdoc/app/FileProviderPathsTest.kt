package com.genericdoc.app

import com.genericdoc.app.online.ApkUpdateVerifier
import com.genericdoc.app.pdftools.PdfToolsViewModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class FileProviderPathsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveAppFile(relativeFromApp: String): File {
        val candidates = listOf(File(relativeFromApp), File("app", relativeFromApp))
        return candidates.firstOrNull { it.exists() }
            ?: error("No se encontró $relativeFromApp desde ${File(".").absolutePath}")
    }

    private fun parseConfiguredPaths(xmlFile: File): List<Pair<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        doc.documentElement.normalize()
        val result = mutableListOf<Pair<String, String>>()
        val children = doc.documentElement.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element) {
                result.add(node.tagName to node.getAttribute("path"))
            }
        }
        return result
    }

    @Test
    fun `file_paths declares every FileProvider directory and never exposes root`() {
        val xmlFile = resolveAppFile("src/main/res/xml/file_paths.xml")
        val entries = parseConfiguredPaths(xmlFile)
        assertTrue("file_paths.xml debe declarar al menos una ruta", entries.isNotEmpty())

        entries.forEach { (tag, path) ->
            val trimmed = path.trim()
            assertFalse(
                "No se debe exponer la raíz en <$tag path=\"$path\" />",
                trimmed.isEmpty() || trimmed == "." || trimmed == "./" || trimmed == "/"
            )
        }

        val cachePaths = entries
            .filter { it.first == "cache-path" }
            .map { it.second.trim().trimEnd('/') + "/" }
            .toSet()

        val expectedCacheDirs = setOf(
            "exports/",
            "${ApkUpdateVerifier.UPDATES_CACHE_SUBDIR}/",
            "${PdfToolsViewModel.PDFTOOLS_INPUTS_SUBDIR}/"
        )

        expectedCacheDirs.forEach { required ->
            assertTrue(
                "Falta <cache-path path=\"$required\" /> en file_paths.xml (encontradas: $cachePaths)",
                required in cachePaths
            )
        }
    }

    @Test
    fun `all source files calling FileProvider use only audited provider directories`() {
        val mainDir = resolveAppFile("src/main/java")
        val auditedCallers = setOf(
            "/export/DocumentExporter.kt",
            "/data/local/DocumentRepository.kt",
            "/pdftools/PdfToolsRunner.kt",
            "/pdftools/PdfToolsViewModel.kt",
            "/ui/scan/UpdateCoordinator.kt"
        )
        val unexpected = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                if (file.readText().contains("FileProvider.getUriForFile")) {
                    val path = file.invariantSeparatorsPath
                    if (auditedCallers.none { path.endsWith(it) }) {
                        unexpected.add(path)
                    }
                }
            }

        assertTrue(
            "Nuevos usos de FileProvider.getUriForFile sin verificar en file_paths.xml: $unexpected",
            unexpected.isEmpty()
        )
    }

    @Test
    fun `cleanupInputCache removes stale pdftools_inputs files and keeps active ones`() {
        val cacheDir = tempFolder.newFolder("cache")
        val dir = PdfToolsViewModel.inputsCacheDir(cacheDir).apply { mkdirs() }
        val active = File(dir, "active_1.pdf").apply { writeText("active") }
        val stale = File(dir, "stale_2.pdf").apply { writeText("stale") }

        PdfToolsViewModel.cleanupInputCache(cacheDir, keepFileNames = setOf("active_1.pdf"))
        assertTrue(active.exists())
        assertFalse(stale.exists())

        PdfToolsViewModel.cleanupInputCache(cacheDir)
        assertFalse(active.exists())
    }
}
