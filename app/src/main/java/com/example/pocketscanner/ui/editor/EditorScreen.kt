package com.example.pocketscanner.ui.editor

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.ui.common.rememberContainer
import com.example.pocketscanner.ui.review.filterLabel
import com.example.pocketscanner.ui.theme.LightTableTheme
import com.example.pocketscanner.ui.theme.Palette

@Composable
fun EditorScreen(docId: String, pageId: String, startInCrop: Boolean, onClose: () -> Unit) {
    LightTableTheme {
        val container = rememberContainer()
        val vm: EditorViewModel = viewModel(
            key = "editor-$pageId",
            factory = viewModelFactory { initializer { EditorViewModel(container, docId, pageId, startInCrop) } },
        )
        val s by vm.state.collectAsStateWithLifecycle()
        val context = LocalContext.current

        Column(Modifier.fillMaxSize().background(Palette.Table).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Cancel edits") }
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    EditorMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = s.mode == m,
                            onClick = { vm.setMode(m) },
                            shape = SegmentedButtonDefaults.itemShape(i, EditorMode.entries.size),
                        ) { Text(if (m == EditorMode.CROP) "Crop" else "Enhance") }
                    }
                }
                Button(onClick = { vm.save(onClose) }, enabled = s.loaded) { Text("Save") }
                androidx.compose.foundation.layout.Spacer(Modifier.padding(end = 8.dp))
            }

            Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                when {
                    !s.loaded -> CircularProgressIndicator()
                    s.mode == EditorMode.CROP -> s.original?.let {
                        CropView(it, s.quad, vm::setQuad, Modifier.fillMaxSize())
                    }
                    else -> {
                        val p = s.preview
                        if (p != null) Image(
                            bitmap = p, contentDescription = "Enhanced page preview",
                            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                        ) else CircularProgressIndicator()
                    }
                }
            }

            if (s.mode == EditorMode.CROP) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    OutlinedButton(onClick = {
                        vm.autoDetect { found ->
                            if (!found) Toast.makeText(context, "Couldn't find a page", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("Auto detect") }
                    OutlinedButton(onClick = vm::fullImage) { Text("Full image") }
                    OutlinedButton(onClick = vm::reset) { Text("Reset") }
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PageFilter.entries.forEach { f ->
                            FilterChip(selected = s.filter == f, onClick = { vm.setFilter(f) }, label = { Text(filterLabel(f)) })
                        }
                        OutlinedButton(onClick = vm::rotate) {
                            Icon(Icons.Default.RotateRight, contentDescription = null)
                            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 6.dp))
                            Text("Rotate 90°")
                        }
                    }
                    if (s.filter != PageFilter.ORIGINAL) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (s.filter == PageFilter.BW) "Threshold" else "Enhance", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = s.strength.toFloat(),
                                onValueChange = { vm.setStrength(it.toInt()) },
                                valueRange = 0f..100f,
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                            )
                            Text("${s.strength}", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}
