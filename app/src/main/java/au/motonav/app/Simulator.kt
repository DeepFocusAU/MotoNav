package au.motonav.app

import android.location.Location
import android.os.SystemClock
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rides a virtual bike along a GPX track at a set speed, producing Android Location
 * fixes that are fed to the map instead of the real GPS.
 */
class TrackSimulator(val track: GpxTrack) {
    private val pts = track.points
    private val cumulative: DoubleArray = DoubleArray(pts.size).also { c ->
        for (i in 1 until pts.size) c[i] = c[i - 1] + distanceM(pts[i - 1], pts[i])
    }

    val totalM: Double get() = cumulative.last()
    var distanceM: Double = 0.0
        private set
    val finished: Boolean get() = distanceM >= totalM

    fun reset() { distanceM = 0.0 }

    /** Advance by [dtSeconds] at [speedKmh] and return the new fix. */
    fun step(dtSeconds: Double, speedKmh: Double): Location {
        distanceM = (distanceM + speedKmh / 3.6 * dtSeconds).coerceAtMost(totalM)
        return locationAt(distanceM, if (finished) 0.0 else speedKmh)
    }

    fun locationAt(d: Double, speedKmh: Double): Location {
        var i = cumulative.indexOfFirst { it >= d }.let { if (it <= 0) 1 else it }
        if (i >= pts.size) i = pts.size - 1
        val a = pts[i - 1]
        val b = pts[i]
        val seg = cumulative[i] - cumulative[i - 1]
        val f = if (seg > 0) ((d - cumulative[i - 1]) / seg).coerceIn(0.0, 1.0) else 0.0
        return Location("motonav-sim").apply {
            latitude = a.lat + (b.lat - a.lat) * f
            longitude = a.lon + (b.lon - a.lon) * f
            bearing = bearingDeg(a, b).toFloat()
            speed = (speedKmh / 3.6).toFloat()
            accuracy = 5f
            altitude = 0.0
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    companion object {
        private const val R = 6_371_000.0

        fun distanceM(a: GpxPoint, b: GpxPoint): Double {
            val dLat = Math.toRadians(b.lat - a.lat)
            val dLon = Math.toRadians(b.lon - a.lon)
            val h = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * R * atan2(sqrt(h), sqrt(1 - h))
        }

        fun bearingDeg(a: GpxPoint, b: GpxPoint): Double {
            val la1 = Math.toRadians(a.lat)
            val la2 = Math.toRadians(b.lat)
            val dLon = Math.toRadians(b.lon - a.lon)
            val y = sin(dLon) * cos(la2)
            val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLon)
            return (Math.toDegrees(atan2(y, x)) + 360) % 360
        }
    }
}
