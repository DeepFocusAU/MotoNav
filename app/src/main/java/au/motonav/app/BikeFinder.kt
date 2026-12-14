package au.motonav.app

import android.content.Context

/**
 * "Find my bike": remembers where the phone last was while the bike was running, so you can
 * walk back to it. This uses only the phone's own position (or the node's GPS, which the node
 * sends to the phone); the bike sends out nothing extra and no network tracks it. It tells you
 * where you last parked, not where the bike is if it's moved.
 */
object BikeFinder {
    data class Spot(val lat: Double, val lon: Double, val timeMs: Long)

    private const val KEY_LAT = "bike_lat"
    private const val KEY_LON = "bike_lon"
    private const val KEY_TIME = "bike_time"
    private const val MIN_SAVE_MS = 15_000L   // don't rewrite prefs more than this often
    private var lastSaveMs = 0L

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("motonav", Context.MODE_PRIVATE)

    /** Call while the bike is powered (dash connected) and there's a fix. Throttled internally. */
    fun note(ctx: Context, lat: Double, lon: Double) {
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < MIN_SAVE_MS) return
        lastSaveMs = now
        prefs(ctx).edit()
            .putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(lat))
            .putLong(KEY_LON, java.lang.Double.doubleToRawLongBits(lon))
            .putLong(KEY_TIME, now)
            .apply()
    }

    fun last(ctx: Context): Spot? {
        val p = prefs(ctx)
        val t = p.getLong(KEY_TIME, 0L)
        if (t == 0L) return null
        return Spot(
            java.lang.Double.longBitsToDouble(p.getLong(KEY_LAT, 0L)),
            java.lang.Double.longBitsToDouble(p.getLong(KEY_LON, 0L)),
            t,
        )
    }

    /** "2 h ago", "yesterday", for the button caption. */
    fun ago(timeMs: Long, now: Long = System.currentTimeMillis()): String {
        val min = (now - timeMs) / 60_000
        return when {
            min < 1 -> "just now"
            min < 60 -> "$min min ago"
            min < 60 * 36 -> "${(min + 30) / 60} h ago"
            else -> "${(min / 60 + 12) / 24} days ago"
        }
    }
}
