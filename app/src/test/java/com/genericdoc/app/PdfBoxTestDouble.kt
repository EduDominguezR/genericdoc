package com.genericdoc.app

import android.graphics.Path
import com.tom_roush.fontbox.FontBoxFont
import com.tom_roush.fontbox.ttf.TrueTypeFont
import com.tom_roush.fontbox.util.BoundingBox
import com.tom_roush.pdfbox.pdmodel.font.CIDFontMapping
import com.tom_roush.pdfbox.pdmodel.font.FontMapper
import com.tom_roush.pdfbox.pdmodel.font.FontMappers
import com.tom_roush.pdfbox.pdmodel.font.FontMapping
import com.tom_roush.pdfbox.pdmodel.font.PDCIDSystemInfo
import com.tom_roush.pdfbox.pdmodel.font.PDFontDescriptor

/**
 * Pure-JVM FontMapper test double so PdfBox Standard-14 fonts work in unit tests
 * without parsing TTF GSUB tables that invoke android.util.Log.
 */
object PdfBoxTestDouble {
    @Volatile
    private var installed = false

    private val stubFontBoxFont = object : FontBoxFont {
        override fun getName(): String = "Helvetica"
        override fun getFontBBox(): BoundingBox = BoundingBox(0f, -200f, 1000f, 900f)
        override fun getFontMatrix(): List<Number> = listOf(0.001, 0.0, 0.0, 0.001, 0.0, 0.0)
        override fun getPath(name: String?): Path = throw UnsupportedOperationException("Not needed in text tests")
        override fun getWidth(name: String?): Float = 556f
        override fun hasGlyph(name: String?): Boolean = !name.isNullOrEmpty() && name != ".notdef"
    }

    @Synchronized
    fun install() {
        if (installed) return
        FontMappers.set(object : FontMapper {
            override fun getTrueTypeFont(
                baseFont: String?,
                fontDescriptor: PDFontDescriptor?
            ): FontMapping<TrueTypeFont> = FontMapping(null, false)

            override fun getFontBoxFont(
                baseFont: String?,
                fontDescriptor: PDFontDescriptor?
            ): FontMapping<FontBoxFont> = FontMapping(stubFontBoxFont, false)

            override fun getCIDFont(
                baseFont: String?,
                fontDescriptor: PDFontDescriptor?,
                cidSystemInfo: PDCIDSystemInfo?
            ): CIDFontMapping = CIDFontMapping(null, stubFontBoxFont, false)
        })
        installed = true
    }
}
