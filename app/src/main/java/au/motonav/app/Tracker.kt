package au.motonav.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shows an external tracker tag (e.g. the find-my-bike beacon) on the map. MotoNav polls a small
 * JSON endpoint — the macless-haystack bridge on your PC — for the tag's last known position:
 *     { "lat": -33.7, "lon": 151.1, "time": 1734240000000, "name": "Test tracker" }
 * ("time" is epoch milliseconds; "name" is optional.) The tag broadcasts openly on Apple's Find My
 * network; MotoNav only reads the location the bridge has already fetched, and sends nothing.
 */
object Tracker {
    data class Fix(val lat: Double, val lon: Double, val timeMs: Long, val name: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("motonav", Context.MODE_PRIVATE)

    fun url(ctx: Context): String = prefs(ctx).getString("tracker_url", "") ?: ""
    fun setUrl(ctx: Context, u: String) = prefs(ctx).edit().putString("tracker_url", u.trim()).apply()
    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("tracker_on", false) && url(ctx).isNotBlank()
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("tracker_on", on).apply()

    /** Fetch the latest fix, or null if off, unreachable, or the response has no position. */
    suspend fun fetch(ctx: Context): Fix? = withContext(Dispatchers.IO) {
        val u = url(ctx)
        if (!enabled(ctx) || u.isBlank()) return@withContext null
        runCatching {
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000; readTimeout = 5000; requestMethod = "GET"
            }
            try {
                if (c.responseCode !in 200..299) return@runCatching null
                val o = JSONObject(c.inputStream.bufferedReader().readText())
                if (!o.has("lat") || !o.has("lon")) return@runCatching null
                Fix(o.getDouble("lat"), o.getDouble("lon"),
                    o.optLong("time", System.currentTimeMillis()),
                    o.optString("name", "Tracker"))
            } finally { c.disconnect() }
        }.getOrNull()
    }

    /** "2 min ago", "3 h ago", for the marker/card. */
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
