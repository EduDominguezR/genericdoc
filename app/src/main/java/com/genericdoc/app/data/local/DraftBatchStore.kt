package com.genericdoc.app.data.local

import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke
import java.io.File

data class DraftPageSnapshot(
    val id: Long,
    val originalPath: String,
    val warpedPath: String?,
    val filteredPath: String?,
    val quad: DocumentQuad,
    val rotationDegrees: Int,
    val brightnessOffset: Float,
    val contrastScale: Float,
    val filterPreset: FilterPreset,
    val signatureStrokes: List<SignatureStroke>,
    val watermarkText: String,
    val filterIntensity: Int = 100,
    val flipHorizontal: Boolean = false,
    val sharpness: Float = 0f,
    val deskewAngleDegrees: Double = 0.0,
    val isCutOff: Boolean = false
)

data class DraftBatchSnapshot(
    val pages: List<DraftPageSnapshot>,
    val activePageIndex: Int,
    val updatedAt: Long
)

/**
 * Pure-Kotlin persistence for active scanned page batches under filesDir/drafts.
 * Survives process death without holding bitmaps or requiring Android JSON mocks in unit tests.
 */
class DraftBatchStore(
    private val filesDir: File,
    private val cacheDir: File
) {
    private val draftsDir: File
        get() = File(filesDir, "drafts").apply { if (!exists()) mkdirs() }

    private val manifestFile: File
        get() = File(draftsDir, "draft_batch.v1")

    fun draftFolder(): File = draftsDir

    fun saveDraft(snapshot: DraftBatchSnapshot) {
        if (snapshot.pages.isEmpty()) {
            clearDraft(deleteFiles = false)
            return
        }
        val sb = StringBuilder()
        sb.append("V1|")
        sb.append(snapshot.activePageIndex).append('|')
        sb.append(snapshot.updatedAt).append('|')
        sb.append(snapshot.pages.size).append('\n')

        snapshot.pages.forEach { p ->
            sb.append(p.id).append('\t')
            sb.append(encodeString(p.originalPath)).append('\t')
            sb.append(encodeString(p.warpedPath.orEmpty())).append('\t')
            sb.append(encodeString(p.filteredPath.orEmpty())).append('\t')
            sb.append(encodeQuad(p.quad)).append('\t')
            sb.append(p.rotationDegrees).append('\t')
            sb.append(p.brightnessOffset).append('\t')
            sb.append(p.contrastScale).append('\t')
            sb.append(p.filterPreset.name).append('\t')
            sb.append(encodeStrokes(p.signatureStrokes)).append('\t')
            sb.append(encodeString(p.watermarkText)).append('\t')
            sb.append(p.filterIntensity.coerceIn(0, 100)).append('\t')
            sb.append(if (p.flipHorizontal) "1" else "0").append('\t')
            sb.append(p.sharpness.coerceIn(0f, 1f)).append('\t')
            sb.append(p.deskewAngleDegrees).append('\t')
            sb.append(if (p.isCutOff) "1" else "0").append('\n')
        }

        val tmp = File(draftsDir, "draft_batch.tmp")
        tmp.writeText(sb.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(manifestFile)) {
            manifestFile.writeText(sb.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun loadDraft(): DraftBatchSnapshot? {
        if (!manifestFile.exists()) return null
        return runCatching {
            val lines = manifestFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            if (lines.isEmpty()) return null
            val header = lines.first().split('|')
            if (header.size < 4 || header[0] != "V1") return null
            val activeIdx = header[1].toIntOrNull() ?: 0
            val updatedAt = header[2].toLongOrNull() ?: 0L

            val pages = lines.drop(1).mapNotNull { line ->
                val cols = line.split('\t')
                if (cols.size < 11) return@mapNotNull null
                val originalPath = decodeString(cols[1])
                if (originalPath.isBlank() || !File(originalPath).exists()) return@mapNotNull null
                val warpedPath = decodeString(cols[2]).takeIf { it.isNotBlank() && File(it).exists() }
                val filteredPath = decodeString(cols[3]).takeIf { it.isNotBlank() && File(it).exists() }

                DraftPageSnapshot(
                    id = cols[0].toLongOrNull() ?: return@mapNotNull null,
                    originalPath = originalPath,
                    warpedPath = warpedPath,
                    filteredPath = filteredPath,
                    quad = decodeQuad(cols[4]) ?: DocumentQuad.defaultInset(),
                    rotationDegrees = cols[5].toIntOrNull() ?: 0,
                    brightnessOffset = cols[6].toFloatOrNull() ?: 0f,
                    contrastScale = cols[7].toFloatOrNull() ?: 1f,
                    filterPreset = FilterPreset.fromName(cols[8]),
                    signatureStrokes = decodeStrokes(cols[9]),
                    watermarkText = decodeString(cols[10]),
                    filterIntensity = cols.getOrNull(11)?.toIntOrNull()?.coerceIn(0, 100) ?: 100,
                    flipHorizontal = cols.getOrNull(12) == "1",
                    sharpness = cols.getOrNull(13)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f,
                    deskewAngleDegrees = cols.getOrNull(14)?.toDoubleOrNull() ?: 0.0,
                    isCutOff = cols.getOrNull(15) == "1"
                )
            }

            if (pages.isEmpty()) {
                clearDraft(deleteFiles = false)
                null
            } else {
                DraftBatchSnapshot(
                    pages = pages,
                    activePageIndex = activeIdx.coerceIn(0, pages.lastIndex),
                    updatedAt = updatedAt
                )
            }
        }.getOrNull()
    }

    fun clearDraft(deleteFiles: Boolean = true) {
        runCatching { manifestFile.delete() }
        if (deleteFiles) {
            runCatching {
                draftsDir.listFiles()?.forEach { f ->
                    if (f.name != "draft_batch.v1") {
                        f.deleteRecursively()
                    }
                }
            }
            runCatching {
                File(cacheDir, "draft_working").deleteRecursively()
            }
        }
    }

    private fun encodeQuad(q: DocumentQuad): String =
        listOf(q.topLeft, q.topRight, q.bottomRight, q.bottomLeft)
            .joinToString(";") { "${it.x},${it.y}" }

    private fun decodeQuad(raw: String): DocumentQuad? {
        val pts = raw.split(';').mapNotNull { pair ->
            val xy = pair.split(',')
            if (xy.size != 2) null else {
                val x = xy[0].toFloatOrNull()
                val y = xy[1].toFloatOrNull()
                if (x != null && y != null) NormalizedPoint(x, y) else null
            }
        }
        return if (pts.size == 4) DocumentQuad(pts[0], pts[1], pts[2], pts[3]) else null
    }

    private fun encodeStrokes(strokes: List<SignatureStroke>): String =
        strokes.joinToString("|") { s ->
            s.points.joinToString(";") { "${it.x},${it.y}" }
        }

    private fun decodeStrokes(raw: String): List<SignatureStroke> {
        if (raw.isBlank()) return emptyList()
        return raw.split('|').mapNotNull { strokeStr ->
            val pts = strokeStr.split(';').mapNotNull { pair ->
                val xy = pair.split(',')
                if (xy.size != 2) null else {
                    val x = xy[0].toFloatOrNull()
                    val y = xy[1].toFloatOrNull()
                    if (x != null && y != null) NormalizedPoint(x, y) else null
                }
            }
            if (pts.size >= 2) SignatureStroke(pts) else null
        }
    }

    private fun encodeString(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '\t' -> sb.append("\\t")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun decodeString(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(raw[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
