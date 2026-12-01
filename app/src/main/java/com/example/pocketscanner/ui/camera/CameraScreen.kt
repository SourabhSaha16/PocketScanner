package com.example.pocketscanner.ui.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pocketscanner.ui.common.animationsDisabled
import com.example.pocketscanner.ui.common.confirmHaptic
import com.example.pocketscanner.ui.common.rememberContainer
import com.example.pocketscanner.ui.theme.LightTableTheme
import com.example.pocketscanner.ui.theme.Palette
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * @param docId an existing document to append to, or null to start a new draft lazily on first capture
 * @param fromReview true when opened from Review (so the session's earlier pages are kept)
 * @param onDone called with the document id when the user taps Done (or after an import)
 */
@Composable
fun CameraScreen(
    docId: String?,
    fromReview: Boolean,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    LightTableTheme {
        val container = rememberContainer()
        val vm: CaptureViewModel = viewModel(
            factory = viewModelFactory { initializer { CaptureViewModel(container, docId, fromReview) } },
        )
        val context = LocalContext.current
        val view = LocalView.current
        val scope = rememberCoroutineScope()

        var granted by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        }
        var askedOnce by remember { mutableStateOf(false) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it; askedOnce = true
        }
        LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            if (uris.isNotEmpty()) scope.launch { vm.importPhotos(uris)?.let(onDone) }
        }

        Box(Modifier.fillMaxSize().background(Palette.Table)) {
            if (!granted) {
                PermissionExplainer(
                    askedOnce = askedOnce,
                    onAllow = { permission.launch(Manifest.permission.CAMERA) },
                    onImport = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onClose = onClose,
                )
            } else {
                LiveCamera(vm, view, onClose, onDone)
            }
            val importing by vm.importing.collectAsStateWithLifecycle()
            if (importing) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun PermissionExplainer(askedOnce: Boolean, onAllow: () -> Unit, onImport: () -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        IconButton(onClick = onClose, modifier = Modifier.statusBarsPadding().padding(8.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Close")
        }
        Column(
            Modifier.align(Alignment.Center).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Camera access needed", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "Pocket Scanner uses the camera to find and capture your pages. Photos never leave your phone."
                    + if (askedOnce) " You can also turn the permission on in system settings." else "",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAllow) { Text("Allow camera") }
            OutlinedButton(onClick = onImport) { Text("Import from photos instead") }
        }
    }
}

@Composable
private fun LiveCamera(
    vm: CaptureViewModel,
    view: View,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    val context = LocalContext.current
    val torch by vm.torch.collectAsStateWithLifecycle()
    val count by vm.capturedCount.collectAsStateWithLifecycle()
    val thumb by vm.lastThumb.collectAsStateWithLifecycle()
    val flashTick by vm.flashTick.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()

    var camera by remember { mutableStateOf<Camera?>(null) }
    LaunchedEffect(torch, camera) { camera?.cameraControl?.enableTorch(torch) }

    // Capture flash, haptic and a TalkBack announcement.
    val flash = remember { Animatable(0f) }
    LaunchedEffect(flashTick) {
        if (flashTick > 0) {
            view.confirmHaptic()
            if (!animationsDisabled(context)) {
                flash.snapTo(0.55f); flash.animateTo(0f, tween(180))
            }
        }
    }
    LaunchedEffect(count) {
        if (count > 0) view.announceForAccessibility("Captured page $count")
    }

    Box(Modifier.fillMaxSize()) {
        CameraPreview(vm, onCamera = { camera = it })

        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flash.value)))

        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(onClick = onClose, description = "Close camera") {
                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            RoundIconButton(onClick = vm::toggleTorch, description = if (torch) "Turn torch off" else "Turn torch on") {
                Icon(if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff, contentDescription = null, tint = Color.White)
            }
        }

        message?.let {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.Center).clickable { vm.message.value = null },
            ) {
                Text(it, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }

        // Bottom controls
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (count > 0 && thumb != null) {
                    Box(Modifier.semantics { contentDescription = "$count pages captured" }) {
                        Image(
                            bitmap = thumb!!, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                .border(2.dp, Color.White, RoundedCornerShape(10.dp)),
                        )
                        Surface(
                            color = Palette.Cobalt, shape = CircleShape,
                            modifier = Modifier.align(Alignment.TopEnd).size(22.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("$count", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            // Shutter: 72 dp accent circle with a 4 dp halo ring.
            Box(
                Modifier.size(84.dp)
                    .border(4.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                    .padding(6.dp).clip(CircleShape).background(Palette.Cobalt)
                    .clickable(onClickLabel = "Capture page") { vm.capture() }
                    .semantics { contentDescription = "Capture" },
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (count > 0) {
                    Button(onClick = { vm.currentDocId()?.let(onDone) }) {
                        Icon(Icons.Default.Check, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Done ($count)")
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundIconButton(onClick: () -> Unit, description: String, content: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Color(0x66000000))
            .clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun CameraPreview(vm: CaptureViewModel, onCamera: (Camera) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    LaunchedEffect(lifecycleOwner) {
        val p = suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
            val f = ProcessCameraProvider.getInstance(context)
            f.addListener({
                try { cont.resume(f.get()) } catch (e: Exception) { cont.resumeWithException(e) }
            }, ContextCompat.getMainExecutor(context))
        }
        provider = p

        val ratio43 = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        val preview = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio43).build())
            .build().also { it.surfaceProvider = previewView.surfaceProvider }
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(
                ResolutionSelector.Builder().setAspectRatioStrategy(ratio43)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build(),
            ).build()

        vm.imageCapture = capture
        p.unbindAll()
        val cam = p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        onCamera(cam)
    }
    DisposableEffect(lifecycleOwner) {
        onDispose {
            vm.imageCapture = null
            provider?.unbindAll()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}
