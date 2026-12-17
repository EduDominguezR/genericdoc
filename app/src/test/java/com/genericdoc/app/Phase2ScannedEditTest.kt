package com.genericdoc.app

import androidx.room.Transaction
import com.genericdoc.app.data.local.DocumentDao
import com.genericdoc.app.data.local.DocumentEntity
import com.genericdoc.app.data.local.PageEntity
import com.genericdoc.app.ui.scan.ScanBatchOps
import com.genericdoc.app.ui.scan.ScanUiState
import com.genericdoc.app.ui.scan.ScannedPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2ScannedEditTest {

    private fun page(id: Long): ScannedPage = ScannedPage(
        id = id,
        originalPath = "/tmp/page_$id.jpg",
        quad = ScanBatchOps.fullImageQuad()
    )

    @Test
    fun `movePage reorders pages left and right and guards boundaries`() {
        val pages = listOf(page(1L), page(2L), page(3L))

        val (movedRight, rightIdx) = ScanBatchOps.movePage(pages, fromIndex = 0, delta = 1)
        assertEquals(listOf(2L, 1L, 3L), movedRight.map { it.id })
        assertEquals(1, rightIdx)

        val (movedLeft, leftIdx) = ScanBatchOps.movePage(movedRight, fromIndex = 2, delta = -1)
        assertEquals(listOf(2L, 3L, 1L), movedLeft.map { it.id })
        assertEquals(1, leftIdx)

        val (unchangedStart, startIdx) = ScanBatchOps.movePage(pages, fromIndex = 0, delta = -1)
        assertEquals(listOf(1L, 2L, 3L), unchangedStart.map { it.id })
        assertEquals(0, startIdx)

        val (unchangedEnd, endIdx) = ScanBatchOps.movePage(pages, fromIndex = 2, delta = 1)
        assertEquals(listOf(1L, 2L, 3L), unchangedEnd.map { it.id })
        assertEquals(2, endIdx)
    }

    @Test
    fun `deletePage updates active index and refuses deleting last remaining page`() {
        val pages = listOf(page(10L), page(20L), page(30L))

        val afterFirst = ScanBatchOps.deletePage(pages, indexToDelete = 0, currentActiveIndex = 2)
        assertNotNull(afterFirst)
        assertEquals(listOf(20L, 30L), afterFirst!!.first.map { it.id })
        assertEquals(1, afterFirst.second)

        val afterSecond = ScanBatchOps.deletePage(afterFirst.first, indexToDelete = 1, currentActiveIndex = 1)
        assertNotNull(afterSecond)
        assertEquals(listOf(20L), afterSecond!!.first.map { it.id })
        assertEquals(0, afterSecond.second)

        val blockedLast = ScanBatchOps.deletePage(afterSecond.first, indexToDelete = 0, currentActiveIndex = 0)
        assertNull(blockedLast)
    }

    @Test
    fun `fullImageQuad spans exact 0 to 1 bounds`() {
        val q = ScanBatchOps.fullImageQuad()
        assertEquals(0f, q.topLeft.x, 0.0001f)
        assertEquals(0f, q.topLeft.y, 0.0001f)
        assertEquals(1f, q.topRight.x, 0.0001f)
        assertEquals(0f, q.topRight.y, 0.0001f)
        assertEquals(1f, q.bottomRight.x, 0.0001f)
        assertEquals(1f, q.bottomRight.y, 0.0001f)
        assertEquals(0f, q.bottomLeft.x, 0.0001f)
        assertEquals(1f, q.bottomLeft.y, 0.0001f)
    }

    @Test
    fun `DocumentDao replaceDocumentAndPages updates document and replaces pages keeping same id`() {
        val calls = mutableListOf<String>()
        var deletedDocId: Long? = null
        var updatedEntity: DocumentEntity? = null
        var insertedPages: List<PageEntity>? = null

        val fakeDao = object : DocumentDao {
            override fun observeDocumentSummaries() = kotlinx.coroutines.flow.emptyFlow<List<com.genericdoc.app.data.local.DocumentListItem>>()
            override fun searchDocumentSummaries(escapedNormalizedQuery: String, limit: Int) =
                kotlinx.coroutines.flow.emptyFlow<List<com.genericdoc.app.data.local.DocumentListItem>>()
            override suspend fun getDocumentWithPages(id: Long) = null
            override suspend fun getDocumentsWithPagesByIds(ids: List<Long>) = emptyList<com.genericdoc.app.data.local.DocumentWithPages>()
            override suspend fun insertDocument(document: DocumentEntity) = document.id
            override suspend fun insertPages(pages: List<PageEntity>) {
                calls += "insertPages"
                insertedPages = pages
            }
            override suspend fun updateDocument(document: DocumentEntity) {
                calls += "updateDocument"
                updatedEntity = document
            }
            override suspend fun deletePagesByDocumentId(documentId: Long) {
                calls += "deletePagesByDocumentId"
                deletedDocId = documentId
            }
            override suspend fun updateTitle(id: Long, newTitle: String, normalizedTitle: String, updatedAt: Long) = Unit
            override suspend fun updatePdfMetadata(
                id: Long,
                pageCount: Int,
                thumbnailPath: String,
                sourceFilePath: String,
                updatedAt: Long
            ) = Unit
            override suspend fun deleteByIds(ids: List<Long>) = Unit
        }

        val doc = DocumentEntity(
            id = 42L,
            title = "Contrato editado",
            createdAt = 100L,
            updatedAt = 500L,
            exportFormat = "PDF",
            pageSize = "A4",
            exportedPath = "Download/GenericDoc/Contrato.pdf",
            thumbnailPath = "/tmp/thumb.jpg",
            ocrFullText = "Uno\n\nDos",
            sourceFilePath = "/tmp/document.pdf",
            pageCount = 2
        )
        val newPages = listOf(
            PageEntity(documentId = 42L, pageIndex = 0, imagePath = "/tmp/p1.jpg", ocrText = "Uno"),
            PageEntity(documentId = 42L, pageIndex = 1, imagePath = "/tmp/p2.jpg", ocrText = "Dos")
        )

        kotlinx.coroutines.runBlocking {
            fakeDao.replaceDocumentAndPages(doc, newPages)
        }

        assertEquals(listOf("updateDocument", "deletePagesByDocumentId", "insertPages"), calls)
        assertEquals(42L, updatedEntity?.id)
        assertEquals(42L, deletedDocId)
        assertEquals(2, insertedPages?.size)
        assertTrue(insertedPages!!.all { it.documentId == 42L })
    }

    @Test
    fun `start new scan resets batch and flags when editingDocumentId or append mode is active`() {
        val cleanState = ScanUiState()
        assertEquals(
            ScanBatchOps.FreshScanDecision.PROCEED_DIRECTLY,
            ScanBatchOps.evaluateStartNewScan(cleanState)
        )

        val editingClean = ScanUiState(
            pages = listOf(page(1L), page(2L)),
            activePageIndex = 1,
            editingDocumentId = 77L,
            hasUnsavedEditChanges = false
        )
        assertEquals(
            ScanBatchOps.FreshScanDecision.NEEDS_CLEAN_RESET,
            ScanBatchOps.evaluateStartNewScan(editingClean)
        )
        val clearedAfterEdit = ScanBatchOps.clearedBatchState(editingClean, "Doc_20261217_1500")
        assertTrue(clearedAfterEdit.pages.isEmpty())
        assertEquals(0, clearedAfterEdit.activePageIndex)
        assertNull(clearedAfterEdit.editingDocumentId)
        assertFalse(clearedAfterEdit.hasUnsavedEditChanges)
        assertFalse(clearedAfterEdit.isPdfAppendMode)
        assertEquals("Doc_20261217_1500", clearedAfterEdit.save.documentName)

        val editingDirty = editingClean.copy(hasUnsavedEditChanges = true)
        assertEquals(
            ScanBatchOps.FreshScanDecision.CONFIRM_DISCARD_EDITS,
            ScanBatchOps.evaluateStartNewScan(editingDirty)
        )

        val appendActive = ScanUiState(
            pages = listOf(page(3L)),
            activePageIndex = 0,
            isPdfAppendMode = true
        )
        assertEquals(
            ScanBatchOps.FreshScanDecision.NEEDS_CLEAN_RESET,
            ScanBatchOps.evaluateStartNewScan(appendActive)
        )
        val clearedAfterAppend = ScanBatchOps.clearedBatchState(appendActive, "Doc_20261217_1501")
        assertTrue(clearedAfterAppend.pages.isEmpty())
        assertNull(clearedAfterAppend.editingDocumentId)
        assertFalse(clearedAfterAppend.hasUnsavedEditChanges)
        assertFalse(clearedAfterAppend.isPdfAppendMode)
    }
}
