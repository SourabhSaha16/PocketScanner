package com.example.pocketscanner.ui.camera

import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.ScanRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Manual capture: each shutter press stores the full-resolution photo as a new page. Page corners
 * are found afterwards, in the background, so the camera stays a plain preview.
 */
class CaptureViewModel(
    private val c: AppContainer,
    initialDocId: String?,
    fromReview: Boolean,
) : ViewModel() {

    private val repo: ScanRepository = c.repository
    private var docId: String? = initialDocId

    val torch = MutableStateFlow(false)
    val capturedCount = MutableStateFlow(0)
    val lastThumb = MutableStateFlow<ImageBitmap?>(null)
    val flashTick = MutableStateFlow(0)
    val message = MutableStateFlow<String?>(null)
    val importing = MutableStateFlow(false)

    @Volatile var imageCapture: ImageCapture? = null
    private val capturing = AtomicBoolean(false)
    private val captureExecutor = Executors.newSingleThreadExecutor()

    init {
        if (!fromReview) c.session.reset()
    }

    fun toggleTorch() { torch.update { !it } }

    fun currentDocId(): String? = docId

    private suspend fun ensureDoc(): String =
        docId ?: repo.createDocument(draft = true).also { docId = it }

    /** Takes a full-resolution photo and stores it as a page. Ignored while another capture is running. */
    fun capture() {
        val ic = imageCapture ?: return
        if (!capturing.compareAndSet(false, true)) return
        flashTick.update { it + 1 }
        viewModelScope.launch {
            var tmp: File? = null
            try {
                val doc = ensureDoc()
                val file = File(c.store.docDir(doc), "capture_${System.nanoTime()}.tmp.jpg").also { tmp = it }
                val ok = suspendCancellableCoroutine { cont ->
                    ic.takePicture(
                        ImageCapture.OutputFileOptions.Builder(file).build(), captureExecutor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) { cont.resume(true) }
                            override fun onError(exception: ImageCaptureException) { cont.resume(false) }
                        },
                    )
                }
                if (!ok) { message.value = "Capture failed. Try again."; return@launch }
                withContext(Dispatchers.Default) {
                    val bmp = c.store.decodeSampled(file, ScanRepository.MAX_STILL_SIDE, applyExif = true)
                        ?: throw IOException("decode failed")
                    // No corner detection here: it runs in the background right after the page is stored.
                    val added = repo.addPage(doc, bmp)
                    c.session.added(added.pageId)
                    val tw = 160
                    val th = (bmp.height * tw.toFloat() / bmp.width).toInt().coerceAtLeast(1)
                    lastThumb.value = Bitmap.createScaledBitmap(bmp, tw, th, true).asImageBitmap()
                    bmp.recycle()
                }
                capturedCount.update { it + 1 }
            } catch (e: IOException) {
                android.util.Log.e("PocketScanner", "capture failed", e)
                message.value = "Couldn't save the photo. Try again."
            } catch (e: Exception) {
                android.util.Log.e("PocketScanner", "capture failed", e)
                message.value = "Capture failed. Try again."
            } finally {
                tmp?.delete()
                capturing.set(false)
            }
        }
    }

    /** Import path from the camera's "no permission" screen. Returns the document id. */
    suspend fun importPhotos(uris: List<Uri>): String? {
        importing.value = true
        try {
            val doc = ensureDoc()
            val before = repo.pagesNow(doc).map { it.id }.toSet()
            repo.importUris(doc, uris)
            repo.pagesNow(doc).filter { it.id !in before }.forEach { c.session.added(it.id) }
            return doc
        } finally {
            importing.value = false
        }
    }

    override fun onCleared() {
        captureExecutor.shutdown()
    }
}
