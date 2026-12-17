package com.genericdoc.app.data.local

import androidx.room.Embedded
import androidx.room.Relation

data class DocumentListItem(
    val id: Long,
    val title: String,
    val updatedAt: Long,
    val pageCount: Int,
    val thumbnailPath: String,
    val exportFormat: String,
    val ocrSnippetSource: String? = null
)

data class DocumentWithPages(
    @Embedded val document: DocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId"
    )
    val pages: List<PageEntity>
)
