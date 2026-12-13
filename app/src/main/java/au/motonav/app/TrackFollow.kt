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

    /** Segment matched last time: progress is looked for near it first, so loops and out-and-back tracks don't jump to the end. */
    private var lastSeg = -1

    fun progress(lat: Double, lon: Double): TrackProgress {
        // Local equirectangular projection around the rider: accurate enough at these distances.
        val kx = 111_320.0 * cos(Math.toRadians(lat))
        val ky = 110_540.0
        val d2s = DoubleArray(pts.size)
        val ts = DoubleArray(pts.size)
        var best = Double.MAX_VALUE
        for (i in 1 until pts.size) {
            val ax = (pts[i - 1].lon - lon) * kx; val ay = (pts[i - 1].lat - lat) * ky
            val bx = (pts[i].lon - lon) * kx; val by = (pts[i].lat - lat) * ky
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val px = ax + t * dx; val py = ay + t * dy
            d2s[i] = px * px + py * py
            ts[i] = t
            if (d2s[i] < best) best = d2s[i]
        }
        val bestD = Math.sqrt(best)
        var bestSeg = -1
        // 1. Still on the stretch we were on: the closest segment from a little behind to 3 km ahead.
        if (lastSeg > 0) {
            val from = cumulative[lastSeg - 1] - 300
            val to = cumulative[lastSeg] + 3000
            var w = Double.MAX_VALUE
            for (i in 1 until pts.size) if (cumulative[i] >= from && cumulative[i - 1] <= to && d2s[i] < w) { w = d2s[i]; bestSeg = i }
            if (bestSeg > 0 && Math.sqrt(w) > maxOf(150.0, bestD + 50)) bestSeg = -1
        }
        // 2. Otherwise the earliest segment about as close as the closest one (a loop's start, not its end).
        if (bestSeg < 0) {
            val limit = bestD + maxOf(50.0, bestD * 0.1)
            bestSeg = (1 until pts.size).firstOrNull { Math.sqrt(d2s[it]) <= limit } ?: 1
        }
        lastSeg = bestSeg
        val along = cumulative[bestSeg - 1] + (cumulative[bestSeg] - cumulative[bestSeg - 1]) * ts[bestSeg]
        return TrackProgress(Math.sqrt(d2s[bestSeg]), totalM - along, bestSeg, along)
    }
}
