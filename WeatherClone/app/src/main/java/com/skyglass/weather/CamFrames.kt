package com.skyglass.weather

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import java.io.File

/** The activity behind any context. */
fun Context.activity(): ComponentActivity? {
    var c: Context? = this
    while (c != null) {
        if (c is ComponentActivity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}
/** False while the app is in the background, so nothing keeps downloading there. */
fun Context.onScreen() = activity()?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true

/**
 * Recent pictures of each camera, kept for a day so they can be played as a
 * replay. Most road agencies publish pictures only, no video.
 */
object CamFrames {
    private const val KEEP = 60
    private const val ROOM = 60L * 1024 * 1024 // for all cameras together
    private const val DAY = 24 * 3600000L

    private fun root(c: Context) = File(c.cacheDir, "cams")
    private fun dir(c: Context, url: String) = File(root(c), Integer.toHexString(url.hashCode()) + "_" + url.length)
    private fun time(f: File) = f.name.substringBefore('.').toLongOrNull() ?: 0L
    private fun files(d: File) = d.listFiles()?.filter { time(it) > 0L }?.sortedBy { time(it) } ?: emptyList()

    /** A picture and when it was taken, if the agency says so, or else when it arrived. */
    class Shot(val picture: Bitmap, val at: Long)

    /** Downloads the newest picture and keeps it. Null if it is not a picture. */
    fun fetch(c: Context, url: String): Shot? {
        val con = Web.open(url + (if (url.contains("?")) "&" else "?") + "ts=" + (System.currentTimeMillis() / 1000))
        val taken: Long
        val bytes = try {
            if (con.responseCode >= 400) return null
            taken = con.getHeaderFieldDate("Last-Modified", 0L); con.inputStream.use { it.readBytes() }
        } finally { con.disconnect() }
        val picture = decode(bytes) ?: return null
        runCatching { add(c, url, bytes) }
        val now = System.currentTimeMillis()
        return Shot(picture, if (taken in now - DAY..now) taken else now)
    }

    private fun decode(b: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= 800) s *= 2
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    @Synchronized
    private fun add(c: Context, url: String, bytes: ByteArray) {
        val d = dir(c, url); if (d.mkdirs()) makeRoom(c, d)
        val now = System.currentTimeMillis(); val old = files(d)
        // Agencies update every few minutes: skip the same picture sent again.
        val last = old.lastOrNull()
        if (last != null && last.length() == bytes.size.toLong() && last.readBytes().contentEquals(bytes)) return
        File(d, "$now.jpg").writeBytes(bytes)
        old.filter { now - time(it) > DAY }.forEach { it.delete() }
        // Drop the pictures that lie closest together, so the replay still covers the whole day.
        val left = files(d).toMutableList()
        while (left.size > KEEP) {
            val i = (1 until left.size - 1).minByOrNull { time(left[it + 1]) - time(left[it - 1]) } ?: 0
            left.removeAt(i).delete()
        }
    }

    /** Deletes the cameras not looked at for longest once all pictures together take too much space. */
    private fun makeRoom(c: Context, keep: File) {
        val dirs = root(c).listFiles()?.filter { it != keep }?.sortedByDescending { it.lastModified() } ?: return
        var used = 0L
        for (d in dirs) { used += files(d).sumOf { it.length() }; if (used > ROOM) d.deleteRecursively() }
    }

    /** Saved pictures of the last day, oldest first, with the time each was taken in. */
    fun list(c: Context, url: String): List<Pair<Long, File>> {
        val from = System.currentTimeMillis() - DAY
        return files(dir(c, url)).map { time(it) to it }.filter { it.first >= from }
    }
    fun load(f: File): Bitmap? = runCatching { decode(f.readBytes()) }.getOrNull()

    /** Runs with the background check: one picture of each starred camera, and old pictures are deleted. */
    fun recordStarred(c: Context) {
        val now = System.currentTimeMillis()
        root(c).listFiles()?.forEach { d -> if (files(d).none { now - time(it) <= DAY }) d.deleteRecursively() }
        Data.prefs(c).getStringSet("cam_favs", emptySet())!!.sorted()
            .mapNotNull { it.split("|").getOrNull(3)?.takeIf { u -> u.startsWith("http") } }.take(6)
            .forEach { u -> runCatching { fetch(c, u) } }
    }
}
