package com.skyglass.weather

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** Where the sun and moon really are above a place, from the standard formulas. Good to a minute or two. */
object Astro {
    private const val DEG = PI / 180
    private const val DAY = 86400000.0
    /** Days from one new moon to the next. */
    const val MONTH = 29.530588853

    /** A position in the sky: right ascension, declination and ecliptic longitude in radians, distance in km. */
    private class Spot(val ra: Double, val dec: Double, val lon: Double, val km: Double)

    private fun days(ms: Long) = ms / DAY - 10957.5 // since noon UTC on 1 January 2000
    private fun spot(lon: Double, lat: Double, d: Double, km: Double): Spot {
        val tilt = (23.439 - 4e-7 * d) * DEG
        return Spot(atan2(sin(lon) * cos(tilt) - tan(lat) * sin(tilt), cos(lon)), asin(sin(lat) * cos(tilt) + cos(lat) * sin(tilt) * sin(lon)), lon, km)
    }

    private fun sun(ms: Long): Spot {
        val d = days(ms); val m = (357.528 + .9856003 * d) * DEG
        return spot((280.460 + .9856474 * d + 1.915 * sin(m) + .020 * sin(2 * m)) * DEG, 0.0, d, 149.6e6)
    }

    private fun moon(ms: Long): Spot {
        val d = days(ms)
        val e = (297.8502 + 12.19074912 * d) * DEG // distance from the sun
        val s = (357.5291 + .98560028 * d) * DEG   // sun's anomaly
        val m = (134.9634 + 13.06499295 * d) * DEG // moon's anomaly
        val f = (93.2721 + 13.22935024 * d) * DEG  // distance from its node
        val lon = 218.3165 + 13.17639648 * d + 6.2888 * sin(m) + 1.2740 * sin(2 * e - m) + .6583 * sin(2 * e) + .2136 * sin(2 * m) - .1851 * sin(s) -
            .1143 * sin(2 * f) + .0588 * sin(2 * e - 2 * m) + .0571 * sin(2 * e - s - m) + .0533 * sin(2 * e + m) + .0458 * sin(2 * e - s) -
            .0409 * sin(s - m) - .0347 * sin(e) - .0304 * sin(s + m)
        val lat = 5.1281 * sin(f) + .2806 * sin(m + f) + .2777 * sin(m - f) + .1732 * sin(2 * e - f) + .0554 * sin(2 * e - m + f) + .0463 * sin(2 * e - m - f)
        return spot(lon * DEG, lat * DEG, d, 385000.6 - 20905.4 * cos(m) - 3699.1 * cos(2 * e - m) - 2956.0 * cos(2 * e) - 569.9 * cos(2 * m))
    }

    /** [alt] is degrees above the horizon, 0 at the moment of rising or setting. [at] runs from 0 at rising to 1 at setting. */
    class Track(val alt: Double, val at: Float)

    fun track(ms: Long, lat: Double, lon: Double, moon: Boolean): Track {
        val s = if (moon) moon(ms) else sun(ms); val phi = lat.coerceIn(-89.9, 89.9) * DEG
        val hour = wrap((280.46062 + 360.98564737 * days(ms) + lon) * DEG - s.ra + PI) - PI // 0 when due south
        val alt = asin(sin(phi) * sin(s.dec) + cos(phi) * cos(s.dec) * cos(hour))
        // Refraction, the size of the disc and, for the moon, its nearness.
        val edge = if (moon) .7275 * asin(6378.14 / s.km) - .5667 * DEG else -.8333 * DEG
        val x = (sin(edge) - sin(phi) * sin(s.dec)) / (cos(phi) * cos(s.dec))
        val half = if (x <= -1) PI else if (x >= 1) 0.0 else acos(x)
        return Track((alt - edge) / DEG, if (half == 0.0) .5f else ((hour + half) / (2 * half)).toFloat())
    }

    private fun wrap(a: Double) = a - 2 * PI * floor(a / (2 * PI))

    /** Highest the sun gets today, in degrees. */
    fun noonHeight(ms: Long, lat: Double) = 90 - abs(lat - sun(ms).dec / DEG)

    /** Rising and setting within the 24 hours from [from]; null when it does not happen in that time. */
    fun riseSet(from: Long, lat: Double, lon: Double, moon: Boolean): Pair<Long?, Long?> {
        var rise: Long? = null; var set: Long? = null; val step = 600000L
        var before = track(from, lat, lon, moon).alt
        for (i in 1..144) {
            val t = from + i * step; val now = track(t, lat, lon, moon).alt
            if (before < 0 != now < 0) {
                val cross = t - (step * now / (now - before)).toLong()
                if (now >= 0) { if (rise == null) rise = cross } else if (set == null) set = cross
            }
            before = now
        }
        return rise to set
    }

    /** 0 new moon, 0.25 first quarter, 0.5 full moon, 0.75 last quarter. */
    fun phase(ms: Long) = wrap(moon(ms).lon - sun(ms).lon) / (2 * PI)
    /** Part of the moon that is lit, in percent. */
    fun lit(phase: Double) = ((1 - cos(2 * PI * phase)) / 2 * 100).roundToInt()
    fun phaseName(phase: Double): String {
        val near = .8 / MONTH // the four main phases last a day, not a week
        return when {
            phase < near || phase > 1 - near -> "New moon"; phase < .25 - near -> "Waxing crescent"; phase <= .25 + near -> "First quarter"
            phase < .5 - near -> "Waxing gibbous"; phase <= .5 + near -> "Full moon"; phase < .75 - near -> "Waning gibbous"
            phase <= .75 + near -> "Last quarter"; else -> "Waning crescent"
        }
    }
    /** The next moment the moon reaches [target]. */
    fun nextPhase(ms: Long, target: Double): Long {
        fun ahead(t: Long, half: Boolean): Double { val x = target - phase(t); val y = x - floor(x); return if (half && y > .5) y - 1 else y }
        var t = ms + (ahead(ms, false) * MONTH * DAY).toLong()
        repeat(4) { t += (ahead(t, true) * MONTH * DAY).toLong() }
        return if (t < ms) t + (MONTH * DAY).toLong() else t
    }
}

/** The sky above one place at one moment. [sunAt] and [moonAt] run from 0 where it rises to 1 where it sets. [tilt] is how far the moon leans over. */
class Heaven(val sunAlt: Double, val sunAt: Float, val moonAlt: Double, val moonAt: Float, val phase: Double, val south: Boolean, val tilt: Float)

/** [rise] and [set] are the forecast's own sunrise and sunset in minutes of the day, so the picture agrees with the times shown. */
fun heavenAt(ms: Long, lat: Double, lon: Double, minute: Int, rise: Int?, set: Int?): Heaven {
    val moon = Astro.track(ms, lat, lon, true); val phase = Astro.phase(ms); val tilt = ((moon.at - .5f) * 2 * (90 - abs(lat))).toFloat()
    if (rise == null || set == null) { val s = Astro.track(ms, lat, lon, false); return Heaven(s.alt, s.at, moon.alt, moon.at, phase, lat < 0, tilt) }
    val at = (minute - rise).toFloat() / (set - rise).coerceAtLeast(1)
    val alt = if (at in 0f..1f) Astro.noonHeight(ms, lat) * sin(at * PI) else -(if (at < 0) rise - minute else minute - set) / 5.0
    return Heaven(alt, at, moon.alt, moon.at, phase, lat < 0, tilt)
}
