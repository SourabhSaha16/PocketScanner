package com.example.pocketscanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import com.example.pocketscanner.scan.Pt
import com.example.pocketscanner.scan.Quad
import java.util.Random

/**
 * Procedurally generated "photos" of a page on a desk, with hand-known corners.
 * They stand in for real sample photos so detection and the filter pipeline can be asserted on a device.
 */
object SyntheticScenes {
    const val W = 1600
    const val H = 1200

    enum class Desk(val base: Int) {
        DARK(Color.rgb(28, 30, 34)),
        LIGHT(Color.rgb(205, 205, 200)),
        WOOD(Color.rgb(120, 82, 48)),
        GREEN(Color.rgb(48, 92, 70)),
        GRAY(Color.rgb(110, 112, 118)),
    }

    class Scene(val name: String, val bitmap: Bitmap, val corners: Quad)

    /** The flat page: white paper with ragged text lines and a heading. */
    fun flatPage(w: Int = 900, h: Int = 1200, shadow: Boolean = false, seed: Long = 1): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(246, 245, 240))
        val rnd = Random(seed)
        val ink = Paint().apply { color = Color.rgb(35, 35, 40); isAntiAlias = true }
        c.drawRect(80f, 90f, w * 0.55f, 130f, ink) // heading
        var y = 210f
        while (y < h - 100) {
            val len = w - 160 - rnd.nextInt(w / 3)
            var x = 80f
            while (x < 80 + len) { // "words"
                val ww = 30f + rnd.nextInt(90)
                c.drawRect(x, y, (x + ww).coerceAtMost(80f + len), y + 14f, ink)
                x += ww + 18f
            }
            y += 38f
        }
        if (shadow) {
            val p = Paint().apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h * 0.5f, Color.argb(150, 0, 0, 0), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        return bmp
    }

    fun scene(
        name: String, desk: Desk, corners: Quad, darken: Float = 1f, shadow: Boolean = false, seed: Long = 7,
    ): Scene {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(desk.base)
        val rnd = Random(seed)
        val grain = Paint()
        repeat(900) { // desk texture so the background is not a flat colour
            grain.color = Color.argb(30 + rnd.nextInt(30), rnd.nextInt(60), rnd.nextInt(60), rnd.nextInt(60))
            val x = rnd.nextInt(W).toFloat(); val y = rnd.nextInt(H).toFloat()
            c.drawRect(x, y, x + 4 + rnd.nextInt(40), y + 2 + rnd.nextInt(8), grain)
        }
        val page = flatPage(shadow = shadow, seed = seed)
        val dst = floatArrayOf(
            corners.tl.x.toFloat() * W, corners.tl.y.toFloat() * H,
            corners.tr.x.toFloat() * W, corners.tr.y.toFloat() * H,
            corners.br.x.toFloat() * W, corners.br.y.toFloat() * H,
            corners.bl.x.toFloat() * W, corners.bl.y.toFloat() * H,
        )
        val src = floatArrayOf(0f, 0f, page.width.toFloat(), 0f, page.width.toFloat(), page.height.toFloat(), 0f, page.height.toFloat())
        val m = Matrix().apply { setPolyToPoly(src, 0, dst, 0, 4) }
        c.drawBitmap(page, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (darken < 1f) {
            c.drawColor(Color.argb(((1f - darken) * 255).toInt(), 0, 0, 0))
        }
        return Scene(name, bmp, corners)
    }

    private fun q(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double, g: Double, h: Double) =
        Quad(Pt(a, b), Pt(c, d), Pt(e, f), Pt(g, h))

    /** 15 scenes: five desks x (straight, tilted, perspective), two of them low-light. */
    fun all(): List<Scene> {
        val straight = q(0.22, 0.10, 0.78, 0.11, 0.77, 0.90, 0.23, 0.89)
        val tilted = q(0.35, 0.08, 0.86, 0.30, 0.66, 0.92, 0.12, 0.68)
        val perspective = q(0.28, 0.12, 0.74, 0.16, 0.86, 0.88, 0.14, 0.84)
        val out = ArrayList<Scene>()
        Desk.entries.forEachIndexed { i, d ->
            out += scene("${d.name} straight", d, straight, seed = 10L + i)
            out += scene("${d.name} tilted", d, tilted, seed = 20L + i, darken = if (d == Desk.WOOD) 0.45f else 1f)
            out += scene("${d.name} perspective", d, perspective, seed = 30L + i, shadow = d == Desk.LIGHT, darken = if (d == Desk.DARK) 0.55f else 1f)
        }
        return out
    }
}
