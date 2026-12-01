package com.example.pocketscanner.ui.library

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.db.DocumentEntity
import com.example.pocketscanner.data.db.DocumentSummary
import com.example.pocketscanner.export.PdfQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository

    val query = MutableStateFlow("")
    val selected = MutableStateFlow<Set<String>>(emptySet())
    val busy = MutableStateFlow(false)

    /** Documents waiting for the Undo snackbar to expire; hidden from the grid but not yet deleted. */
    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    val documents: StateFlow<List<DocumentSummary>> =
        combine(repo.documents, query, hidden) { list, q, h ->
            list.filter { it.id !in h && (q.isBlank() || it.name.contains(q.trim(), ignoreCase = true)) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val draft: StateFlow<DocumentEntity?> =
        repo.draft.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleSelect(id: String) {
        selected.value = if (id in selected.value) selected.value - id else selected.value + id
    }

    fun clearSelection() { selected.value = emptySet() }

    fun hide(ids: Set<String>) { hidden.value = hidden.value + ids; clearSelection() }
    fun unhide(ids: Set<String>) { hidden.value = hidden.value - ids }
    fun commitDelete(ids: Set<String>) {
        viewModelScope.launch {
            ids.forEach { repo.deleteDocument(it) }
            hidden.value = hidden.value - ids
        }
    }

    fun rename(id: String, name: String) { viewModelScope.launch { repo.rename(id, name) } }

    fun discardDraft() {
        val d = draft.value ?: return
        viewModelScope.launch { repo.deleteDocument(d.id) }
    }

    /** Creates a draft document from picked photos. Returns its id, or null if nothing could be imported. */
    suspend fun import(uris: List<Uri>): String? {
        busy.value = true
        try {
            // Anything left over from an abandoned session is replaced by this one.
            c.session.reset()
            val docId = repo.createDocument(draft = true)
            val before = repo.pagesNow(docId).size
            repo.importUris(docId, uris)
            val pages = repo.pagesNow(docId)
            pages.drop(before).forEach { c.session.added(it.id) }
            if (pages.isEmpty()) { repo.deleteDocument(docId); return null }
            return docId
        } finally {
            busy.value = false
        }
    }

    /** Builds one standard-quality PDF per selected document and returns a share chooser. */
    suspend fun shareIntent(ids: Set<String>): Intent? {
        busy.value = true
        try {
            return withContext(Dispatchers.IO) {
                val files = ids.mapNotNull { id ->
                    val doc = documents.value.firstOrNull { it.id == id } ?: return@mapNotNull null
                    val pages = repo.pagesNow(id).filter { it.version > 0 }
                        .map { c.store.proc(id, it.id) }
                    if (pages.isEmpty()) null else c.share.makePdf(doc.name, pages, PdfQuality.STANDARD)
                }
                if (files.isEmpty()) null else c.share.chooserFor(files, "application/pdf", "Share")
            }
        } finally {
            busy.value = false
        }
    }
}
