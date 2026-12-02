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

    /**
     * A product-box panel on light wood, modelled on a real photo the old detector got wrong: the cream panel
     * has almost the same brightness as the wood (it differs mainly in colour), orange bands top and bottom,
     * and a pale container cut off by the left frame edge, which has crisp edges of its own.
     */
    fun boxOnWood(): Scene {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(200, 172, 136))
        val rnd = Random(99)
        val grain = Paint()
        repeat(1400) {
            grain.color = Color.argb(25 + rnd.nextInt(25), 120 + rnd.nextInt(40), 90 + rnd.nextInt(30), 60)
            val x = rnd.nextInt(W).toFloat(); val y = rnd.nextInt(H).toFloat()
            c.drawRect(x, y, x + 20 + rnd.nextInt(80), y + 2 + rnd.nextInt(3), grain)
        }
        // The decoy: a pale container running off the left edge.
        c.drawRect(0f, 380f, 300f, 980f, Paint().apply { color = Color.rgb(232, 230, 228) })
        c.drawRect(0f, 380f, 300f, 980f, Paint().apply { color = Color.rgb(90, 90, 95); style = Paint.Style.STROKE; strokeWidth = 6f })

        val pw = 700; val ph = 1100
        val panel = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val pc = Canvas(panel)
        pc.drawColor(Color.rgb(196, 182, 168))   // cream: about the wood's brightness, but bluer
        val orange = Paint().apply { color = Color.rgb(222, 140, 40) }
        pc.drawRect(0f, 0f, pw.toFloat(), 150f, orange)
        pc.drawRect(0f, ph - 260f, pw.toFloat(), ph.toFloat(), orange)
        val ink = Paint().apply { color = Color.rgb(30, 30, 30) }
        pc.drawRect(60f, 200f, 420f, 640f, Paint().apply { color = Color.rgb(30, 30, 30); style = Paint.Style.STROKE; strokeWidth = 5f })
        var y = 230f
        while (y < 620f) { pc.drawRect(75f, y, 75f + 180 + rnd.nextInt(150), y + 12f, ink); y += 30f }
        y = 680f
        while (y < ph - 300f) { pc.drawRect(70f, y, 70f + 200 + rnd.nextInt(250), y + 10f, ink); y += 26f }

        val corners = q(0.40, 0.12, 0.66, 0.11, 0.67, 0.93, 0.42, 0.94)
        val dst = floatArrayOf(
            corners.tl.x.toFloat() * W, corners.tl.y.toFloat() * H, corners.tr.x.toFloat() * W, corners.tr.y.toFloat() * H,
            corners.br.x.toFloat() * W, corners.br.y.toFloat() * H, corners.bl.x.toFloat() * W, corners.bl.y.toFloat() * H,
        )
        val src = floatArrayOf(0f, 0f, pw.toFloat(), 0f, pw.toFloat(), ph.toFloat(), 0f, ph.toFloat())
        c.drawBitmap(panel, Matrix().apply { setPolyToPoly(src, 0, dst, 0, 4) }, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return Scene("box on wood", bmp, corners)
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
