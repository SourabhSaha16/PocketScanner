package com.example.pocketscanner.data

import android.graphics.Bitmap
import android.net.Uri
import com.example.pocketscanner.data.db.DocumentEntity
import com.example.pocketscanner.data.db.DocumentSummary
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.data.db.ScanDao
import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.scan.Quad
import com.example.pocketscanner.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class AddedPage(val pageId: String)

/** Single source of truth for documents and pages: database rows, files and background rendering. */
class ScanRepository(
    private val dao: ScanDao,
    val store: PageStore,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    val documents: Flow<List<DocumentSummary>> = dao.observeDocuments()
    val draft: Flow<DocumentEntity?> = dao.observeDraft()

    fun document(id: String): Flow<DocumentEntity?> = dao.observeDocument(id)
    fun pages(docId: String): Flow<List<PageEntity>> = dao.observePages(docId)
    suspend fun pagesNow(docId: String): List<PageEntity> = dao.pages(docId)
    suspend fun page(id: String): PageEntity? = dao.page(id)

    // ---- background rendering -------------------------------------------------------------

    private val queue = Channel<String>(Channel.UNLIMITED)
    private val pendingCounter = AtomicInteger(0)
    private val _pending = MutableStateFlow(0)

    /** Number of pages waiting to be rendered or being rendered right now. */
    val pending: StateFlow<Int> = _pending.asStateFlow()

    /** Last render/write error (for example a full disk), for the UI to surface. */
    private val _errors = MutableStateFlow<String?>(null)
    val errors: StateFlow<String?> = _errors.asStateFlow()
    fun clearError() { _errors.value = null }

    init {
        // A single ProcessingQueue with two workers so batch captures never overload the device.
        repeat(2) {
            scope.launch(Dispatchers.Default) {
                for (pageId in queue) {
                    try {
                        render(pageId)
                    } catch (e: IOException) {
                        _errors.value = "Not enough space"
                    } catch (e: Exception) {
                        _errors.value = "Could not process a page"
                    } finally {
                        _pending.value = pendingCounter.decrementAndGet()
                    }
                }
            }
        }
    }

    private fun enqueue(pageId: String) {
        _pending.value = pendingCounter.incrementAndGet()
        queue.trySend(pageId)
    }

    /** Called at app start: finishes any pages that were captured but never rendered. */
    suspend fun resumeUnrendered() {
        store.clearExports()
        for (d in dao.drafts()) for (p in dao.pages(d.id)) if (p.version == 0) enqueue(p.id)
    }

    private suspend fun render(pageId: String) {
        val page = dao.page(pageId) ?: return
        val orig = store.decodeSampled(store.orig(page.docId, pageId), MAX_STILL_SIDE) ?: return
        var quad = Quad.parse(page.quad)
        if (quad == null) {
            // Corners not found yet (a fresh capture or import): detect them now, in the background.
            quad = PageRenderer.detect(orig) ?: Quad.inset()
            val fresh = dao.page(pageId) ?: return
            val edited = Quad.parse(fresh.quad)
            if (edited == null) dao.updatePage(fresh.copy(quad = quad.serialize())) else quad = edited
        }
        val out = PageRenderer.renderFull(orig, quad, page.rotation, PageFilter.parse(page.filter), page.strength)
        orig.recycle()
        try {
            if (dao.page(pageId) == null) return // deleted while rendering
            store.saveJpeg(out, store.proc(page.docId, pageId), 88)
            val tw = 360
            val th = (out.height * tw.toFloat() / out.width).toInt().coerceAtLeast(1)
            val thumb = Bitmap.createScaledBitmap(out, tw, th, true)
            store.saveJpeg(thumb, store.thumb(page.docId, pageId), 75)
            if (thumb !== out) thumb.recycle()
            val fresh = dao.page(pageId) ?: return
            dao.updatePage(fresh.copy(width = out.width, height = out.height, version = fresh.version + 1))
            dao.touch(page.docId, System.currentTimeMillis())
        } finally {
            out.recycle()
        }
    }

    // ---- documents -------------------------------------------------------------------------

    fun defaultName(): String =
        "Scan " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())

    suspend fun createDocument(draft: Boolean): String {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        dao.insertDocument(DocumentEntity(id, defaultName(), now, now, draft))
        return id
    }

    /** Saves a finished scan session: the draft becomes a normal Library document. */
    suspend fun finalizeDraft(docId: String, name: String? = null) {
        val d = dao.document(docId) ?: return
        dao.updateDocument(d.copy(isDraft = false, name = name ?: d.name, updatedAt = System.currentTimeMillis()))
    }

    suspend fun rename(docId: String, name: String) {
        val n = name.trim()
        if (n.isNotEmpty()) dao.rename(docId, n, System.currentTimeMillis())
    }

    suspend fun deleteDocument(docId: String) = withContext(Dispatchers.IO) {
        dao.deleteDocument(docId)
        store.deleteDoc(docId)
    }

    // ---- pages -----------------------------------------------------------------------------

    /**
     * Stores [bitmap] (already upright, <= 3000 px) as the original of a new page and queues rendering.
     * When [quad] is null the page is detected here, falling back to the frame inset by 4 %.
     */
    suspend fun addPage(docId: String, bitmap: Bitmap, quad: Quad? = null): AddedPage {
        val pageId = UUID.randomUUID().toString()
        withContext(Dispatchers.IO) { store.saveJpeg(bitmap, store.orig(docId, pageId), 92) }
        val found = quad ?: withContext(Dispatchers.Default) { PageRenderer.detect(bitmap) }
        val s = settings.current()
        val page = PageEntity(
            id = pageId, docId = docId, position = dao.nextPosition(docId),
            quad = quad?.serialize().orEmpty(), rotation = 0,
            filter = s.defaultFilter.name, strength = ToneStrength, width = 0, height = 0, version = 0,
        )
        dao.insertPage(page)
        dao.touch(docId, System.currentTimeMillis())
        enqueue(pageId)
        return AddedPage(pageId)
    }

    /** Imports photos picked with the Photo Picker. Returns how many pages were added. */
    suspend fun importUris(docId: String, uris: List<Uri>): Int {
        var n = 0
        for (uri in uris) {
            val bmp = withContext(Dispatchers.IO) { store.decodeUri(uri, MAX_STILL_SIDE) } ?: continue
            addPage(docId, bmp)
            bmp.recycle()
            n++
        }
        return n
    }

    /** Non-destructive edit: stores new parameters and re-renders from the untouched original. */
    suspend fun updatePageEdit(
        pageId: String, quad: Quad? = null, rotation: Int? = null, filter: PageFilter? = null, strength: Int? = null,
    ) {
        val p = dao.page(pageId) ?: return
        dao.updatePage(
            p.copy(
                quad = quad?.serialize() ?: p.quad,
                rotation = rotation?.let { ((it % 360) + 360) % 360 } ?: p.rotation,
                filter = filter?.name ?: p.filter,
                strength = strength?.coerceIn(0, 100) ?: p.strength,
            )
        )
        if (filter != null) settings.setDefaultFilter(filter)
        dao.touch(p.docId, System.currentTimeMillis())
        enqueue(pageId)
    }

    suspend fun rotatePage(pageId: String) {
        val p = dao.page(pageId) ?: return
        updatePageEdit(pageId, rotation = p.rotation + 90)
    }

    suspend fun applyFilterToAll(docId: String, filter: PageFilter, strength: Int) {
        settings.setDefaultFilter(filter)
        for (p in dao.pages(docId)) {
            if (p.filter == filter.name && p.strength == strength && p.version > 0) continue
            dao.updatePage(p.copy(filter = filter.name, strength = strength))
            enqueue(p.id)
        }
    }

    suspend fun deletePage(pageId: String) = withContext(Dispatchers.IO) {
        val p = dao.page(pageId) ?: return@withContext
        dao.deletePage(pageId)
        store.deletePageFiles(p.docId, pageId)
        compactPositions(p.docId)
        dao.touch(p.docId, System.currentTimeMillis())
    }

    suspend fun duplicatePage(pageId: String) = withContext(Dispatchers.IO) {
        val p = dao.page(pageId) ?: return@withContext
        val newId = UUID.randomUUID().toString()
        fun copy(from: File, to: File) { if (from.exists()) from.copyTo(to, overwrite = true) }
        copy(store.orig(p.docId, pageId), store.orig(p.docId, newId))
        copy(store.proc(p.docId, pageId), store.proc(p.docId, newId))
        copy(store.thumb(p.docId, pageId), store.thumb(p.docId, newId))
        dao.insertPage(p.copy(id = newId, position = p.position + 1))
        val ids = dao.pages(p.docId).filter { it.id != newId }.map { it.id }.toMutableList()
        ids.add(ids.indexOf(pageId) + 1, newId)
        setOrder(p.docId, ids)
    }

    suspend fun setOrder(docId: String, orderedIds: List<String>) {
        orderedIds.forEachIndexed { i, id -> dao.setPosition(id, i) }
        dao.touch(docId, System.currentTimeMillis())
    }

    private suspend fun compactPositions(docId: String) {
        dao.pages(docId).forEachIndexed { i, p -> if (p.position != i) dao.setPosition(p.id, i) }
    }

    companion object {
        const val MAX_STILL_SIDE = 3000
        private const val ToneStrength = 50
    }
}
