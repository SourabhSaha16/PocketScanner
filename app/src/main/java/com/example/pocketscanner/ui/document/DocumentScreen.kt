package com.example.pocketscanner.ui.document

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.export.PdfQuality
import com.example.pocketscanner.export.ShareHelper
import com.example.pocketscanner.ui.common.formatBytes
import com.example.pocketscanner.ui.common.rememberContainer
import com.example.pocketscanner.ui.common.rememberFileImage
import com.example.pocketscanner.ui.theme.Palette
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

private enum class Sheet { NONE, SHARE, EXPORT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScreen(
    docId: String,
    onBack: () -> Unit,
    onOpenPage: (pageId: String) -> Unit,
    onAddPages: () -> Unit,
) {
    com.example.pocketscanner.ui.theme.FollowSystemBars()
    val container = rememberContainer()
    val vm: DocumentViewModel = viewModel(
        key = "doc-$docId", factory = viewModelFactory { initializer { DocumentViewModel(container, docId) } },
    )
    val doc by vm.document.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val pending by container.repository.pending.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    var pdfQuality by remember { mutableStateOf(PdfQuality.STANDARD) }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.message.value = null }
    }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.savePdfTo(uri, pdfQuality)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.saveJpgsToFolder(uri)
    }

    var editingTitle by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to -> vm.move(from.index, to.index) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    val name = doc?.name ?: ""
                    if (editingTitle) {
                        var text by remember(name) { mutableStateOf(name) }
                        val focus = LocalFocusManager.current
                        OutlinedTextField(
                            value = text, onValueChange = { text = it }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                vm.rename(text); editingTitle = false; focus.clearFocus()
                            }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Column(Modifier.clickable(onClickLabel = "Rename") { editingTitle = true }) {
                            Text(name, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(
                                "${pages.size} ${if (pages.size == 1) "page" else "pages"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            BottomAppBar(containerColor = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    BarAction(Icons.Default.AddAPhoto, "Add pages", onAddPages)
                    BarAction(Icons.Default.Share, "Share") { sheet = Sheet.SHARE }
                    BarAction(Icons.Default.Download, "Export") { sheet = Sheet.EXPORT }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(pages, key = { it.id }) { page ->
                    ReorderableItem(reorderState, key = page.id) { dragging ->
                        PageTile(
                            docId = docId, page = page, number = pages.indexOf(page) + 1, dragging = dragging,
                            onClick = { onOpenPage(page.id) },
                            onRotate = { vm.rotate(page.id) },
                            onDuplicate = { vm.duplicate(page.id) },
                            onDelete = { vm.delete(page.id) },
                            dragModifier = Modifier.longPressDraggableHandle(onDragStopped = { vm.commitOrder() }),
                        )
                    }
                }
            }
            if (busy || pending > 0) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                    Text(if (busy) "Preparing…" else "Processing pages…", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }

    if (sheet != Sheet.NONE) {
        ModalBottomSheet(
            onDismissRequest = { sheet = Sheet.NONE },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val isShare = sheet == Sheet.SHARE
            var asPdf by remember { mutableStateOf(true) }
            val pdfEstimate by produceState(0L, pdfQuality, pages.size) { value = vm.estimate(pdfQuality) }
            val jpgEstimate by produceState(0L, pages.size) { value = vm.jpgBytes() }

            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
                Text(if (isShare) "Share" else "Export", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))

                if (isShare) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = asPdf, onClick = { asPdf = true }, label = { Text("PDF") })
                        FilterChip(selected = !asPdf, onClick = { asPdf = false }, label = { Text("Images (JPG)") })
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (!isShare || asPdf) {
                    Text("PDF quality", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfQuality.entries.forEach { q ->
                            FilterChip(
                                selected = pdfQuality == q, onClick = { pdfQuality = q },
                                label = { Text(q.label + if (pdfQuality == q) " · ~${formatBytes(pdfEstimate)}" else "") },
                            )
                        }
                    }
                } else {
                    Text("About ${formatBytes(jpgEstimate)} in total", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(16.dp))

                if (isShare) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            sheet = Sheet.NONE
                            scope.launch {
                                val intent = if (asPdf) vm.sharePdf(pdfQuality) else vm.shareJpgs()
                                if (intent != null) context.startActivity(intent)
                            }
                        },
                    ) { Text("Share") }
                } else {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            sheet = Sheet.NONE
                            savePdf.launch(ShareHelper.pdfName(doc?.name ?: "Scan"))
                        },
                    ) { Text("Save PDF to device…") }
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            sheet = Sheet.NONE
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) vm.saveJpgsToPhotos()
                            else pickFolder.launch(null)
                        },
                    ) { Text(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "Save JPGs to Photos" else "Save JPGs to a folder…") }
                }
            }
        }
    }
}

@Composable
private fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun PageTile(
    docId: String,
    page: PageEntity,
    number: Int,
    dragging: Boolean,
    onClick: () -> Unit,
    onRotate: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    dragModifier: Modifier,
) {
    val container = rememberContainer()
    val img = rememberFileImage(if (page.version > 0) container.store.thumb(docId, page.id) else null, page.version, 480)
    var menu by remember { mutableStateOf(false) }
    val ratio = if (page.width > 0 && page.height > 0) page.width.toFloat() / page.height else 0.75f
    Column(
        Modifier.then(dragModifier).semantics { contentDescription = "Page $number" }
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.78f)
                .background(Color.White, RoundedCornerShape(8.dp))
                .border(if (dragging) 3.dp else 1.dp, if (dragging) Palette.Cobalt else Color(0x22000000), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (img != null) {
                Image(bitmap = img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
            } else {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Page $number options", tint = Color(0xFF444444))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rotate") }, onClick = { menu = false; onRotate() })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                }
            }
        }
        Text("$number", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp).align(Alignment.CenterHorizontally))
    }
}
