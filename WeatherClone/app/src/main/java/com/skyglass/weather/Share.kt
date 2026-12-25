package com.skyglass.weather

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

private fun ready(c: Context, w: Weather) = w.ready.also { if (!it) Toast.makeText(c, "The weather is not loaded yet", Toast.LENGTH_SHORT).show() }
private fun send(c: Context, i: Intent, title: String) { runCatching { c.startActivity(Intent.createChooser(i, title)) } }

fun shareText(c: Context, w: Weather, alert: WxAlert?) {
    if (!ready(c, w)) return
    val text = "${displayCity(w.place.name)}: ${deg(w.temp)}, ${w.cond}. H ${deg(w.hi)} L ${deg(w.lo)}." + (alert?.let { " ${it.name}." } ?: "") + "\nGlassSky Weather"
    send(c, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share the weather")
}

/** The current scenery with the weather on it, as a picture. */
fun picture(c: Context, w: Weather): Bitmap {
    val out = WidgetArt.live(c, 1080, 1080, 0f, w); val cv = Canvas(out)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; setShadowLayer(14f, 0f, 3f, 0x99000000.toInt()) }
    /** Long words are made smaller until they fit. */
    fun line(s: String, y: Float, size: Float) { p.textSize = size; while (p.measureText(s) > 960 && p.textSize > 28) p.textSize -= 2; cv.drawText(s, 540f, y, p) }
    line(displayCity(w.place.name), 200f, 84f); cv.drawBitmap(WidgetArt.icon(w.code, w.day, 216), null, RectF(420f, 240f, 660f, 480f), null)
    line(deg(w.temp), 730f, 270f); line(w.cond, 840f, 74f); line("H ${deg(w.hi)}   L ${deg(w.lo)}", 920f, 56f); line("GlassSky Weather", 1025f, 38f)
    return out
}
fun share(c: Context, w: Weather) {
    if (!ready(c, w)) return
    runCatching {
        val file = File(File(c.cacheDir, "shared").apply { mkdirs() }, "glasssky-card.png"); file.outputStream().use { picture(c, w).compress(Bitmap.CompressFormat.PNG, 100, it) }
        send(c, Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(c, c.packageName + ".fileprovider", file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share the weather")
    }.onFailure { Toast.makeText(c, "The picture could not be made", Toast.LENGTH_SHORT).show() }
}
