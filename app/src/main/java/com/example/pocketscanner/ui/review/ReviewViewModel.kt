package com.example.pocketscanner.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.db.DocumentEntity
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.scan.PageFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.pocketscanner.data.PreviewPipeline
import com.example.pocketscanner.scan.Quad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Corners: the full photo with draggable corners. Result: the flattened page with filters. */
enum class ReviewMode { CORNERS, RESULT }

/** A screen-resolution render shown while the Enhance slider moves, until the full render lands. */
data class LivePreview(val pageId: String, val image: ImageBitmap, val shownUntilVersion: Int)

class ReviewViewModel(private val c: AppContainer, val docId: String) : ViewModel() {
    private val repo = c.repository

    val pages: StateFlow<List<PageEntity>> =
        repo.pages(docId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val document: StateFlow<DocumentEntity?> =
        repo.document(docId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Opens on Corners so the detected outline can be checked on the full photo right after capture. */
    val mode = MutableStateFlow(ReviewMode.CORNERS)
    fun setMode(m: ReviewMode) { mode.value = m }

    /** Saves new corners and queues the page to be flattened again. */
    fun setQuad(pageId: String, quad: Quad) {
        live.value = null
        viewModelScope.launch { repo.updatePageEdit(pageId, quad = quad) }
    }

    /** True while Save is waiting for unfinished pages. */
    val saving = MutableStateFlow(false)

    fun setFilter(pageId: String, filter: PageFilter) {
        live.value = null
        viewModelScope.launch { repo.updatePageEdit(pageId, filter = filter) }
    }

    // ---- Enhance slider ----------------------------------------------------------------------

    val live = MutableStateFlow<LivePreview?>(null)
    private val requests = MutableStateFlow<Pair<PageEntity, Int>?>(null)
    private var pipeline: PreviewPipeline? = null
    private var pipelinePageId: String? = null

    init {
        // StateFlow keeps only the newest slider value, so a slow render never builds a backlog.
        viewModelScope.launch(Dispatchers.Default) {
            requests.filterNotNull().collect { (page, strength) ->
                val p = pipelineFor(page) ?: return@collect
                p.prepare(Quad.parse(page.quad) ?: Quad.inset(), page.rotation)
                val bmp = p.render(PageFilter.parse(page.filter), strength)
                live.value = LivePreview(page.id, bmp.asImageBitmap(), page.version)
            }
        }
    }

    private suspend fun pipelineFor(page: PageEntity): PreviewPipeline? {
        if (pipelinePageId == page.id) pipeline?.let { return it }
        pipeline?.release(); pipeline = null; pipelinePageId = null
        val bmp = withContext(Dispatchers.IO) {
            repo.store.decodeSampled(repo.store.orig(docId, page.id), PREVIEW_SIDE)
        } ?: return null
        return PreviewPipeline(bmp).also { pipeline = it; pipelinePageId = page.id }
    }

    /** Called while dragging: re-renders a screen-size preview only. */
    fun previewStrength(page: PageEntity, strength: Int) { requests.value = page to strength }

    /** Called when the slider is released: saves the value and queues the full-resolution render. */
    fun commitStrength(page: PageEntity, strength: Int) {
        requests.value = page to strength
        viewModelScope.launch { repo.updatePageEdit(page.id, strength = strength) }
    }

    override fun onCleared() {
        pipeline?.release()
    }

    fun applyToAll(filter: PageFilter, strength: Int) {
        viewModelScope.launch { repo.applyFilterToAll(docId, filter, strength) }
    }

    fun rotate(pageId: String) {
        live.value = null
        viewModelScope.launch { repo.rotatePage(pageId) }
    }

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

    private companion object {
        const val PREVIEW_SIDE = 1600
    }
}
