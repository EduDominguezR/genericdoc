package com.genericdoc.app.data.local

import java.text.Normalizer
import java.util.Locale

data class HighlightRange(
    val start: Int,
    val end: Int
)

object SearchNormalizer {
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun normalize(input: String): String {
        if (input.isEmpty()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val noAccents = combiningMarksRegex.replace(decomposed, "")
        return noAccents
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun escapeLike(normalizedQuery: String): String {
        if (normalizedQuery.isEmpty()) return ""
        val sb = StringBuilder(normalizedQuery.length + 8)
        for (ch in normalizedQuery) {
            when (ch) {
                '\\', '%', '_' -> {
                    sb.append('\\')
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Finds case-insensitive, accent-insensitive match ranges inside [originalText]
     * for [rawQuery], preserving original string indices for UI highlighting.
     */
    fun findMatchRanges(originalText: String, rawQuery: String): List<HighlightRange> {
        val normalizedQuery = normalize(rawQuery)
        if (normalizedQuery.isEmpty() || originalText.isEmpty()) return emptyList()

        val normChars = StringBuilder(originalText.length)
        val origStartPerNorm = ArrayList<Int>(originalText.length)
        val origEndPerNorm = ArrayList<Int>(originalText.length)

        var i = 0
        var lastWasSpace = true
        while (i < originalText.length) {
            val codePoint = originalText.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            val slice = originalText.substring(i, i + charCount)
            val decomposed = Normalizer.normalize(slice, Normalizer.Form.NFD)
            val base = combiningMarksRegex.replace(decomposed, "").lowercase(Locale.ROOT)

            if (base.all { it.isWhitespace() }) {
                if (!lastWasSpace && normChars.isNotEmpty()) {
                    normChars.append(' ')
                    origStartPerNorm.add(i)
                    origEndPerNorm.add(i + charCount)
                    lastWasSpace = true
                }
            } else {
                for (ch in base) {
                    normChars.append(ch)
                    origStartPerNorm.add(i)
                    origEndPerNorm.add(i + charCount)
                    lastWasSpace = false
                }
            }
            i += charCount
        }

        val normalizedText = normChars.toString().trimEnd()
        if (normalizedText.isEmpty() || normalizedText.length < normalizedQuery.length) {
            return emptyList()
        }

        val ranges = ArrayList<HighlightRange>()
        var searchFrom = 0
        while (searchFrom <= normalizedText.length - normalizedQuery.length) {
            val matchStart = normalizedText.indexOf(normalizedQuery, startIndex = searchFrom)
            if (matchStart < 0) break
            val matchEndIdx = matchStart + normalizedQuery.length - 1
            if (matchStart < origStartPerNorm.size && matchEndIdx < origEndPerNorm.size) {
                ranges.add(
                    HighlightRange(
                        start = origStartPerNorm[matchStart],
                        end = origEndPerNorm[matchEndIdx]
                    )
                )
            }
            searchFrom = matchStart + normalizedQuery.length
        }
        return ranges
    }
}
