package com.genericdoc.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query(
        """
        SELECT d.id AS id,
               d.title AS title,
               d.updatedAt AS updatedAt,
               d.pageCount AS pageCount,
               d.thumbnailPath AS thumbnailPath,
               d.exportFormat AS exportFormat,
               NULL AS ocrSnippetSource
        FROM documents d
        ORDER BY d.updatedAt DESC
        """
    )
    fun observeDocumentSummaries(): Flow<List<DocumentListItem>>

    @Query(
        """
        SELECT d.id AS id,
               d.title AS title,
               d.updatedAt AS updatedAt,
               d.pageCount AS pageCount,
               d.thumbnailPath AS thumbnailPath,
               d.exportFormat AS exportFormat,
               d.ocrFullText AS ocrSnippetSource
        FROM documents d
        WHERE d.normalizedTitle LIKE '%' || :escapedNormalizedQuery || '%' ESCAPE '\'
           OR d.normalizedOcrText LIKE '%' || :escapedNormalizedQuery || '%' ESCAPE '\'
           OR EXISTS (
               SELECT 1 FROM pages p
               WHERE p.documentId = d.id
                 AND p.normalizedOcrText LIKE '%' || :escapedNormalizedQuery || '%' ESCAPE '\'
           )
        ORDER BY d.updatedAt DESC
        LIMIT :limit
        """
    )
    fun searchDocumentSummaries(escapedNormalizedQuery: String, limit: Int): Flow<List<DocumentListItem>>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getDocumentWithPages(id: Long): DocumentWithPages?

    @Transaction
    @Query("SELECT * FROM documents WHERE id IN (:ids)")
    suspend fun getDocumentsWithPagesByIds(ids: List<Long>): List<DocumentWithPages>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>)

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    suspend fun deletePagesByDocumentId(documentId: Long)

    @Transaction
    suspend fun replaceDocumentAndPages(document: DocumentEntity, pages: List<PageEntity>) {
        updateDocument(document)
        deletePagesByDocumentId(document.id)
        insertPages(pages)
    }

    @Query("UPDATE documents SET title = :newTitle, normalizedTitle = :normalizedTitle, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateTitle(id: Long, newTitle: String, normalizedTitle: String, updatedAt: Long)

    @Query(
        "UPDATE documents SET pageCount = :pageCount, thumbnailPath = :thumbnailPath, sourceFilePath = :sourceFilePath, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updatePdfMetadata(
        id: Long,
        pageCount: Int,
        thumbnailPath: String,
        sourceFilePath: String,
        updatedAt: Long
    )

    @Query("DELETE FROM documents WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}
