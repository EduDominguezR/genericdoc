package com.genericdoc.app

import com.genericdoc.app.net.BlockedUpdaterUrlException
import com.genericdoc.app.net.NetworkGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URL

class NetworkGateSecurityTest {

    private fun resolveMainSourceDir(): File {
        val candidates = listOf(File("src/main/java"), File("app/src/main/java"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate src/main/java from ${File(".").absolutePath}")
    }

    @Test
    fun `source scan ensures no unapproved network APIs exist outside NetworkGate and GitHubUpdateService`() {
        val mainDir = resolveMainSourceDir()
        val violations = mutableListOf<String>()
        val directSocketRegex = Regex(
            """(?<!NetworkGate\.)openConnection\s*\(|java\.net\.URL\s*\([^)]*\)\s*\.open|URL\s*\([^)]*\)\s*\.openStream"""
        )
        val bannedNetworkApisRegex = Regex(
            """\b(WebView|DownloadManager|OkHttpClient|Retrofit|HttpClient|CronetEngine|Volley|Socket|ServerSocket|DatagramSocket)\s*[.(]|\bio\.ktor\.client\b"""
        )
        val urlOrConnUsageRegex = Regex("""\b(HttpURLConnection|URL\s*\()""")
        val approvedUrlFiles = setOf(
            "/net/NetworkGate.kt",
            "/online/GitHubUpdateService.kt"
        )

        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val normalizedPath = file.invariantSeparatorsPath
                val isNetworkGate = normalizedPath.endsWith("/net/NetworkGate.kt")
                val isApprovedUrlFile = approvedUrlFiles.any { normalizedPath.endsWith(it) }
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEach
                    if (!isNetworkGate && directSocketRegex.containsMatchIn(line)) {
                        violations.add("DIRECT_SOCKET ${file.name}:${idx + 1}: $trimmed")
                    }
                    if (bannedNetworkApisRegex.containsMatchIn(line)) {
                        violations.add("BANNED_NET_API ${file.name}:${idx + 1}: $trimmed")
                    }
                    if (!isApprovedUrlFile && urlOrConnUsageRegex.containsMatchIn(line)) {
                        violations.add("UNAPPROVED_URL ${file.name}:${idx + 1}: $trimmed")
                    }
                }
            }

        assertTrue(
            "Network gate audit violations found:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `source scan ensures outgoing browser ACTION_VIEW intents route through UpdateFlowController`() {
        val mainDir = resolveMainSourceDir()
        val violations = mutableListOf<String>()
        val browserViewRegex = Regex("""Intent\s*\(\s*Intent\.ACTION_VIEW\s*,""")

        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val content = file.readText()
                if (browserViewRegex.containsMatchIn(content) && !content.contains("UpdateFlowController")) {
                    violations.add("${file.name}: outgoing ACTION_VIEW URL intent outside UpdateFlowController")
                }
            }

        assertTrue(
            "Unguarded outgoing browser intents found:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `NetworkGate allows only HTTPS GitHub release hosts and rejects others`() {
        assertTrue(NetworkGate.isAllowedUpdaterUrl("https://api.github.com/repos/EduDominguezR/genericdoc/releases/latest"))
        assertTrue(NetworkGate.isAllowedUpdaterUrl("https://github.com/EduDominguezR/genericdoc/releases/latest"))
        assertTrue(NetworkGate.isAllowedUpdaterUrl("https://objects.githubusercontent.com/asset.apk"))

        assertFalse(NetworkGate.isAllowedUpdaterUrl("http://github.com/EduDominguezR/genericdoc/releases/latest"))
        assertFalse(NetworkGate.isAllowedUpdaterUrl("https://example.org/file.apk"))
        assertFalse(NetworkGate.isAllowedUpdaterUrl("https://api.github.com.evil.org/file.apk"))

        var threwHttp = false
        try {
            NetworkGate.openConnection(URL("http://github.com/EduDominguezR/genericdoc"))
        } catch (_: BlockedUpdaterUrlException) {
            threwHttp = true
        }
        assertTrue(threwHttp)

        var threwHost = false
        try {
            NetworkGate.openConnection(URL("https://example.org/enhance"))
        } catch (_: BlockedUpdaterUrlException) {
            threwHost = true
        }
        assertTrue(threwHost)
    }

    @Test
    fun `source scan ensures no legacy AppOperationMode or online enhance symbols remain`() {
        val mainDir = resolveMainSourceDir()
        val forbidden = listOf(
            "AppOperationMode",
            "AppModePolicy",
            "OnlineServices",
            "HttpOnlineServices",
            "FirstLaunchModeDialog",
            "enhanceActivePageOnline",
            "shouldRunAutoCheck",
            "AUTO_CHECK_INTERVAL_MS"
        ).map { it to Regex("""\b$it\b""") }
        val violations = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                forbidden.forEach { (symbol, regex) ->
                    if (regex.containsMatchIn(text)) {
                        violations.add("${file.name}: contains removed symbol $symbol")
                    }
                }
            }
        assertTrue(
            "Legacy mode/online symbols found in main:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }
}

