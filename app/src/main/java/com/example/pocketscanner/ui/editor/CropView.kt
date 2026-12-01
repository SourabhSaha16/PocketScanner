package com.example.pocketscanner.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectDragGestures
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
 */
@Composable
fun CropView(image: ImageBitmap, quad: Quad, onQuadChange: (Quad) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val currentQuad by rememberUpdatedState(quad)
    val currentOnChange by rememberUpdatedState(onQuadChange)
    var active by remember { mutableStateOf<Int?>(null) }

    BoxWithConstraints(modifier.semantics { contentDescription = "Crop editor. Drag the corner handles." }) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val scale = min(boxW / image.width, boxH / image.height)
        val iw = image.width * scale
        val ih = image.height * scale
        val ox = (boxW - iw) / 2f
        val oy = (boxH - ih) / 2f
        // 48 dp touch targets.
        val hitRadius = with(density) { 24.dp.toPx() }

        fun toView(p: Pt) = Offset(ox + p.x.toFloat() * iw, oy + p.y.toFloat() * ih)
        fun handles(q: Quad): List<Offset> {
            val c = q.points.map(::toView)
            return c + List(4) { i -> (c[i] + c[(i + 1) % 4]) / 2f }
        }

        Canvas(
            Modifier.fillMaxSize().pointerInput(iw, ih, ox, oy) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val hs = handles(currentQuad)
                        val best = hs.indices.minByOrNull { hypot(hs[it].x - pos.x, hs[it].y - pos.y) }
                        active = best?.takeIf { hypot(hs[it].x - pos.x, hs[it].y - pos.y) <= hitRadius * 1.6f }
                    },
                    onDragEnd = { active = null },
                    onDragCancel = { active = null },
                    onDrag = { change, drag ->
                        change.consume()
                        active?.let { currentOnChange(moveHandle(currentQuad, it, drag.x / iw, drag.y / ih)) }
                    },
                )
            },
        ) {
            drawImage(
                image, dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()),
                dstSize = IntSize(iw.roundToInt(), ih.roundToInt()),
            )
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

        val a = active
        if (a != null) {
            val hp = handles(quad)[a]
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
