package au.motonav.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A place found by search. [source] says where it came from: your own data, or the online map index. */
data class SearchResult(
    val name: String,
    val detail: String,
    val lat: Double,
    val lon: Double,
    val source: String,
)

/**
 * Place search.
 * - Offline: your waypoints and track names.
 * - Online (when connected): Photon, an open search engine over OpenStreetMap data, limited to NSW and
 *   Victoria. Only the typed text is sent: no location or account details.
 */
object PlaceSearch {
    /** NSW + Victoria (west, south, east, north). */
    private const val BBOX = "140.9,-39.3,153.7,-28.1"

    fun local(query: String, items: List<LibraryItem>): List<SearchResult> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val wpts = items.flatMap { item ->
            item.data.waypoints.filter { it.name.lowercase().contains(q) }.map {
                SearchResult(it.name, if (item.kind == ItemKind.PLACES) "My waypoint" else "Waypoint · ${item.name}",
                    it.point.lat, it.point.lon, "Mine")
            }
        }
        val tracks = items.filter { it.name.lowercase().contains(q) && it.data.tracks.isNotEmpty() }.mapNotNull { item ->
            val start = item.data.tracks.first().points.firstOrNull() ?: return@mapNotNull null
            SearchResult(item.name, "Start of ${if (item.kind == ItemKind.ROUTE) "route" else "track"}", start.lat, start.lon, "Mine")
        }
        return (wpts + tracks).take(20)
    }

    fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun remote(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 3) return@withContext emptyList()
        val url = URL(
            "https://photon.komoot.io/api/?q=" + URLEncoder.encode(q, "UTF-8") +
                "&limit=15&lang=en&bbox=$BBOX"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "MotoNav/${BuildConfig.VERSION_NAME} (open source motorcycle navigation)")
        }
        try {
            if (conn.responseCode != 200) error("Search service answered ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val features = json.optJSONArray("features") ?: return@withContext emptyList()
            (0 until features.length()).mapNotNull { i ->
                val f = features.getJSONObject(i)
                val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
                val p = f.optJSONObject("properties") ?: return@mapNotNull null
                val name = p.optString("name").ifBlank {
                    listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotBlank() }.joinToString(" ")
                }.ifBlank { return@mapNotNull null }
                val kind = p.optString("osm_value").replace('_', ' ').replaceFirstChar { it.uppercase() }
                val where = listOf(p.optString("city"), p.optString("county"), p.optString("state"))
                    .filter { it.isNotBlank() && it != name }.distinct().take(2).joinToString(", ")
                SearchResult(name, listOf(kind, where).filter { it.isNotBlank() }.joinToString(" · "),
                    c.getDouble(1), c.getDouble(0), "Map")
            }
        } finally {
            conn.disconnect()
        }
    }
}
