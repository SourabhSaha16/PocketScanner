package com.example.pocketscanner.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import com.example.pocketscanner.scan.Pt
import com.example.pocketscanner.scan.Quad
import com.example.pocketscanner.ui.theme.Palette
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val LOUPE_ZOOM = 2.5f

/**
 * The original photo with four draggable corner handles plus four edge-midpoint handles that move
 * a whole edge. While dragging, a magnifier loupe shows in the opposite top corner.
 *
 * Only a drag that starts on a handle is taken; any other drag is left to the parent (a pager can
 * still swipe between pages). The photo is laid out clear of the system's edge-swipe zones, so a
 * handle at the image border never triggers Back or app switching. [quad] may be null while the
 * corners are still being found: the photo shows without handles.
 */
@Composable
fun CropView(
    image: ImageBitmap,
    quad: Quad?,
    onQuadChange: (Quad) -> Unit,
    modifier: Modifier = Modifier,
    onDragFinished: () -> Unit = {},
) {
    val density = LocalDensity.current
    val currentQuad by rememberUpdatedState(quad)
    val currentOnChange by rememberUpdatedState(onQuadChange)
    val currentOnFinished by rememberUpdatedState(onDragFinished)
    var active by remember { mutableStateOf<Int?>(null) }
    // Where this view sits on screen, to know how much of it overlaps the edge-swipe zones.
    var left by remember { mutableStateOf(0f) }
    var right by remember { mutableStateOf(0f) }
    val gestures = WindowInsets.systemGestures
    val layoutDirection = LocalLayoutDirection.current
    val screenW = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toFloat()

    BoxWithConstraints(
        modifier
            .onGloballyPositioned { val b = it.boundsInRoot(); left = b.left; right = b.right }
            .semantics { contentDescription = "Crop editor. Drag the corner handles." },
    ) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        // Keep handles (drawn up to ~13 dp beyond the image) out of the left/right gesture zones.
        val handleReach = with(density) { 16.dp.toPx() }
        val zoneL = gestures.getLeft(density, layoutDirection).toFloat()
        val zoneR = gestures.getRight(density, layoutDirection).toFloat()
        val padL = max(handleReach, zoneL - left + handleReach)
        val padR = max(handleReach, zoneR - (screenW - right) + handleReach)
        val padV = handleReach
        val availW = (boxW - padL - padR).coerceAtLeast(1f)
        val availH = (boxH - 2 * padV).coerceAtLeast(1f)
        val scale = min(availW / image.width, availH / image.height)
        val iw = image.width * scale
        val ih = image.height * scale
        val ox = padL + (availW - iw) / 2f
        val oy = padV + (availH - ih) / 2f
        // 48 dp touch targets.
        val hitRadius = with(density) { 24.dp.toPx() }

        fun toView(p: Pt) = Offset(ox + p.x.toFloat() * iw, oy + p.y.toFloat() * ih)
        fun handles(q: Quad): List<Offset> {
            val c = q.points.map(::toView)
            return c + List(4) { i -> (c[i] + c[(i + 1) % 4]) / 2f }
        }

        Canvas(
            Modifier.fillMaxSize().pointerInput(iw, ih, ox, oy) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val q0 = currentQuad ?: return@awaitEachGesture
                    val hs = handles(q0)
                    val best = hs.indices.minByOrNull { hypot(hs[it].x - down.position.x, hs[it].y - down.position.y) }
                        ?.takeIf { hypot(hs[it].x - down.position.x, hs[it].y - down.position.y) <= hitRadius * 1.6f }
                        ?: return@awaitEachGesture // not on a handle: leave the gesture to the parent
                    down.consume()
                    active = best
                    try {
                        drag(down.id) { change ->
                            val d = change.position - change.previousPosition
                            change.consume()
                            currentQuad?.let { currentOnChange(moveHandle(it, best, d.x / iw, d.y / ih)) }
                        }
                    } finally {
                        active = null
                        currentOnFinished()
                    }
                }
            },
        ) {
            drawImage(
                image, dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()),
                dstSize = IntSize(iw.roundToInt(), ih.roundToInt()),
            )
            val quad = quad ?: return@Canvas
            val pts = quad.points.map(::toView)
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1..3) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(path, Palette.Cobalt.copy(alpha = 0.16f))
            drawPath(path, Palette.Cobalt, style = Stroke(width = 3.dp.toPx()))
            val hs = handles(quad)
            hs.forEachIndexed { i, p ->
                val r = if (i < 4) 11.dp.toPx() else 7.dp.toPx()
                drawCircle(Color.White, radius = r, center = p)
                drawCircle(Palette.Cobalt, radius = r, center = p, style = Stroke(width = 3.dp.toPx()))
            }
        }

        // Also ask the system not to treat a swipe that starts on a handle as Back.
        val q = quad
        if (q != null) {
            val side = with(density) { 48.dp.toPx() }
            handles(q).forEach { h ->
                Box(
                    Modifier
                        .offset { IntOffset((h.x - side / 2).roundToInt(), (h.y - side / 2).roundToInt()) }
                        .size(48.dp)
                        .systemGestureExclusion(),
                )
            }
        }

        val a = active
        if (a != null && q != null) {
            val hp = handles(q)[a]
            // Show the loupe in the opposite top corner so the finger never covers it.
            val align = if (hp.x < boxW / 2f) Alignment.TopEnd else Alignment.TopStart
            Loupe(
                image = image,
                focus = Pt(
                    ((hp.x - ox) / iw).toDouble().coerceIn(0.0, 1.0),
                    ((hp.y - oy) / ih).toDouble().coerceIn(0.0, 1.0),
                ),
                displayScale = scale,
                modifier = Modifier.align(align).padding(12.dp),
            )
        }
    }
}

@Composable
private fun Loupe(image: ImageBitmap, focus: Pt, displayScale: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val sizeDp = 120.dp
    val sizePx = with(density) { sizeDp.toPx() }
    Box(modifier.size(sizeDp).clip(CircleShape)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.Black)
            // One displayed px = 1/displayScale image px; the loupe magnifies that by LOUPE_ZOOM.
            val srcSide = max(8f, sizePx / (LOUPE_ZOOM * displayScale))
            val cx = focus.x.toFloat() * image.width
            val cy = focus.y.toFloat() * image.height
            val sx = (cx - srcSide / 2f).coerceIn(0f, max(0f, image.width - srcSide))
            val sy = (cy - srcSide / 2f).coerceIn(0f, max(0f, image.height - srcSide))
            val side = min(srcSide, min(image.width.toFloat(), image.height.toFloat())).roundToInt().coerceAtLeast(1)
            drawImage(
                image,
                srcOffset = IntOffset(sx.roundToInt(), sy.roundToInt()), srcSize = IntSize(side, side),
                dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            )
            val c = Offset(size.width / 2f, size.height / 2f)
            val arm = 10.dp.toPx()
            val stroke = Stroke(width = 2.dp.toPx())
            drawLine(Palette.Cobalt, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = stroke.width)
            drawLine(Palette.Cobalt, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = stroke.width)
            drawCircle(Color.White, radius = size.minDimension / 2f - 1.5.dp.toPx(), style = Stroke(width = 3.dp.toPx()))
        }
    }
}

/** Handles 0..3 are corners (TL,TR,BR,BL); 4..7 are the midpoints of edges 0-1, 1-2, 2-3, 3-0. */
internal fun moveHandle(q: Quad, handle: Int, dx: Float, dy: Float): Quad {
    val p = q.points.toMutableList()
    fun clamp(v: Double) = v.coerceIn(0.0, 1.0)
    if (handle < 4) {
        p[handle] = Pt(clamp(p[handle].x + dx), clamp(p[handle].y + dy))
    } else {
        val i = handle - 4
        val j = (i + 1) % 4
        // Keep both endpoints inside the image by limiting the shared movement.
        val lowX = -min(p[i].x, p[j].x); val highX = 1 - max(p[i].x, p[j].x)
        val lowY = -min(p[i].y, p[j].y); val highY = 1 - max(p[i].y, p[j].y)
        val mx = dx.toDouble().coerceIn(lowX, highX)
        val my = dy.toDouble().coerceIn(lowY, highY)
        p[i] = Pt(p[i].x + mx, p[i].y + my)
        p[j] = Pt(p[j].x + mx, p[j].y + my)
    }
    return Quad(p[0], p[1], p[2], p[3])
}
