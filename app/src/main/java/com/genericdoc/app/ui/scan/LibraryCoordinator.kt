package com.genericdoc.app.ui.scan

import android.app.Application
import android.util.Log
import com.genericdoc.app.R
import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.data.local.DocumentSharePure
import com.genericdoc.app.data.local.DocumentShareResult
import com.genericdoc.app.data.local.ShareableDocumentFile
import com.genericdoc.app.export.DocumentExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
internal class LibraryCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val documentRepository: DocumentRepository,
    private val uiState: MutableStateFlow<ScanUiState>
) {
    private val searchQueryFlow = MutableStateFlow("")
    private val searchLimitFlow = MutableStateFlow(DocumentRepository.DEFAULT_SEARCH_LIMIT)

    fun observeDocuments() {
        scope.launch {
            combine(searchQueryFlow, searchLimitFlow) { query, limit -> query to limit }
                .flatMapLatest { (query, limit) ->
                    documentRepository.searchListItems(query, limit + 1)
                        .map { docs -> Triple(query, limit, docs) }
                }
                .collect { (query, limit, docs) ->
                    val hasMore = query.isNotBlank() && docs.size > limit
                    val visibleDocs = if (hasMore) docs.take(limit) else docs
                    uiState.update { state ->
                        val validIds = visibleDocs.map { it.id }.toSet()
                        state.copy(
                            library = state.library.copy(
                                documents = visibleDocs,
                                hasMoreSearchResults = hasMore,
                                selectedIds = state.library.selectedIds.intersect(validIds)
                            )
                        )
                    }
                }
        }
    }

    fun updateLibrarySearch(query: String) {
        if (query != searchQueryFlow.value) {
            searchLimitFlow.value = DocumentRepository.DEFAULT_SEARCH_LIMIT
        }
        searchQueryFlow.value = query
        uiState.update { it.copy(library = it.library.copy(searchQuery = query, statusMessage = null)) }
    }

    fun loadMoreLibraryResults() {
        searchLimitFlow.update { it + DocumentRepository.DEFAULT_SEARCH_LIMIT }
    }

    fun toggleSelectDocument(docId: Long) {
        uiState.update { state ->
            val next = state.library.selectedIds.toMutableSet()
            if (next.contains(docId)) next.remove(docId) else next.add(docId)
            state.copy(library = state.library.copy(selectedIds = next))
        }
    }

    fun clearSelection() {
        uiState.update { it.copy(library = it.library.copy(selectedIds = emptySet())) }
    }

    fun clearStatusMessage() {
        uiState.update { it.copy(library = it.library.copy(statusMessage = null)) }
    }

    fun renameLibraryDocument(docId: Long, newTitle: String) {
        scope.launch(Dispatchers.IO) {
            runCatching { documentRepository.renameDocument(docId, newTitle) }
                .onSuccess {
                    uiState.update {
                        it.copy(library = it.library.copy(statusMessage = app.getString(R.string.vm_rename_updated)))
                    }
                }
                .onFailure { Log.e(TAG, "Error renombrando documento", it) }
        }
    }

    fun deleteLibraryDocuments(docs: List<DocumentListItem>) {
        scope.launch(Dispatchers.IO) {
            runCatching { documentRepository.deleteDocumentItems(docs) }
                .onSuccess {
                    uiState.update {
                        it.copy(
                            library = it.library.copy(
                                selectedIds = emptySet(),
                                statusMessage = app.getString(R.string.vm_deleted_count, docs.size)
                            )
                        )
                    }
                }
                .onFailure { Log.e(TAG, "Error eliminando documentos", it) }
        }
    }

    fun shareLibraryDocuments(docs: List<DocumentListItem>) {
        scope.launch(Dispatchers.IO) {
            try {
                val shareables = mutableListOf<ShareableDocumentFile>()
                var legacySkippedCount = 0
                for (doc in docs) {
                    when (val res = documentRepository.buildShareableResultForDocumentItem(doc)) {
                        is DocumentShareResult.Ready -> shareables.add(res.file)
                        DocumentShareResult.LegacyToolPdf -> legacySkippedCount++
                        DocumentShareResult.Missing -> Unit
                    }
                }
                if (shareables.isEmpty()) {
                    if (legacySkippedCount > 0) {
                        uiState.update {
                            it.copy(
                                library = it.library.copy(
                                    statusMessage = app.getString(R.string.library_share_legacy_skipped_only)
                                )
                            )
                        }
                    }
                    return@launch
                }
                if (legacySkippedCount > 0) {
                    uiState.update {
                        it.copy(
                            library = it.library.copy(
                                statusMessage = app.getString(
                                    R.string.library_share_legacy_skipped_partial,
                                    legacySkippedCount
                                )
                            )
                        )
                    }
                }
                val uris = shareables.map { it.uri }
                val mimeType = DocumentSharePure.resolveCombinedMimeType(shareables.map { it.mimeType })
                withContext(Dispatchers.Main) {
                    DocumentExporter.launchShareChooser(
                        context = app,
                        uris = uris,
                        mimeType = mimeType,
                        title = app.getString(R.string.vm_share_docs_chooser)
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error compartiendo documentos", t)
                AppLog.error("repository", "Error compartiendo documentos", t)
                uiState.update {
                    it.copy(library = it.library.copy(statusMessage = app.getString(R.string.vm_share_failed)))
                }
            }
        }
    }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
