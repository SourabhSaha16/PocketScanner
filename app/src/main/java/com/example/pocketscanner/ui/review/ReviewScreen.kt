package com.example.pocketscanner.ui.review

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.scan.Quad
import com.example.pocketscanner.scan.ToneCurves
import com.example.pocketscanner.ui.common.rememberContainer
import com.example.pocketscanner.ui.common.rememberFileImage
import com.example.pocketscanner.ui.theme.LightTableTheme
import com.example.pocketscanner.ui.theme.Palette

/** Whether detection failed for this page (it still has the default full-frame inset quad). */
private fun PageEntity.needsCrop(): Boolean {
    val q = Quad.parse(quad) ?: return true
    val d = Quad.inset()
    return q.points.zip(d.points).all { (a, b) -> kotlin.math.abs(a.x - b.x) < 1e-6 && kotlin.math.abs(a.y - b.y) < 1e-6 }
}

@Composable
fun ReviewScreen(
    docId: String,
    onAdjust: (pageId: String) -> Unit,
    onRetake: () -> Unit,
    onSaved: () -> Unit,
    onDiscarded: () -> Unit,
) {
    LightTableTheme {
        val container = rememberContainer()
        val vm: ReviewViewModel = viewModel(
            key = "review-$docId",
            factory = viewModelFactory { initializer { ReviewViewModel(container, docId) } },
        )
        val pages by vm.pages.collectAsStateWithLifecycle()
        val saving by vm.saving.collectAsStateWithLifecycle()
        val live by vm.live.collectAsStateWithLifecycle()
        var confirmDiscard by remember { mutableStateOf(false) }
        BackHandler { confirmDiscard = true }

        val pagerState = rememberPagerState(pageCount = { pages.size })
        val current = pages.getOrNull(pagerState.currentPage.coerceAtMost((pages.size - 1).coerceAtLeast(0)))

        Column(Modifier.fillMaxSize().background(Palette.Table).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { confirmDiscard = true }) {
                    Icon(Icons.Default.Close, contentDescription = "Discard scans")
                }
                Text(
                    if (pages.isEmpty()) "Review" else "Page ${pagerState.currentPage + 1} of ${pages.size}",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { vm.save(onSaved) }, enabled = pages.isNotEmpty() && !saving, modifier = Modifier.padding(end = 8.dp)) {
                    if (saving) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        Spacer(Modifier.size(8.dp))
                        Text("Finishing…")
                    } else Text("Save")
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (pages.isEmpty()) {
                    Text("No pages yet", Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    HorizontalPager(state = pagerState, key = { pages[it].id }, modifier = Modifier.fillMaxSize()) { i ->
                        val page = pages[i]
                        val override = live?.takeIf { it.pageId == page.id && page.version <= it.shownUntilVersion }?.image
                        PagePreview(docId, page, container.store::proc, override)
                    }
                }
            }

            if (current != null) {
                if (current.version > 0 && current.needsCrop()) {
                    Text(
                        "Couldn't find the page edges. Adjust the corners.",
                        color = Color(0xFFFFD27A), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PageFilter.entries.forEach { f ->
                        FilterChip(
                            selected = PageFilter.parse(current.filter) == f,
                            onClick = { vm.setFilter(current.id, f) },
                            label = { Text(filterLabel(f)) },
                        )
                    }
                    TextButton(onClick = { vm.applyToAll(PageFilter.parse(current.filter), current.strength) }) {
                        Text("Apply to all")
                    }
                }
                val filter = PageFilter.parse(current.filter)
                if (filter != PageFilter.ORIGINAL) {
                    var value by remember(current.id, current.strength, current.filter) {
                        mutableStateOf(current.strength.toFloat())
                    }
                    val label = if (filter == PageFilter.BW) "Threshold" else "Enhance"
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = value,
                            onValueChange = {
                                value = it
                                vm.previewStrength(current, it.toInt())
                            },
                            onValueChangeFinished = { vm.commitStrength(current, value.toInt()) },
                            valueRange = 0f..100f,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                                .semantics { contentDescription = "$label amount" },
                        )
                        Text("${value.toInt()}", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    ActionButton(Icons.Default.Crop, "Adjust corners") { onAdjust(current.id) }
                    ActionButton(Icons.Default.RotateRight, "Rotate") { vm.rotate(current.id) }
                    ActionButton(Icons.Default.PhotoCamera, "Retake") { vm.delete(current.id); onRetake() }
                    ActionButton(Icons.Default.Delete, "Delete") { vm.delete(current.id) }
                }
            }
        }

        if (confirmDiscard) {
            AlertDialog(
                onDismissRequest = { confirmDiscard = false },
                title = { Text("Discard these scans?") },
                text = { Text("The pages from this session will be deleted.") },
                confirmButton = {
                    Button(onClick = { confirmDiscard = false; vm.discard(onDiscarded) }) { Text("Discard") }
                },
                dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep scanning") } },
            )
        }
    }
}

fun filterLabel(f: PageFilter) = when (f) {
    PageFilter.MAGIC -> "Magic"
    PageFilter.GRAY -> "Gray"
    PageFilter.BW -> "B&W"
    PageFilter.ORIGINAL -> "Original"
}

@Composable
private fun PagePreview(
    docId: String, page: PageEntity, procFile: (String, String) -> java.io.File, override: ImageBitmap?,
) {
    val rendered = rememberFileImage(if (page.version > 0) procFile(docId, page.id) else null, page.version, 1600)
    val img = override ?: rendered
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        if (img != null) {
            Image(
                bitmap = img, contentDescription = "Scanned page ${page.position + 1}",
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
            )
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
