package com.genericdoc.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val exportFormat: String,
    val pageSize: String,
    val exportedPath: String,
    val thumbnailPath: String,
    val ocrFullText: String,
    val normalizedTitle: String = "",
    val normalizedOcrText: String = "",
    val sourceFilePath: String = "",
    val pageCount: Int = 0
)
