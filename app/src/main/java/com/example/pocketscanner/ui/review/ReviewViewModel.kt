package com.example.pocketscanner.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.db.DocumentEntity
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.scan.PageFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReviewViewModel(private val c: AppContainer, val docId: String) : ViewModel() {
    private val repo = c.repository

    val pages: StateFlow<List<PageEntity>> =
        repo.pages(docId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val document: StateFlow<DocumentEntity?> =
        repo.document(docId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True while Save is waiting for unfinished pages. */
    val saving = MutableStateFlow(false)

    fun setFilter(pageId: String, filter: PageFilter) {
        viewModelScope.launch { repo.updatePageEdit(pageId, filter = filter) }
    }

    fun applyToAll(filter: PageFilter, strength: Int) {
        viewModelScope.launch { repo.applyFilterToAll(docId, filter, strength) }
    }

    fun rotate(pageId: String) { viewModelScope.launch { repo.rotatePage(pageId) } }

    fun delete(pageId: String) {
        c.session.addedPageIds.remove(pageId)
        viewModelScope.launch { repo.deletePage(pageId) }
    }

    /** Waits for background rendering, then turns the draft into a real document. */
    fun save(onSaved: () -> Unit) {
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            // Saving waits only for unfinished pages.
            repo.pages(docId).first { list -> list.all { it.version > 0 } }
            if (document.value?.isDraft == true || repo.document(docId).first()?.isDraft == true) {
                repo.finalizeDraft(docId)
            }
            c.session.reset()
            saving.value = false
            onSaved()
        }
    }

    /** Throws away this session: the whole draft, or only the pages added to an existing document. */
    fun discard(onDone: () -> Unit) {
        viewModelScope.launch {
            val isDraft = repo.document(docId).first()?.isDraft == true
            if (isDraft) repo.deleteDocument(docId)
            else c.session.addedPageIds.toList().forEach { repo.deletePage(it) }
            c.session.reset()
            onDone()
        }
    }
}
