package com.genericdoc.app.online

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max

data class UpdateAssetInfo(
    val name: String,
    val downloadUrl: String,
    val digest: String? = null,
    val sizeBytes: Long = 0L
)

data class UpdateReleaseInfo(
    val tagName: String,
    val notes: String,
    val htmlUrl: String,
    val isDraft: Boolean,
    val isPrerelease: Boolean,
    val assets: List<UpdateAssetInfo>
)

sealed interface UpdateCheckOutcome {
    data class UpdateAvailable(
        val release: UpdateReleaseInfo,
        val asset: UpdateAssetInfo?,
        val expectedSha256: String?,
        val compatibleApkAvailable: Boolean
    ) : UpdateCheckOutcome

    data object UpToDate : UpdateCheckOutcome
    data class Failed(val reason: String, val isRateLimited: Boolean = false) : UpdateCheckOutcome
}

sealed interface UpdateDownloadOutcome {
    data class Success(
        val file: File,
        val sha256Hex: String,
        val sizeBytes: Long
    ) : UpdateDownloadOutcome

    data class Failed(
        val reason: String,
        val sha256Mismatch: Boolean = false
    ) : UpdateDownloadOutcome
}

/**
 * Contrato de comprobación y descarga de actualizaciones desde GitHub Releases.
 * Toda petición pasa por [com.genericdoc.app.net.NetworkGate], bloqueándose en Modo Offline.
 */
interface UpdateService {
    val isConnectionActive: Boolean

    suspend fun checkForUpdates(
        currentVersionName: String,
        supportedAbis: List<String>
    ): UpdateCheckOutcome

    suspend fun downloadUpdate(
        asset: UpdateAssetInfo,
        expectedSha256: String?,
        destinationDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): UpdateDownloadOutcome
}

object UpdatePure {
    const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/EduDominguezR/genericdoc/releases/latest"
    const val GITHUB_RELEASES_WEB_URL =
        "https://github.com/EduDominguezR/genericdoc/releases/latest"
    const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L

    val ALLOWED_HOSTS: Set<String> = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com"
    )

    private val HEX_64_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val SHA_LINE_REGEX = Regex("^([a-fA-F0-9]{64})\\s+\\*?(.+)$")

    fun isAllowedHttpsUrl(
        rawUrl: String,
        allowLocalhostHttpForTest: Boolean = false
    ): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it == '\\' }) return false

        val lower = trimmed.lowercase(Locale.ROOT)
        val afterScheme = when {
            lower.startsWith("https://") -> trimmed.substring(8)
            allowLocalhostHttpForTest && lower.startsWith("http://") -> {
                val authority = trimmed.substring(7).substringBefore('/').substringBefore('?').substringBefore('#')
                if (authority.contains('@')) return false
                val host = authority.substringBefore(':').lowercase(Locale.ROOT)
                return (host == "127.0.0.1" || host == "localhost") && isValidOptionalPort(authority)
            }
            else -> return false
        }

        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty() || authority.contains('@')) return false
        if (!isValidOptionalPort(authority)) return false

        val host = authority.substringBefore(':').lowercase(Locale.ROOT)
        return host in ALLOWED_HOSTS
    }

    private fun isValidOptionalPort(authority: String): Boolean {
        if (!authority.contains(':')) return true
        val portStr = authority.substringAfter(':')
        if (portStr.contains(':')) return false
        val port = portStr.toIntOrNull() ?: return false
        return port in 1..65535
    }

    fun parseGitHubReleaseJson(jsonText: String): UpdateReleaseInfo {
        val root = SimpleJsonParser(jsonText).parseObject()
        val tagName = (root["tag_name"] as? String).orEmpty().trim()
        if (tagName.isEmpty()) {
            throw IllegalArgumentException("JSON de lanzamiento sin tag_name.")
        }
        val notes = (root["body"] as? String).orEmpty().trim()
        val htmlUrl = (root["html_url"] as? String).orEmpty().trim()
            .ifBlank { GITHUB_RELEASES_WEB_URL }
        val isDraft = root["draft"] as? Boolean ?: false
        val isPrerelease = root["prerelease"] as? Boolean ?: false

        val rawAssets = (root["assets"] as? List<*>).orEmpty()
        val assets = rawAssets.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val name = (obj["name"] as? String).orEmpty().trim()
            val url = (obj["browser_download_url"] as? String).orEmpty().trim()
            if (name.isEmpty() || url.isEmpty()) return@mapNotNull null
            val digest = (obj["digest"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val size = (obj["size"] as? Number)?.toLong() ?: 0L
            UpdateAssetInfo(
                name = name,
                downloadUrl = url,
                digest = digest,
                sizeBytes = size
            )
        }

        return UpdateReleaseInfo(
            tagName = tagName,
            notes = notes,
            htmlUrl = htmlUrl,
            isDraft = isDraft,
            isPrerelease = isPrerelease,
            assets = assets
        )
    }

    fun normalizeVersionParts(rawVersion: String): List<Int> {
        var clean = rawVersion.trim()
        if (clean.startsWith("v", ignoreCase = true)) {
            clean = clean.substring(1)
        }
        if (clean.endsWith("-online", ignoreCase = true)) {
            clean = clean.dropLast("-online".length)
        }
        val core = clean.substringBefore('-').substringBefore('+').trim()
        if (core.isEmpty()) return emptyList()
        val tokens = core.split('.')
        val parsed = ArrayList<Int>(tokens.size)
        for (token in tokens) {
            val num = token.trim().toIntOrNull() ?: return emptyList()
            if (num < 0) return emptyList()
            parsed.add(num)
        }
        return parsed
    }

    fun compareVersions(remoteTag: String, currentVersionName: String): Int {
        val remote = normalizeVersionParts(remoteTag)
        val current = normalizeVersionParts(currentVersionName)
        if (remote.isEmpty() || current.isEmpty()) return -1
        val maxLen = max(remote.size, current.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }

    fun isRemoteNewer(remoteTag: String, currentVersionName: String): Boolean =
        compareVersions(remoteTag, currentVersionName) > 0

    fun shouldRunAutoCheck(
        nowMs: Long,
        lastCheckAtMs: Long,
        intervalMs: Long = AUTO_CHECK_INTERVAL_MS
    ): Boolean {
        if (lastCheckAtMs <= 0L) return true
        return (nowMs - lastCheckAtMs) >= intervalMs
    }

    fun shouldResumePendingInstall(
        pendingApkPath: String?,
        apkExists: Boolean,
        canInstallPackages: Boolean
    ): Boolean = !pendingApkPath.isNullOrBlank() && apkExists && canInstallPackages

    fun selectCompatibleAsset(
        assets: List<UpdateAssetInfo>,
        supportedAbis: List<String>
    ): UpdateAssetInfo? {
        val appApks = assets.filter { asset ->
            asset.name.startsWith("GenericDoc-") &&
                !asset.name.startsWith("GenericDoc-online-") &&
                asset.name.endsWith(".apk", ignoreCase = true)
        }
        if (appApks.isEmpty()) return null

        for (rawAbi in supportedAbis) {
            val abi = rawAbi.trim()
            if (abi.isEmpty()) continue
            val match = appApks.firstOrNull { asset ->
                asset.name.endsWith("-$abi.apk", ignoreCase = true)
            }
            if (match != null) return match
        }

        return appApks.firstOrNull { asset ->
            asset.name.endsWith("-universal.apk", ignoreCase = true) ||
                asset.name.contains("universal", ignoreCase = true)
        }
    }

    fun findSha256SumsAsset(assets: List<UpdateAssetInfo>): UpdateAssetInfo? =
        assets.firstOrNull { it.name == "SHA256SUMS" }

    fun normalizeSha256Hex(rawDigest: String?): String? {
        val trimmed = rawDigest?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val hexPart = if (trimmed.startsWith("sha256:", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
        if (!HEX_64_REGEX.matches(hexPart)) return null
        return hexPart.lowercase(Locale.ROOT)
    }

    fun parseSha256SumsLine(sha256SumsContent: String, targetFileName: String): String? {
        val targetClean = targetFileName.trim()
        if (targetClean.isEmpty()) return null
        for (rawLine in sha256SumsContent.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val match = SHA_LINE_REGEX.matchEntire(line) ?: continue
            val hash = match.groupValues[1]
            val fileName = match.groupValues[2].trim().removePrefix("./")
            if (fileName == targetClean) {
                return hash.lowercase(Locale.ROOT)
            }
        }
        return null
    }

    fun resolveExpectedSha256(
        asset: UpdateAssetInfo,
        sha256SumsContent: String?
    ): String? {
        normalizeSha256Hex(asset.digest)?.let { return it }
        if (!sha256SumsContent.isNullOrBlank()) {
            return parseSha256SumsLine(sha256SumsContent, asset.name)
        }
        return null
    }

    fun computeSha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return bytesToHex(digest)
    }

    fun computeSha256Hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            md.update(buffer, 0, read)
        }
        return bytesToHex(md.digest())
    }

    fun verifyFileSha256(file: File, expectedHex: String): Boolean {
        val normalizedExpected = normalizeSha256Hex(expectedHex) ?: return false
        if (!file.exists() || !file.isFile) return false
        val actual = file.inputStream().use { computeSha256Hex(it) }
        return actual.equals(normalizedExpected, ignoreCase = true)
    }

    fun sanitizeApkFileName(rawName: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.replace(FILE_NAME_UNSAFE_REGEX, "_").trimStart('.')
        val nonEmpty = cleaned.ifBlank { "GenericDoc-update.apk" }
        return if (nonEmpty.endsWith(".apk", ignoreCase = true)) nonEmpty else "$nonEmpty.apk"
    }

    fun markdownNotesToPlainText(markdown: String): String {
        if (markdown.isBlank()) return ""
        val normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
        val withoutComments = HTML_COMMENT_REGEX.replace(normalized, "")
        val outLines = ArrayList<String>()

        for (rawLine in withoutComments.split('\n')) {
            if (CODE_FENCE_REGEX.matches(rawLine.trim())) continue

            val headingMatch = HEADING_REGEX.matchEntire(rawLine.trim())
            if (headingMatch != null) {
                val headingText = cleanInlineMarkdown(headingMatch.groupValues[1]).trim()
                if (headingText.isNotEmpty()) {
                    if (outLines.isNotEmpty() && outLines.last().isNotEmpty()) {
                        outLines.add("")
                    }
                    outLines.add(headingText)
                }
                continue
            }

            val listMatch = LIST_ITEM_REGEX.matchEntire(rawLine)
            if (listMatch != null) {
                val indent = listMatch.groupValues[1]
                val itemText = cleanInlineMarkdown(listMatch.groupValues[2]).trim()
                outLines.add("$indent• $itemText")
                continue
            }

            val cleaned = cleanInlineMarkdown(rawLine).trimEnd()
            if (cleaned.isEmpty()) {
                if (outLines.isNotEmpty() && outLines.last().isNotEmpty()) {
                    outLines.add("")
                }
            } else {
                outLines.add(cleaned)
            }
        }

        return outLines.joinToString("\n").trim()
    }

    private fun cleanInlineMarkdown(text: String): String {
        var result = HTML_TAG_REGEX.replace(text, "")
        result = MARKDOWN_LINK_REGEX.replace(result) { it.groupValues[1] }
        result = result.replace("`", "")
        result = BOLD_ITALIC_STAR_REGEX.replace(result) { it.groupValues[1] }
        result = BOLD_ITALIC_UNDER_REGEX.replace(result) { it.groupValues[1] }
        result = BOLD_STAR_REGEX.replace(result) { it.groupValues[1] }
        result = BOLD_UNDER_REGEX.replace(result) { it.groupValues[1] }
        result = ITALIC_STAR_REGEX.replace(result) { it.groupValues[1] }
        result = ITALIC_UNDER_REGEX.replace(result) { it.groupValues[1] }
        return result
    }

    private val FILE_NAME_UNSAFE_REGEX = Regex("[^a-zA-Z0-9._-]")
    private val HTML_COMMENT_REGEX = Regex("""<!--[\s\S]*?-->""")
    private val HTML_TAG_REGEX = Regex("""</?[a-zA-Z][a-zA-Z0-9-]*(?:\s+[^<>]*)?/?>""")
    private val CODE_FENCE_REGEX = Regex("""^```.*$""")
    private val HEADING_REGEX = Regex("""^#{1,6}\s+(.*)$""")
    private val LIST_ITEM_REGEX = Regex("""^(\s*)[-*]\s+(.*)$""")
    private val MARKDOWN_LINK_REGEX = Regex("""\[([^\]]+)\]\([^)]+\)""")
    private val BOLD_ITALIC_STAR_REGEX = Regex("""\*\*\*([^*]+)\*\*\*""")
    private val BOLD_ITALIC_UNDER_REGEX = Regex("""(?<![\p{L}\p{N}_])___([^_]+)___(?![\p{L}\p{N}_])""")
    private val BOLD_STAR_REGEX = Regex("""\*\*([^*]+)\*\*""")
    private val BOLD_UNDER_REGEX = Regex("""(?<![\p{L}\p{N}_])__([^_]+)__(?![\p{L}\p{N}_])""")
    private val ITALIC_STAR_REGEX = Regex("""(?<!\*)\*([^*\s](?:[^*]*?[^*\s])?)\*(?!\*)""")
    private val ITALIC_UNDER_REGEX = Regex("""(?<![\p{L}\p{N}_])_([^_\s](?:[^_]*?[^_\s])?)_(?![\p{L}\p{N}_])""")

    private fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4])
            sb.append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX_CHARS = "0123456789abcdef"
}

private class SimpleJsonParser(private val src: String) {
    private var pos: Int = 0

    fun parseObject(): Map<String, Any?> {
        skipWhitespace()
        val obj = readObject()
        skipWhitespace()
        return obj
    }

    private fun readValue(): Any? {
        skipWhitespace()
        if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
        return when (src[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> readLiteral("true", true)
            'f' -> readLiteral("false", false)
            'n' -> readLiteral("null", null)
            else -> readNumber()
        }
    }

    private fun readObject(): Map<String, Any?> {
        expect('{')
        skipWhitespace()
        val map = LinkedHashMap<String, Any?>()
        if (peek('}')) {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue()
            map[key] = value
            skipWhitespace()
            when {
                peek(',') -> pos++
                peek('}') -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Malformed JSON object at $pos")
            }
        }
    }

    private fun readArray(): List<Any?> {
        expect('[')
        skipWhitespace()
        val list = ArrayList<Any?>()
        if (peek(']')) {
            pos++
            return list
        }
        while (true) {
            list.add(readValue())
            skipWhitespace()
            when {
                peek(',') -> pos++
                peek(']') -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Malformed JSON array at $pos")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < src.length) {
            val c = src[pos++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                    val esc = src[pos++]
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > src.length) throw IllegalArgumentException("Bad unicode escape")
                            val code = src.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape \\$esc")
                    }
                }
                else -> sb.append(c)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun readLiteral(expected: String, value: Any?): Any? {
        if (!src.regionMatches(pos, expected, 0, expected.length)) {
            throw IllegalArgumentException("Invalid JSON literal at $pos")
        }
        pos += expected.length
        return value
    }

    private fun readNumber(): Number {
        val start = pos
        while (pos < src.length && src[pos] in "-+0123456789.eE") {
            pos++
        }
        val raw = src.substring(start, pos)
        if (raw.isEmpty()) throw IllegalArgumentException("Invalid JSON number at $pos")
        return if (raw.contains('.') || raw.contains('e', ignoreCase = true)) {
            raw.toDouble()
        } else {
            raw.toLong()
        }
    }

    private fun skipWhitespace() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun peek(expected: Char): Boolean = pos < src.length && src[pos] == expected

    private fun expect(expected: Char) {
        if (pos >= src.length || src[pos] != expected) {
            throw IllegalArgumentException("Expected '$expected' at $pos")
        }
        pos++
    }
}
