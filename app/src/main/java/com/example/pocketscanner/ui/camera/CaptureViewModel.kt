package com.example.pocketscanner.ui.camera

import android.net.Uri
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.PageRenderer
import com.example.pocketscanner.data.ScanRepository
import com.example.pocketscanner.scan.Geometry
import com.example.pocketscanner.scan.Pt
import com.example.pocketscanner.scan.Quad
import com.example.pocketscanner.scan.QuadDetector
import com.example.pocketscanner.scan.QuadTracker
import com.example.pocketscanner.scan.TrackerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Live capture: runs detection on camera frames, smooths and tracks the outline, decides when to
 * auto-capture, and turns stills into pages (design doc 3.2, 4.1-4.3).
 */
class CaptureViewModel(
    private val c: AppContainer,
    initialDocId: String?,
    fromReview: Boolean,
) : ViewModel() {

    private val repo: ScanRepository = c.repository
    private var docId: String? = initialDocId

    private val tracker = QuadTracker()
    private val _tracking = MutableStateFlow(TrackerState())
    val tracking: StateFlow<TrackerState> = _tracking.asStateFlow()

    /** Width / height of the upright analysis frame, for mapping the outline onto the preview. */
    private val _frameAspect = MutableStateFlow(3f / 4f)
    val frameAspect: StateFlow<Float> = _frameAspect.asStateFlow()

    val autoCapture = MutableStateFlow(true)
    val torch = MutableStateFlow(false)
    val capturedCount = MutableStateFlow(0)
    val lastThumb = MutableStateFlow<ImageBitmap?>(null)
    val flashTick = MutableStateFlow(0)
    val hint = MutableStateFlow<String?>(null)
    val message = MutableStateFlow<String?>(null)
    val importing = MutableStateFlow(false)

    @Volatile var imageCapture: ImageCapture? = null
    @Volatile private var lastLiveQuad: Quad? = null
    private val capturing = AtomicBoolean(false)
    val analysisExecutor = Executors.newSingleThreadExecutor()
    private val captureExecutor = Executors.newSingleThreadExecutor()

    // Analysis scratch state (touched only on the analysis thread).
    private var grayMat: Mat? = null
    private var bytes = ByteArray(0)
    private var frameIndex = 0
    private var sharpness = 0.0
    private var skipNext = false
    private var noPageSinceNanos = -1L
    private var darkSinceNanos = -1L

    init {
        if (!fromReview) c.session.reset()
        viewModelScope.launch { autoCapture.value = c.settings.current().autoCapture }
    }

    fun toggleAuto() {
        val v = !autoCapture.value
        autoCapture.value = v
        viewModelScope.launch { c.settings.setAutoCapture(v) }
    }

    fun toggleTorch() { torch.update { !it } }

    fun currentDocId(): String? = docId

    private suspend fun ensureDoc(): String =
        docId ?: repo.createDocument(draft = true).also { docId = it }

    // ---- live analysis ---------------------------------------------------------------------

    val analyzer = ImageAnalysis.Analyzer { image -> analyze(image) }

    private fun analyze(image: ImageProxy) {
        try {
            if (capturing.get()) return
            if (skipNext) { skipNext = false; return }
            val t0 = SystemClock.elapsedRealtimeNanos()
            val w = image.width
            val h = image.height
            val plane = image.planes[0]
            val buf = plane.buffer
            val rowStride = plane.rowStride
            if (bytes.size != w * h) bytes = ByteArray(w * h)
            if (rowStride == w) {
                buf.rewind(); buf.get(bytes, 0, w * h)
            } else {
                for (r in 0 until h) { buf.position(r * rowStride); buf.get(bytes, r * w, w) }
            }
            var gray = grayMat
            if (gray == null || gray.cols() != w || gray.rows() != h) {
                gray?.release()
                gray = Mat(h, w, CvType.CV_8UC1)
                grayMat = gray
            }
            gray.put(0, 0, bytes)

            val rotation = image.imageInfo.rotationDegrees
            _frameAspect.value = if (rotation % 180 == 0) w.toFloat() / h else h.toFloat() / w

            val detected = QuadDetector.detectQuad(gray)?.let { q ->
                Geometry.orderCorners(q.points.map { Geometry.rotateNormalized(it, rotation) })
            }
            if (frameIndex++ % 3 == 0) {
                val s = QuadDetector.sharpness(gray)
                sharpness = if (sharpness == 0.0) s else 0.6 * sharpness + 0.4 * s
            }
            val meanLuma = Core.mean(gray).`val`[0]

            val state = synchronized(tracker) {
                tracker.update(detected, t0, sharpEnough = sharpness > SHARPNESS_MIN, autoCapture = autoCapture.value)
            }
            lastLiveQuad = state.quad
            _tracking.value = state
            updateHints(detected != null, meanLuma, t0)

            if (state.readyToCapture) capture()

            // Budget: if this frame took longer than 25 ms, skip the next one.
            if ((SystemClock.elapsedRealtimeNanos() - t0) > 25_000_000L) skipNext = true
        } catch (_: Exception) {
            // A bad frame must never crash the camera; just drop it.
        } finally {
            image.close()
        }
    }

    private fun updateHints(found: Boolean, meanLuma: Double, now: Long) {
        if (found) noPageSinceNanos = -1L else if (noPageSinceNanos < 0) noPageSinceNanos = now
        if (meanLuma < LOW_LIGHT_LUMA) { if (darkSinceNanos < 0) darkSinceNanos = now } else darkSinceNanos = -1L
        hint.value = when {
            darkSinceNanos >= 0 && (now - darkSinceNanos) > 2_000_000_000L && !torch.value ->
                "Low light. Try the torch."
            noPageSinceNanos >= 0 && (now - noPageSinceNanos) > 3_000_000_000L ->
                "Place the document on a darker surface"
            else -> null
        }
    }

    // ---- capture ---------------------------------------------------------------------------

    /** Takes a full-resolution photo and turns it into a page. Safe to call from any thread. */
    fun capture() {
        val ic = imageCapture ?: return
        if (!capturing.compareAndSet(false, true)) return
        val liveQuad = lastLiveQuad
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
                if (!ok) {
                    message.value = "Capture failed. Try again."
                    synchronized(tracker) { tracker.markFailed(SystemClock.elapsedRealtimeNanos()) }
                    return@launch
                }
                withContext(Dispatchers.Default) {
                    val bmp = c.store.decodeSampled(file, ScanRepository.MAX_STILL_SIDE, applyExif = true)
                        ?: throw IOException("decode failed")
                    // Re-detect on the still: it has a different field of view than the preview.
                    val quad = PageRenderer.detect(bmp) ?: liveQuad ?: Quad.inset()
                    val added = repo.addPage(doc, bmp, quad)
                    c.session.added(added.pageId)
                    val tw = 160
                    val th = (bmp.height * tw.toFloat() / bmp.width).toInt().coerceAtLeast(1)
                    val thumb = android.graphics.Bitmap.createScaledBitmap(bmp, tw, th, true)
                    lastThumb.value = thumb.asImageBitmap()
                    bmp.recycle()
                }
                capturedCount.update { it + 1 }
                synchronized(tracker) { tracker.markCaptured(SystemClock.elapsedRealtimeNanos()) }
            } catch (e: IOException) {
                android.util.Log.e("PocketScanner", "capture failed", e)
                message.value = if (e.message?.contains("ENOSPC") == true || e.message?.contains("space") == true) {
                    "Not enough space"
                } else {
                    "Couldn't save the photo. Try again."
                }
                synchronized(tracker) { tracker.markFailed(SystemClock.elapsedRealtimeNanos()) }
            } catch (e: Exception) {
                android.util.Log.e("PocketScanner", "capture failed", e)
                message.value = "Capture failed. Try again."
                synchronized(tracker) { tracker.markFailed(SystemClock.elapsedRealtimeNanos()) }
            } finally {
                tmp?.delete()
                capturing.set(false)
            }
        }
    }

    /** Import path from the camera's "no permission" screen. Returns the document id, or null. */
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
        analysisExecutor.shutdown()
        captureExecutor.shutdown()
        grayMat?.release()
        grayMat = null
    }

    companion object {
        private const val SHARPNESS_MIN = 15.0
        private const val LOW_LIGHT_LUMA = 55.0
    }
}
