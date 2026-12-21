package com.genericdoc.app.pdftools

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import com.genericdoc.app.R
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.SignatureStroke

enum class PdfToolType(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val isMultiFile: Boolean = false
) {
    PDF_TO_IMAGES(
        R.string.pdf_tool_pdf_to_images_title,
        R.string.pdf_tool_pdf_to_images_sub
    ),
    PDF_TO_LONG_IMAGE(
        R.string.pdf_tool_pdf_to_long_title,
        R.string.pdf_tool_pdf_to_long_sub
    ),
    MERGE_PDFS(
        R.string.pdf_tool_merge_title,
        R.string.pdf_tool_merge_sub,
        isMultiFile = true
    ),
    EXTRACT_PAGES(
        R.string.pdf_tool_extract_title,
        R.string.pdf_tool_extract_sub
    ),
    REORDER_PAGES(
        R.string.pdf_tool_reorder_title,
        R.string.pdf_tool_reorder_sub
    ),
    COMPRESS_PDF(
        R.string.pdf_tool_compress_title,
        R.string.pdf_tool_compress_sub
    ),
    PROTECT_PASSWORD(
        R.string.pdf_tool_protect_title,
        R.string.pdf_tool_protect_sub
    ),
    SIGN_PDF(
        R.string.pdf_tool_sign_title,
        R.string.pdf_tool_sign_sub
    ),
    WATERMARK_PDF(
        R.string.pdf_tool_watermark_title,
        R.string.pdf_tool_watermark_sub
    ),
    TO_WORD_DOCX(
        R.string.pdf_tool_docx_title,
        R.string.pdf_tool_docx_sub
    ),
    TO_PPTX(
        R.string.pdf_tool_pptx_title,
        R.string.pdf_tool_pptx_sub
    ),
    TO_EXCEL_XLSX(
        R.string.pdf_tool_xlsx_title,
        R.string.pdf_tool_xlsx_sub
    )
}

enum class ToolImageFormat(
    @StringRes val labelRes: Int,
    val extension: String,
    val mimeType: String
) {
    PNG(R.string.tool_img_png, "png", "image/png"),
    JPEG(R.string.tool_img_jpeg, "jpg", "image/jpeg")
}

enum class ToolImageDpi(
    val dpi: Int,
    @StringRes val labelRes: Int
) {
    DPI_150(150, R.string.tool_dpi_150),
    DPI_220(220, R.string.tool_dpi_220),
    DPI_300(300, R.string.tool_dpi_300)
}

enum class WatermarkPosition(@StringRes val labelRes: Int) {
    CENTER(R.string.watermark_pos_center),
    TOP_LEFT(R.string.watermark_pos_tl),
    TOP_RIGHT(R.string.watermark_pos_tr),
    BOTTOM_LEFT(R.string.watermark_pos_bl),
    BOTTOM_RIGHT(R.string.watermark_pos_br)
}

data class LoadedPdfInfo(
    val uri: Uri,
    val displayName: String,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val thumbnails: List<Bitmap>
)

data class GeneratedOutputFile(
    val fileName: String,
    val mimeType: String,
    val displayPath: String = "",
    val shareUri: Uri? = null,
    val sizeBytes: Long = 0L
)

data class PdfToolExecutionSummary(
    val tool: PdfToolType,
    val outputs: List<GeneratedOutputFile>,
    val message: String,
    val beforeSizeBytes: Long? = null,
    val afterSizeBytes: Long? = null,
    val savedToLibrary: Boolean = false,
    val isBasicOfficeNotice: Boolean = false
)

data class PdfToolsUiState(
    val selectedTool: PdfToolType? = null,
    val openedDirectlyToTool: Boolean = false,
    val primaryPdf: LoadedPdfInfo? = null,
    val mergePdfs: List<LoadedPdfInfo> = emptyList(),
    val isLoadingInput: Boolean = false,
    val isProcessing: Boolean = false,
    val progressMessage: String = "",
    val errorMessage: String? = null,
    val errorDetails: String? = null,
    val result: PdfToolExecutionSummary? = null,
    // Options per tool
    val imageFormat: ToolImageFormat = ToolImageFormat.JPEG,
    val imageDpi: ToolImageDpi = ToolImageDpi.DPI_220,
    val selectedPages: Set<Int> = emptySet(),
    val pageRangeInput: String = "",
    val reorderedIndices: List<Int> = emptyList(),
    val compression: PdfCompression = PdfCompression.BALANCED,
    val password: String = "",
    val passwordConfirm: String = "",
    val signatureStrokes: List<SignatureStroke> = emptyList(),
    val signaturePageIndex: Int = 0,
    val signatureCenterX: Float = 0.72f,
    val signatureCenterY: Float = 0.80f,
    val signatureWidthFraction: Float = 0.28f,
    val watermarkText: String = "COPIA",
    val watermarkUseSignature: Boolean = false,
    val watermarkPosition: WatermarkPosition = WatermarkPosition.CENTER,
    val watermarkOpacity: Float = 0.30f,
    val watermarkAllPages: Boolean = true
)

internal enum class PdfToolsBackAction {
    CLOSE_LIBRARY_PICKER,
    RETURN_TO_CATALOG,
    POP_BACK
}

internal fun PdfToolsUiState.withSelectedTool(
    tool: PdfToolType?,
    openedDirectly: Boolean = false
): PdfToolsUiState {
    val isDirect = tool != null && openedDirectly
    val shouldClearMergeList = tool == null || isDirect
    return copy(
        selectedTool = tool,
        openedDirectlyToTool = isDirect,
        mergePdfs = if (shouldClearMergeList) emptyList() else mergePdfs,
        errorMessage = null,
        errorDetails = null,
        result = null,
        progressMessage = ""
    )
}

internal fun resolvePdfToolsBackAction(
    showLibraryPicker: Boolean,
    state: PdfToolsUiState
): PdfToolsBackAction = when {
    showLibraryPicker -> PdfToolsBackAction.CLOSE_LIBRARY_PICKER
    state.selectedTool != null && !state.openedDirectlyToTool -> PdfToolsBackAction.RETURN_TO_CATALOG
    else -> PdfToolsBackAction.POP_BACK
}
