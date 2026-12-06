package au.motonav.app

import kotlin.math.cos

data class TrackProgress(
    /** Shortest distance from the rider to the track, metres. */
    val offTrackM: Double,
    /** Distance along the track to its end, from the nearest point, metres. */
    val remainingM: Double,
    /** Index of the nearest segment. */
    val segment: Int,
    /** Distance along the track from its start, metres. */
    val alongM: Double = 0.0,
)

/** Projects a position onto a track to tell the rider how far off it they are and how far is left. */
class TrackFollower(val track: GpxTrack) {
    private val pts = track.points
    private val cumulative = DoubleArray(pts.size).also { c ->
        for (i in 1 until pts.size) c[i] = c[i - 1] + TrackSimulator.distanceM(pts[i - 1], pts[i])
    }
    val totalM get() = cumulative.last()

    /** Distance along the track to point [i], metres. */
    fun alongAt(i: Int): Double = cumulative[i.coerceIn(0, cumulative.size - 1)]

    fun progress(lat: Double, lon: Double): TrackProgress {
        // Local equirectangular projection around the rider: accurate enough at these distances.
        val kx = 111_320.0 * cos(Math.toRadians(lat))
        val ky = 110_540.0
        var best = Double.MAX_VALUE
        var bestSeg = 0
        var bestT = 0.0
        for (i in 1 until pts.size) {
            val ax = (pts[i - 1].lon - lon) * kx; val ay = (pts[i - 1].lat - lat) * ky
            val bx = (pts[i].lon - lon) * kx; val by = (pts[i].lat - lat) * ky
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val px = ax + t * dx; val py = ay + t * dy
            val d2 = px * px + py * py
            if (d2 < best) { best = d2; bestSeg = i; bestT = t }
        }
        val along = cumulative[bestSeg - 1] + (cumulative[bestSeg] - cumulative[bestSeg - 1]) * bestT
        return TrackProgress(Math.sqrt(best), totalM - along, bestSeg, along)
    }
}
