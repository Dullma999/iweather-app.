package com.skyglass.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect as Cut
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** The four paintings, each also in winter, and the real sun and moon above them. */
object Scenery {
    private const val WIDE = 1600f
    private const val TALL = 900f

    /** [focus] is the spot that belongs at [at] across the screen: the glow on the horizon, or the middle. [ridge] and [water] are the heights of the hills and the far shore. */
    private class Part(val focus: Float, val at: Float, val ridge: Float, val water: Float)
    private val parts = mapOf("day" to Part(800f, .5f, 400f, 474f), "sunrise" to Part(502f, .22f, 360f, 443f), "sunset" to Part(1059f, .78f, 428f, 487f), "night" to Part(1000f, .5f, 420f, 514f))

    /** The part of a painting that fills an area of [w] by [h]. */
    private class Window(name: String, w: Float, h: Float) {
        val part = parts.getValue(name)
        val scale = max(w / WIDE, h / TALL)
        private val left = (part.focus - part.at * w / scale).coerceIn(0f, WIDE - w / scale)
        private val top = (TALL - h / scale) * .4f
        private val right = left + w / scale
        private val bottom = top + h / scale
        fun x(v: Float) = (v - left) * scale
        fun y(v: Float) = (v - top) * scale
        fun cut(b: Bitmap) = (b.width / WIDE).let { Cut((left * it).toInt(), (top * it).toInt(), (right * it).toInt(), (bottom * it).toInt()) }
    }

    // ---------- Pictures ----------
    private val large = mutableStateMapOf<String, Bitmap>()
    private val loading = HashSet<String>()
    private val main = Handler(Looper.getMainLooper())
    private fun decode(c: Context, name: String, part: Int) = runCatching { c.assets.open(name).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = part }) } }.getOrNull()

    /** The full pictures for the Today page. Each appears as soon as it is read, and only a few stay in memory. */
    fun load(c: Context, wanted: Set<String>): Map<String, Bitmap> {
        val app = c.applicationContext
        for (n in wanted) if (n !in large && loading.add(n)) thread {
            val b = decode(app, "$n.webp", 1)
            main.post { loading -= n; if (b != null) { large.keys.filter { it !in wanted }.take((large.size - 3).coerceAtLeast(0)).forEach { large.remove(it) }; large[n] = b } }
        }
        return large
    }
    private val small = HashMap<String, Bitmap>()
    @Synchronized
    fun small(c: Context, name: String): Bitmap? = small[name] ?: decode(c, "$name.webp", 2)?.also { small[name] = it }
    private val masks = HashMap<String, Bitmap>()
    /** Covers the land, so that the sun sinks behind the hills and shines on the water only. */
    @Synchronized
    fun mask(c: Context, part: String): Bitmap? = masks[part] ?: decode(c, "land_$part.png", 1)?.let { b -> b.extractAlpha().also { b.recycle(); masks[part] = it } }

    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    fun picture(cv: Canvas, b: Bitmap, part: String, w: Float, h: Float, alpha: Float = 1f) {
        plain.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        cv.drawBitmap(b, Window(part, w, h).cut(b), RectF(0f, 0f, w, h), plain)
    }
    /** How high the hills stand. [weights] says how much of each painting shows. */
    fun horizon(weights: Map<String, Float>, w: Float, h: Float) = weights.entries.sumOf { (n, k) -> (Window(n, w, h).let { it.y(it.part.ridge) } * k).toDouble() }.toFloat()

    // ---------- Sun and moon ----------
    private val glow by lazy {
        Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).drawCircle(64f, 64f, 64f, Paint().apply { shader = RadialGradient(64f, 64f, 64f, intArrayOf(-1, 0x66FFFFFF, 0x1EFFFFFF, 0x00FFFFFF), floatArrayOf(0f, .3f, .62f, 1f), Shader.TileMode.CLAMP) })
        }
    }
    private val erase = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    /** How much of the sun or moon the clouds let through. */
    fun clear(code: Int, cloud: Int) = when (code) { 0 -> 1f; 1 -> .92f; 2 -> .72f; 3 -> .20f; else -> .06f } * (1f - cloud.coerceIn(0, 100) / 180f)

    /**
     * Draws the sun and the moon where they really are, each with its shine on the water.
     * [part] is the painting that shows most, [r] the size of the sun, [top] the highest place it may reach, [time] moves the waves. Without [discs] only the shine is drawn.
     * Behind [words] both are faint, so the words stay readable, and bright again where they do not touch them.
     */
    fun lights(c: Context, cv: Canvas, w: Float, h: Float, part: String, horizon: Float, sky: Heaven, clear: Float, r: Float, top: Float, time: Float, discs: Boolean = true, words: RectF? = null) {
        val rise = Window("sunrise", w, h).let { it.x(it.part.focus) }; val set = Window("sunset", w, h).let { it.x(it.part.focus) }
        fun x(at: Float) = rise + (set - rise) * at.coerceIn(-.15f, 1.15f)
        fun y(alt: Double) = if (alt < 0) horizon - alt.toFloat() * r * .5f else horizon - (alt / 62).coerceAtMost(1.0).pow(.45).toFloat() * (horizon - top)
        fun soft(x: Float, y: Float, r: Float): Float {
            if (words == null) return 1f
            // There is some empty room above the numbers.
            val gap = hypot(max(max(words.left - x, x - words.right), 0f), max(max(words.top + r * .8f - y, y - words.bottom), 0f))
            return .3f + .7f * (gap / r).coerceAtMost(1f)
        }
        if (sky.sunAlt > -6) {
            // Red at the horizon, nearly white when high.
            val high = (sky.sunAlt / 14).toFloat().coerceIn(0f, 1f); val dusk = ((sky.sunAlt + 6) / 6).toFloat().coerceIn(0f, 1f)
            val halo = lerp(Color(0xFFFF8A3D), Color(0xFFFFE9A8), high).toArgb(); val disc = lerp(Color(0xFFFFD08A), Color(0xFFFFF8E0), high).toArgb()
            light(c, cv, w, h, part, x(sky.sunAt), y(sky.sunAlt), r * (1.2f - .2f * high), halo, clear * dusk, 6.2f, time, soft(x(sky.sunAt), y(sky.sunAlt), r)) { a, size -> if (discs) cv.drawCircle(0f, 0f, size, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(0f, 0f, size, intArrayOf(0xFFFFFDF2.toInt(), disc, disc, disc and 0xFFFFFF), floatArrayOf(0f, .55f, .88f, 1f), Shader.TileMode.CLAMP); alpha = a }) }
        }
        if (sky.moonAlt > -3) {
            val night = (-sky.sunAlt / 8).toFloat().coerceIn(0f, 1f); val lit = Astro.lit(sky.phase) / 100f
            val moon = WidgetArt.moon(sky.phase, if (night > .5f) 0x66202A3A else 0)
            light(c, cv, w, h, part, x(sky.moonAt), y(sky.moonAlt), r * .86f, 0xFFCFE0FF.toInt(), clear * (.45f + .55f * night), 1.6f + 3.2f * lit * night, time, soft(x(sky.moonAt), y(sky.moonAlt), r), lit * night) { a, size -> if (discs) {
                cv.save(); cv.rotate(sky.tilt); cv.drawBitmap(moon, null, RectF(-size, -size, size, size), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = a }); cv.restore()
            } }
        }
    }
    private fun light(c: Context, cv: Canvas, w: Float, h: Float, part: String, x: Float, y: Float, r: Float, color: Int, strength: Float, spread: Float, time: Float, soft: Float, shine: Float = 1f, disc: (Int, Float) -> Unit) {
        if (strength < .02f) return
        val win = Window(part, w, h); val shore = win.y(win.part.water); val mask = mask(c, part)
        val halo = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN); alpha = (strength * .85f * 255 * (.3f + .7f * shine) * soft).toInt() }
        fun hidden(box: RectF, draw: () -> Unit) {
            if (!box.intersect(0f, 0f, w, h)) return
            cv.saveLayer(box, null); draw()
            if (mask != null) cv.drawBitmap(mask, win.cut(mask), RectF(0f, 0f, w, h), erase)
            cv.restore()
        }
        val reach = r * spread
        hidden(RectF(x - reach, y - reach, x + reach, minOf(y + reach, shore))) {
            cv.drawBitmap(glow, null, RectF(x - reach, y - reach, x + reach, y + reach), halo)
            if (strength > .15f) { cv.save(); cv.translate(x, y); disc(((strength * 1.25f).coerceAtMost(1f) * soft * 255).toInt(), r); cv.restore() } // thick cloud hides the disc and leaves a glow
        }
        // The shine on the water, broken up by small waves.
        val deep = h * .17f; val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeCap = Paint.Cap.ROUND }; val rows = 22
        hidden(RectF(x - r * 2.6f, shore, x + r * 2.6f, shore + deep)) {
            for (k in 0 until rows) {
                val t = k / (rows - 1f); val half = r * (.35f + 1.1f * t) * (.55f + .45f * sin(time * 1.7f + k * 2.3f)); val sway = r * .35f * sin(time + k * 1.9f)
                line.strokeWidth = r * (.05f + .07f * t); line.alpha = (strength * shine * .62f * (1f - t * .8f) * 255).toInt()
                cv.drawLine(x + sway - half, shore + 1 + deep * t, x + sway + half, shore + 1 + deep * t, line)
            }
        }
    }
}

/** The living landscape behind the Today page. It follows the city's real sun, moon and weather. */
@Composable
fun Sky(w: Weather, scroll: ScrollState, words: Rect) {
    val c = LocalContext.current
    // One clock for everything that moves. It never restarts, so clouds don't jump, and it stops while a page covers the sky.
    val clock = remember { mutableFloatStateOf(0f) }
    val still = remember { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val covered = openPages > 0
    val code = w.code; val rain = code in 51..67 || code in 80..82; val thunder = code in 95..99; val snow = snowy(code); val fog = code == 45 || code == 48
    // Falling rain and snow need up to 60 steps a second, drifting clouds 30. In dry weather it rests while the cards cover the scene.
    val falling by rememberUpdatedState(rain || thunder || snow)
    val sceneEnd = with(androidx.compose.ui.platform.LocalDensity.current) { 620.dp.toPx() }
    LaunchedEffect(covered, still) {
        if (covered || still) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            if (!falling && scroll.value > sceneEnd) { delay(200); last = withFrameNanos { it }; continue }
            delay(if (falling) 10L else 26L)
            withFrameNanos { now -> clock.floatValue = (clock.floatValue + ((now - last) / 1e9f).coerceIn(0f, .1f)) % 1440f; last = now }
        }
    }
    @Composable fun ease(v: Float, ms: Int = 700) = animateFloatAsState(v, tween(ms), label = "sky")
    fun near(at: Int?) = if (at == null) 0f else max(0f, 1f - abs(w.minute - at) / 80f)
    val day by ease(if (w.day) 1f else 0f); val sunrise by ease(near(w.sunrise)); val sunset by ease(near(w.sunset)); val winter by ease(if (w.white) 1f else 0f)
    val rainA by ease(if (rain) 1f else 0f); val thunderA by ease(if (thunder) 1f else 0f); val snowA by ease(if (snow) 1f else 0f); val fogA by ease(if (fog) 1f else 0f)
    val clear by ease(if (w.ready) Scenery.clear(code, w.cloud) else 0f)
    val sky = remember(w) { w.heaven() }
    val sunAlt by ease(sky.sunAlt.toFloat(), 1100); val sunAt by ease(sky.sunAt, 1100); val moonAlt by ease(sky.moonAlt.toFloat(), 1100); val moonAt by ease(sky.moonAt, 1100)
    val names = listOf("night" to (day < 1f), "day" to (day > 0f), "sunrise" to (sunrise > .01f), "sunset" to (sunset > .01f)).filter { it.second }.map { it.first }
    val pictures = Scenery.load(c, names.flatMap { n -> listOfNotNull(if (winter < 1f) "scene_$n" else null, if (winter > 0f) "snow_$n" else null) }.toSet())
    val fx = remember { SkyFx() }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val time = clock.floatValue; val phase = time / 45f; val fast = time / 24f; val wide = size.width; val high = size.height * .62f; val cv = drawContext.canvas.nativeCanvas
        val band = Size(wide, high); val cover = w.cloud.coerceIn(0, 100) / 100f; val wind = (w.windKmh / 60).toFloat().coerceIn(0f, 1.2f)
        drawRect(Ink.page)
        cv.save(); cv.translate(0f, -(scroll.value * .38f).coerceAtMost(high * .55f))
        // South of the equator the sun moves the other way, so the whole scene is mirrored.
        cv.save(); if (sky.south) cv.scale(-1f, 1f, wide / 2, 0f)
        for (n in names) {
            val a = when (n) { "day" -> day; "sunrise" -> sunrise; "sunset" -> sunset; else -> 1f }
            if (winter < 1f) pictures["scene_$n"]?.let { Scenery.picture(cv, it, n, wide, high, a) }
            if (winter > 0f) pictures["snow_$n"]?.let { Scenery.picture(cv, it, n, wide, high, a * winter) }
        }
        val rest = (1f - sunrise) * (1f - sunset)
        val weights = mapOf("sunrise" to sunrise * (1f - sunset), "sunset" to sunset, "day" to day * rest, "night" to (1f - day) * rest)
        // Without the moon the night is darker.
        val moonlight = if (moonAlt > 0) Astro.lit(sky.phase) / 100f * clear else 0f
        val dark = (-sunAlt / 12f).coerceIn(0f, 1f) * (1f - moonlight) * .26f
        if (dark > .01f) drawRect(Color(0xFF02060D), alpha = dark, size = band)
        if (snowA > .01f) drawRect(Color(0xFFDCEBF5), alpha = .10f * snowA, size = band)
        if (rainA > .01f) drawRect(Color(0xFF1C2E3E), alpha = .30f * rainA, size = band)
        if (thunderA > .01f) drawRect(Color(0xFF101A28), alpha = .44f * thunderA, size = band)
        if (fogA > .01f) drawRect(Color(0xFFE8EEF2), alpha = .34f * fogA, size = band)
        if (!falling && !fog && code >= 3) drawRect(Brush.verticalGradient(listOf(Color(0xFF5E7488).copy(alpha = .22f + .30f * cover), Color.Transparent), 0f, high * .62f), size = Size(wide, high * .62f))
        cv.restore()

        fun mix(night: Color, noon: Color, warm: Color) = lerp(lerp(night, noon, day), warm, max(sunrise, sunset) * .65f)
        val grey = code >= 3
        val clouds = if (code == 0 && cover < .2f) 2 else if (grey) (10 + cover * 22f).toInt() else (3 + cover * 14f).toInt()
        val thick = if (grey) .34f + .40f * cover else if (code == 2) .26f + .22f * cover else .16f
        for (i in 0 until clouds) {
            val tone = if (grey) mix(Color(0xFF33414F), Color(0xFF66798C), Color(0xFF6E5E6E)) else if (i % 2 == 0) mix(Color(0xFF7E97BE), Color(0xFFEAF3FA), Color(0xFFF6C9A8)) else mix(Color(0xFF46618C), Color(0xFF7FA6C2), Color(0xFF9A7E96))
            fx.cloud(this, ((i * .173f + phase * (.030f + (i % 3) * .022f)) % 1.35f - .15f) * wide, (.05f + (i % 7) * .070f) * high, wide * (.24f + (i % 3) * .07f), tone, thick)
        }
        // Small lights that twinkle on the lake.
        for (i in 0..24) {
            val twinkle = .4f + .6f * abs(sin(phase * 12.566f + i * 2.1f)); val x = fx.rnd(i, 41) * wide; val y = high * (.56f + ((i * 37) % 17) / 17f * .10f)
            drawLine(Color.White.copy(alpha = .14f * twinkle), Offset(x, y), Offset(x + wide * .018f * (1f + twinkle), y), 1.3f, StrokeCap.Round)
        }
        // A light shade keeps white words readable, and the scene melts into the page.
        drawRect(Brush.verticalGradient(0f to Ink.page.copy(alpha = .34f), .45f to Ink.page.copy(alpha = .12f), 1f to Ink.page, startY = 0f, endY = high), size = Size(wide, high + 1))
        cv.save(); if (sky.south) cv.scale(-1f, 1f, wide / 2, 0f)
        Scenery.lights(c, cv, wide, high, weights.maxBy { it.value }.key, Scenery.horizon(weights, wide, high), Heaven(sunAlt.toDouble(), sunAt, moonAlt.toDouble(), moonAt, sky.phase, sky.south, sky.tilt), clear, 21.dp.toPx(), 70.dp.toPx(), time, words = if (sky.south) RectF(wide - words.right, words.top, wide - words.left, words.bottom) else RectF(words.left, words.top, words.right, words.bottom))
        cv.restore()
        cv.restore()

        if (fogA > .01f) for (i in 0..7) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .20f * fogA), Color.Transparent)), Offset(0f, size.height * (.18f + i * .1f) + sin(phase * 6.283f + i) * 8f), Size(wide, size.height * .045f))
        if (thunder && (fast % 1f in .48f.. .52f || fast % 1f in .86f.. .89f)) drawRect(Color.White.copy(alpha = .18f))
        if (snowA > .01f) fx.snow(this, when (code) { 71, 85 -> 85; 75, 86 -> 265; else -> 160 }, fast, wind, snowA)
        val wet = max(rainA, thunderA)
        if (wet > .01f) fx.rain(this, when (code) { 51, 53, 61, 80 -> 110; 65, 82, 95, 96, 99 -> 450; else -> 240 }, fast, wind, wet)
    }
}
