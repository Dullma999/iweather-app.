package com.skyglass.weather

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/**
 * The moving parts of the sky. Positions are worked out once, and everything
 * that looks alike is drawn in one call, so a full rainstorm costs a handful of
 * draws per frame instead of over a thousand.
 */
class SkyFx {
    // Independent integer hashes, so particles never line up in rows or columns.
    private fun rnd(i: Int, salt: Int): Float {
        var h = (i + 1) * 374761393 + salt * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }
    private fun table(n: Int, salt: Int) = FloatArray(n) { rnd(it, salt) }

    // ---- grass
    private val blades = 900; private val tiers = 3
    private val gx = table(blades, 71); private val gd = table(blades, 72); private val gh = table(blades, 73)
    private val colors = intArrayOf(0xFF57C49A.toInt(), 0xFF2A9A72.toInt(), 0xFFA8D97E.toInt(), 0xFF1E7A5E.toInt())
    private val group = IntArray(blades) { (it % 4) * tiers + (gd[it] * tiers).toInt().coerceAtMost(tiers - 1) }
    private val lines = Array(4 * tiers) { g -> FloatArray(4 * group.count { it == g }) }
    private val fill = IntArray(4 * tiers)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    fun grass(s: DrawScope, w: Float, bottom: Float, phase: Float, wind: Float) {
        val dp = with(s) { 1.dp.toPx() }
        fill.fill(0)
        for (i in 0 until blades) {
            val depth = gd[i]; val x = gx[i] * w; val y = bottom * (.86f + depth * .135f)
            val height = (3f + depth * depth * 13f) * (.55f + gh[i] * .9f) * dp
            val gust = sin(phase * 6.283f * (2f + wind * 3f) - gx[i] * 9f + depth * 3f)
            val lean = (wind * 9f + gust * (1.5f + wind * 5.5f)) * (.35f + depth) + sin(phase * 12.566f + i * .37f) * (.6f + wind * 2f)
            val g = group[i]; val a = lines[g]; val k = fill[g]
            a[k] = x; a[k + 1] = y; a[k + 2] = x + lean; a[k + 3] = y - height; fill[g] = k + 4
        }
        for (g in lines.indices) {
            val depth = (g % tiers + .5f) / tiers
            line.color = colors[g / tiers]; line.alpha = ((.35f + depth * .45f) * 255).toInt(); line.strokeWidth = .8f + depth * 1.2f
            s.drawContext.canvas.nativeCanvas.drawLines(lines[g], line)
        }
    }

    // ---- rain
    private val drops = 450; private val rainTiers = 4
    private val rx = table(drops, 211); private val ry = table(drops, 223); private val rd = table(drops, 227); private val rj = table(drops, 229)
    private val rainLines = Array(rainTiers) { FloatArray(drops * 4) }

    fun rain(s: DrawScope, count: Int, time: Float, drift: Float, strength: Float) {
        val dp = with(s) { 1.dp.toPx() }; val w = s.size.width; val h = s.size.height
        val used = IntArray(rainTiers)
        for (i in 0 until count.coerceAtMost(drops)) {
            val depth = rd[i]; val tier = (depth * rainTiers).toInt().coerceAtMost(rainTiers - 1)
            val falls = (15f + depth * 13f + rj[i] * 4f).toInt()
            val y = (((ry[i] + time * falls) % 1f) * 1.06f - .03f) * h
            val x = rx[i] * w + drift * (2f + depth * 6f)
            val len = (8f + depth * 10f) * (.75f + rj[i] * .5f) * dp
            val a = rainLines[tier]; val k = used[tier]
            a[k] = x; a[k + 1] = y; a[k + 2] = x - len * (.06f + drift * .16f); a[k + 3] = y + len; used[tier] = k + 4
        }
        for (t in 0 until rainTiers) {
            val depth = (t + .5f) / rainTiers
            line.color = 0xFFBFD4EA.toInt(); line.alpha = ((.08f + depth * .17f) * strength * 255).toInt(); line.strokeWidth = (.55f + depth * .5f) * dp
            s.drawContext.canvas.nativeCanvas.drawLines(rainLines[t], 0, used[t], line)
        }
    }

    // ---- snow
    private val flakes = 265
    private val sx = table(flakes, 11); private val sy = table(flakes, 23); private val sd = table(flakes, 37); private val st = table(flakes, 41)
    private val sj = table(flakes, 53); private val sa = table(flakes, 67); private val sp = table(flakes, 71); private val sw = table(flakes, 83)
    private val sc = table(flakes, 97); private val sf = table(flakes, 101)
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val glow by lazy { sprite(64, 64) }

    fun snow(s: DrawScope, count: Int, time: Float, drift: Float, strength: Float) {
        val dp = with(s) { 1.dp.toPx() }; val w = s.size.width; val h = s.size.height; val canvas = s.drawContext.canvas.nativeCanvas
        soft.colorFilter = tint(0xFFEDF4FA.toInt())
        for (i in 0 until count.coerceAtMost(flakes)) {
            val depth = sd[i]; val tier = st[i]
            val falls = if (sf[i] < .45f + depth * .35f) 2f else 1f
            val y = (((sy[i] + time * falls) % 1f) * 1.06f - .03f) * h
            val x = sx[i] * w + sin(time * (1 + (sc[i] * 3f).toInt()) * 6.283f + sp[i] * 6.283f) * (2f + sw[i] * (4f + depth * 11f)) + drift * (3f + depth * 9f)
            // Mostly tiny flakes, some medium soft ones and a few large faint ones.
            val r = (if (tier < .72f) .5f + depth * .75f else if (tier < .92f) 1.25f + depth * .75f else 2.4f + depth * 1.1f) * (.8f + sj[i] * .45f) * dp
            val a = (if (tier < .72f) .15f + depth * .28f else if (tier < .92f) .18f + depth * .20f else .07f + depth * .08f) * (.75f + sa[i] * .5f)
            // The sprite fades to its edge, so it is drawn larger than the flake.
            val e = r * if (tier < .72f) 1.7f else 2.4f
            soft.alpha = ((a * 1.5f).coerceAtMost(.75f) * strength * 255).toInt()
            box.set(x - e, y - e, x + e, y + e); canvas.drawBitmap(glow, null, box, soft)
        }
    }

    // ---- clouds
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val baked = HashMap<Long, Bitmap>()

    /** One cloud of four soft puffs around [x],[y]. Each look is painted once, then only moved. */
    fun cloud(s: DrawScope, x: Float, y: Float, r: Float, color: Color, alpha: Float) {
        val argb = color.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
        // Skip clouds that are fully off screen.
        if (x + r * 1.25f < 0f || x - r * 1.25f > s.size.width) return
        val look = argb.toLong()
        if (baked.size > 8 && look !in baked) baked.clear()
        val b = baked.getOrPut(look) { bake(argb) }
        box.set(x - r * 1.25f, y - r * .26f, x + r * 1.25f, y + r * .26f)
        s.drawContext.canvas.nativeCanvas.drawBitmap(b, null, box, plain)
    }

    private fun bake(argb: Int): Bitmap {
        val w = 300; val h = 62; val r = w / 2.5f
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val canvas = android.graphics.Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (k in 0..3) {
            val px = w / 2f + (k - 1.5f) * r * .42f; val py = h / 2f + ((k % 2) * 2 - 1) * r * .07f; val pr = r * (.62f - (k % 2) * .14f)
            p.shader = RadialGradient(px, py, pr, argb, argb and 0xFFFFFF, Shader.TileMode.CLAMP)
            canvas.drawOval(px - pr, py - pr * .30f, px + pr, py + pr * .30f, p)
        }
        return b
    }

    private var tintColor = 0; private var tintFilter: PorterDuffColorFilter? = null
    private fun tint(c: Int): PorterDuffColorFilter {
        tintFilter?.let { if (tintColor == c) return it }
        return PorterDuffColorFilter(c, PorterDuff.Mode.SRC_IN).also { tintColor = c; tintFilter = it }
    }

    /** White oval fading from the middle to nothing at its left and right edge. */
    private fun sprite(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(w / 2f, h / 2f, w / 2f, 0xFFFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        android.graphics.Canvas(b).drawOval(0f, 0f, w.toFloat(), h.toFloat(), p)
        return b
    }
}
