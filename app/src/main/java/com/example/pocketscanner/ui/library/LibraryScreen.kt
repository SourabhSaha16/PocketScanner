package com.example.pocketscanner.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pocketscanner.R
import com.example.pocketscanner.data.db.DocumentSummary
import com.example.pocketscanner.ui.common.formatDate
import com.example.pocketscanner.ui.common.rememberContainer
import com.example.pocketscanner.ui.common.rememberFileImage
import com.example.pocketscanner.ui.theme.Palette
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    onOpenCamera: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenReview: (String) -> Unit,
) {
    com.example.pocketscanner.ui.theme.FollowSystemBars()
    val container = rememberContainer()
    val vm: LibraryViewModel = viewModel(factory = viewModelFactory { initializer { LibraryViewModel(container) } })
    val docs by vm.documents.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DocumentSummary?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val id = vm.import(uris)
            if (id != null) onOpenReview(id) else snackbar.showSnackbar("Couldn't read those photos")
        }
    }
    val selecting = selected.isNotEmpty()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    if (selecting) Text("${selected.size} selected", fontWeight = FontWeight.SemiBold)
                    else if (searching) {
                        OutlinedTextField(
                            value = query, onValueChange = { vm.query.value = it },
                            singleLine = true, placeholder = { Text("Search by name") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else Text(stringResource(R.string.app_name), fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                },
                navigationIcon = {
                    if (selecting) IconButton(onClick = vm::clearSelection) {
                        Icon(Icons.Default.Close, contentDescription = "Clear selection")
                    }
                },
                actions = {
                    if (selecting) {
                        if (selected.size == 1) IconButton(onClick = {
                            renameTarget = docs.firstOrNull { it.id == selected.first() }
                        }) { Icon(Icons.Default.Edit, contentDescription = "Rename") }
                        IconButton(onClick = {
                            scope.launch {
                                val intent = vm.shareIntent(selected)
                                if (intent != null) context.startActivity(intent)
                                else snackbar.showSnackbar("Nothing to share yet")
                            }
                        }) { Icon(Icons.Default.Share, contentDescription = "Share") }
                        IconButton(onClick = {
                            val ids = selected
                            vm.hide(ids)
                            scope.launch {
                                val r = snackbar.showSnackbar(
                                    if (ids.size == 1) "Document deleted" else "${ids.size} documents deleted",
                                    actionLabel = "Undo", duration = SnackbarDuration.Long,
                                )
                                if (r == SnackbarResult.ActionPerformed) vm.unhide(ids) else vm.commitDelete(ids)
                            }
                        }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    } else {
                        IconButton(onClick = { searching = !searching; if (!searching) vm.query.value = "" }) {
                            Icon(if (searching) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 160.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                draft?.let { d ->
                    item(span = { GridItemSpan(2) }) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Unfinished scan", fontWeight = FontWeight.SemiBold)
                                Text("${d.name} wasn't saved yet.", style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { onOpenReview(d.id) }) { Text("Resume unfinished scan") }
                                    TextButton(onClick = vm::discardDraft) { Text("Discard") }
                                }
                            }
                        }
                    }
                }
                if (docs.isEmpty() && draft == null) {
                    item(span = { GridItemSpan(2) }) { EmptyState(query.isNotBlank()) }
                }
                items(docs, key = { it.id }) { doc ->
                    DocCard(
                        doc = doc,
                        selecting = selecting,
                        isSelected = doc.id in selected,
                        onClick = { if (selecting) vm.toggleSelect(doc.id) else onOpenDocument(doc.id) },
                        onLongClick = { vm.toggleSelect(doc.id) },
                    )
                }
            }

            // Shutter + Import, bottom centre.
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(start = 20.dp), contentAlignment = Alignment.CenterStart) {
                    OutlinedButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Import")
                    }
                }
                ShutterButton(onClick = onOpenCamera)
                Spacer(Modifier.weight(1f))
            }

            if (busy) {
                Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename document") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = { vm.rename(target.id, text); renameTarget = null; vm.clearSelection() }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ShutterButton(onClick: () -> Unit) {
    // 72 dp accent circle with a 4 dp halo ring.
    Box(
        Modifier
            .size(84.dp)
            .border(4.dp, Palette.Cobalt.copy(alpha = 0.35f), CircleShape)
            .padding(6.dp)
            .clip(CircleShape)
            .background(Palette.Cobalt)
            .combinedClickable(onClick = onClick)
            .semantics { contentDescription = "Scan a document" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun EmptyState(searching: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(112.dp).clip(RoundedCornerShape(24.dp)).background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Description, contentDescription = null, tint = Palette.Cobalt, modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            if (searching) "No documents match" else "Snap a page. Get a clean scan.",
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocCard(
    doc: DocumentSummary,
    selecting: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val container = rememberContainer()
    val thumbFile = doc.firstPageId?.let { container.store.thumb(doc.id, it) }
    val image = rememberFileImage(thumbFile, doc.firstPageVersion ?: 0, 480)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isSelected) BorderStroke(3.dp, Palette.Cobalt) else null,
        modifier = Modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = "${doc.name}, ${doc.pageCount} pages" },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.78f).background(Color(0xFFF6F5F1)), contentAlignment = Alignment.Center) {
            if (image != null) {
                androidx.compose.foundation.Image(
                    bitmap = image, contentDescription = null,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp),
                )
            } else {
                Icon(Icons.Default.Description, contentDescription = null, tint = Color(0xFFB9B7AE), modifier = Modifier.size(40.dp))
            }
            if (isSelected) {
                Icon(
                    Icons.Default.CheckCircle, contentDescription = "Selected", tint = Palette.Cobalt,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp),
                )
            }
        }
        Column(Modifier.padding(12.dp)) {
            Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                "${doc.pageCount} ${if (doc.pageCount == 1) "page" else "pages"} · ${formatDate(doc.updatedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
