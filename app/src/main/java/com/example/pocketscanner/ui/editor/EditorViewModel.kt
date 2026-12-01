package com.example.pocketscanner.ui.editor

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.data.PageRenderer
import com.example.pocketscanner.data.PreviewPipeline
import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.scan.Quad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EditorMode { CROP, ENHANCE }

data class EditorState(
    val loaded: Boolean = false,
    val mode: EditorMode = EditorMode.CROP,
    val quad: Quad = Quad.inset(),
    val rotation: Int = 0,
    val filter: PageFilter = PageFilter.MAGIC,
    val strength: Int = 50,
    /** The original photo (screen resolution) shown in Crop mode. */
    val original: ImageBitmap? = null,
    /** The flattened + filtered preview shown in Enhance mode. */
    val preview: ImageBitmap? = null,
)

private data class Params(
    val mode: EditorMode, val quad: Quad, val rotation: Int, val filter: PageFilter, val strength: Int,
)

/** Non-destructive crop + enhance for one page. Edits are saved as parameters and re-rendered from the original. */
class EditorViewModel(
    private val c: AppContainer,
    private val docId: String,
    private val pageId: String,
    startInCrop: Boolean,
) : ViewModel() {

    val state = MutableStateFlow(EditorState(mode = if (startInCrop) EditorMode.CROP else EditorMode.ENHANCE))
    private var initialQuad: Quad = Quad.inset()
    private var originalBitmap: Bitmap? = null
    private var pipeline: PreviewPipeline? = null

    init {
        viewModelScope.launch {
            val page = c.repository.page(pageId) ?: return@launch
            val bmp = withContext(Dispatchers.IO) { c.store.decodeSampled(c.store.orig(docId, pageId), PREVIEW_SIDE) }
                ?: return@launch
            originalBitmap = bmp
            pipeline = PreviewPipeline(bmp)
            initialQuad = Quad.parse(page.quad) ?: Quad.inset()
            state.update {
                it.copy(
                    loaded = true, quad = initialQuad, rotation = page.rotation,
                    filter = PageFilter.parse(page.filter), strength = page.strength,
                    original = bmp.asImageBitmap(),
                )
            }
            // Re-render the preview whenever a parameter that affects it changes.
            state.map { Params(it.mode, it.quad, it.rotation, it.filter, it.strength) }
                .distinctUntilChanged()
                .collectLatest { s ->
                if (s.mode != EditorMode.ENHANCE) return@collectLatest
                val p = pipeline ?: return@collectLatest
                val out = withContext(Dispatchers.Default) {
                    p.prepare(s.quad, s.rotation)
                    p.render(s.filter, s.strength)
                }
                state.update { cur -> if (cur.mode == EditorMode.ENHANCE) cur.copy(preview = out.asImageBitmap()) else cur }
            }
        }
    }

    fun setMode(m: EditorMode) = state.update { it.copy(mode = m) }
    fun setQuad(q: Quad) = state.update { it.copy(quad = q) }
    fun setFilter(f: PageFilter) = state.update { it.copy(filter = f) }
    fun setStrength(v: Int) = state.update { it.copy(strength = v) }
    fun rotate() = state.update { it.copy(rotation = (it.rotation + 90) % 360) }

    fun fullImage() = setQuad(Quad.full())
    fun reset() = setQuad(initialQuad)

    /** Runs corner detection again on the preview image. Returns false when no page is found. */
    fun autoDetect(onResult: (Boolean) -> Unit) {
        val bmp = originalBitmap ?: return
        viewModelScope.launch {
            val q = withContext(Dispatchers.Default) { PageRenderer.detect(bmp) }
            if (q != null) setQuad(q)
            onResult(q != null)
        }
    }

    fun save(onSaved: () -> Unit) {
        val s = state.value
        viewModelScope.launch {
            c.repository.updatePageEdit(pageId, s.quad, s.rotation, s.filter, s.strength)
            onSaved()
        }
    }

    override fun onCleared() {
        pipeline?.release()
        pipeline = null
    }

    companion object {
        private const val PREVIEW_SIDE = 1600
    }
}
