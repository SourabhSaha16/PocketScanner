package com.example.pocketscanner.ui.document

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.db.DocumentEntity
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.export.PdfExporter
import com.example.pocketscanner.export.PdfQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class DocumentViewModel(private val c: AppContainer, val docId: String) : ViewModel() {
    private val repo = c.repository

    val document: StateFlow<DocumentEntity?> =
        repo.document(docId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val dbPages = repo.pages(docId)

    /** Order while a drag is in progress. Null when the database order applies. */
    private val dragOrder = MutableStateFlow<List<String>?>(null)

    val pages: StateFlow<List<PageEntity>> =
        combine(dbPages, dragOrder) { db, order ->
            if (order == null) db else {
                val byId = db.associateBy { it.id }
                val ordered = order.mapNotNull { byId[it] }
                if (ordered.size == db.size) ordered else db
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val message = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)

    fun rename(name: String) { viewModelScope.launch { repo.rename(docId, name) } }

    fun move(from: Int, to: Int) {
        val cur = (dragOrder.value ?: pages.value.map { it.id }).toMutableList()
        if (from !in cur.indices || to !in cur.indices) return
        cur.add(to, cur.removeAt(from))
        dragOrder.value = cur
    }

    fun commitOrder() {
        val order = dragOrder.value ?: return
        viewModelScope.launch {
            repo.setOrder(docId, order) // saves immediately
            dragOrder.value = null
        }
    }

    fun rotate(pageId: String) { viewModelScope.launch { repo.rotatePage(pageId) } }
    fun delete(pageId: String) { viewModelScope.launch { repo.deletePage(pageId) } }
    fun duplicate(pageId: String) { viewModelScope.launch { repo.duplicatePage(pageId) } }

    private suspend fun procFiles(): List<File> =
        repo.pagesNow(docId).filter { it.version > 0 }.map { c.store.proc(docId, it.id) }

    private fun docName() = document.value?.name ?: "Scan"

    /** True while some pages are still being rendered. */
    private suspend fun stillProcessing(): Boolean = repo.pagesNow(docId).any { it.version == 0 }

    suspend fun estimate(quality: PdfQuality): Long =
        withContext(Dispatchers.IO) { PdfExporter.estimateBytes(procFiles(), quality) }

    suspend fun jpgBytes(): Long = withContext(Dispatchers.IO) { procFiles().sumOf { it.length() } }

    suspend fun sharePdf(quality: PdfQuality): Intent? = guarded {
        withContext(Dispatchers.IO) {
            val f = c.share.makePdf(docName(), procFiles(), quality)
            c.share.chooserFor(listOf(f), "application/pdf", "Share PDF")
        }
    }

    suspend fun shareJpgs(): Intent? = guarded {
        withContext(Dispatchers.IO) {
            val files = c.share.makeJpgs(docName(), procFiles())
            c.share.chooserFor(files, "image/jpeg", "Share images")
        }
    }

    fun savePdfTo(uri: Uri, quality: PdfQuality) {
        viewModelScope.launch {
            guarded {
                withContext(Dispatchers.IO) {
                    val f = c.share.makePdf(docName(), procFiles(), quality)
                    c.share.copyTo(f, uri)
                }
                message.value = "PDF saved"
            }
        }
    }

    fun saveJpgsToPhotos() {
        viewModelScope.launch {
            guarded {
                val n = withContext(Dispatchers.IO) { c.share.saveToPhotos(docName(), procFiles()) }
                message.value = "Saved $n ${if (n == 1) "image" else "images"} to Photos"
            }
        }
    }

    fun saveJpgsToFolder(tree: Uri) {
        viewModelScope.launch {
            guarded {
                val n = withContext(Dispatchers.IO) { c.share.saveToFolder(tree, docName(), procFiles()) }
                message.value = "Saved $n ${if (n == 1) "image" else "images"}"
            }
        }
    }

    private suspend fun <T> guarded(block: suspend () -> T): T? {
        if (stillProcessing()) { message.value = "Still processing pages. Try again in a moment."; return null }
        busy.value = true
        return try {
            block()
        } catch (e: IOException) {
            message.value = "Not enough space"
            null
        } catch (e: Exception) {
            message.value = "Export failed"
            null
        } finally {
            busy.value = false
        }
    }
}
