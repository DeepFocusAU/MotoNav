package au.motonav.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** What kind of thing a search result is; picks its icon. */
enum class PlaceKind { WAYPOINT, TRACK, ROUTE, FAVOURITE, COORDS, TOWN, FUEL, FOOD, PUB, CAMP, WATER, LOOKOUT, HUT, TOILETS, MECHANIC, PEAK, WATERWAY, PARK, ROAD, PLACE }

/** A place found by search. [source] says where it came from: your own data ("Mine") or the online map index ("Map"). */
data class SearchResult(
    val name: String,
    val detail: String,
    val lat: Double,
    val lon: Double,
    val source: String,
    val kind: PlaceKind = PlaceKind.PLACE,
) {
    val point get() = GpxPoint(lat, lon)

    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("detail", detail).put("lat", lat).put("lon", lon).put("source", source).put("kind", kind.name)

    companion object {
        fun fromJson(o: JSONObject) = SearchResult(
            o.optString("name"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon"), o.optString("source", "Mine"),
            runCatching { PlaceKind.valueOf(o.optString("kind")) }.getOrDefault(PlaceKind.PLACE),
        )
    }
}

/** Quick "what's nearby" searches: OpenStreetMap tags, searched around the map through Overpass. */
enum class Category(val label: String, val kind: PlaceKind, val tags: List<String>) {
    FUEL("Fuel", PlaceKind.FUEL, listOf("amenity=fuel")),
    PUB("Pubs", PlaceKind.PUB, listOf("amenity=pub")),
    FOOD("Food", PlaceKind.FOOD, listOf("amenity=cafe", "amenity=restaurant", "amenity=fast_food", "shop=bakery")),
    CAMP("Camping", PlaceKind.CAMP, listOf("tourism=camp_site", "tourism=caravan_site")),
    WATER("Water", PlaceKind.WATER, listOf("amenity=drinking_water", "amenity=water_point", "man_made=water_tap")),
    LOOKOUT("Lookouts", PlaceKind.LOOKOUT, listOf("tourism=viewpoint")),
    HUT("Huts", PlaceKind.HUT, listOf("tourism=wilderness_hut", "tourism=alpine_hut", "amenity=shelter")),
    TOILETS("Toilets", PlaceKind.TOILETS, listOf("amenity=toilets")),
    MECHANIC("Mechanic", PlaceKind.MECHANIC, listOf("shop=motorcycle", "shop=car_repair", "shop=tyres")),
    TOWN("Towns", PlaceKind.TOWN, listOf("place=town", "place=village")),
}

/**
 * Place search.
 * - Offline: coordinates you type, your favourites, waypoints, tracks and routes.
 * - Online (when connected): Photon, an open search engine over OpenStreetMap data, limited to
 *   Australia; and Overpass for the quick "nearby" categories. With "Nearby first" on, a rough
 *   area (rounded to about 10 km) is sent so nearby places rank first. Never an account or exact position.
 */
object PlaceSearch {
    /** Australia (west, south, east, north). */
    private const val BBOX = "112.9,-43.7,153.7,-9.1"
    private val UA = "MotoNav/${BuildConfig.VERSION_NAME} (open source motorcycle navigation)"

    // ---------- Your own data ----------

    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase()

    /** 0 = no match. Higher is better: whole name starts with the query, then every word matches the start of a word, then contains. */
    fun score(name: String, query: String): Int {
        val n = fold(name)
        val q = fold(query).trim()
        if (q.isEmpty()) return 0
        if (n == q) return 100
        if (n.startsWith(q)) return 80
        val words = n.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val qWords = q.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        if (qWords.isNotEmpty() && qWords.all { qw -> words.any { it.startsWith(qw) } }) return 60
        if (n.contains(q)) return 40
        return 0
    }

    fun local(query: String, items: List<LibraryItem>, favourites: List<SearchResult> = emptyList()): List<SearchResult> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val scored = mutableListOf<Pair<Int, SearchResult>>()
        favourites.forEach { f -> score(f.name, q).takeIf { it > 0 }?.let { scored += (it + 10) to f.copy(source = "Mine", kind = PlaceKind.FAVOURITE) } }
        items.forEach { item ->
            item.data.waypoints.forEach { w ->
                val s = score(w.name, q)
                if (s > 0) scored += s to SearchResult(
                    w.name, if (item.kind == ItemKind.PLACES) "My waypoint" else "Waypoint · ${item.name}",
                    w.point.lat, w.point.lon, "Mine", PlaceKind.WAYPOINT,
                )
            }
            val s = score(item.name, q)
            val pts = item.data.tracks.firstOrNull()?.points
            if (s > 0 && !pts.isNullOrEmpty()) {
                val isRoute = item.kind == ItemKind.ROUTE
                val kind = if (isRoute) PlaceKind.ROUTE else PlaceKind.TRACK
                val what = if (isRoute) "route" else "track"
                scored += s to SearchResult(item.name, "Start of $what", pts.first().lat, pts.first().lon, "Mine", kind)
                if (pts.size > 1) scored += (s - 1) to SearchResult(item.name, "End of $what", pts.last().lat, pts.last().lon, "Mine", kind)
            }
        }
        return scored.sortedByDescending { it.first }.map { it.second }
            .distinctBy { "${it.name}|${"%.5f".format(it.lat)}|${"%.5f".format(it.lon)}" }.take(25)
    }

    fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ---------- Online place search (Photon) ----------

    /** Rounds to one decimal place (about 10 km) so only a rough area ever leaves the phone. */
    private fun rough(v: Double) = "%.1f".format(java.util.Locale.ROOT, v)

    suspend fun remote(query: String, near: GpxPoint? = null): List<SearchResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 3) return@withContext emptyList()
        val bias = near?.let { "&lat=${rough(it.lat)}&lon=${rough(it.lon)}&location_bias_scale=0.4&zoom=10" } ?: ""
        val url = URL(
            "https://photon.komoot.io/api/?q=" + URLEncoder.encode(q, "UTF-8") +
                "&limit=20&lang=en&bbox=$BBOX$bias"
        )
        val json = JSONObject(get(url))
        val features = json.optJSONArray("features") ?: return@withContext emptyList()
        (0 until features.length()).mapNotNull { i ->
            val f = features.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: return@mapNotNull null
            val name = p.optString("name").ifBlank {
                listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotBlank() }.joinToString(" ")
            }.ifBlank { return@mapNotNull null }
            val key = p.optString("osm_key")
            val value = p.optString("osm_value")
            val kindLabel = kindLabel(key, value)
            val where = listOf(p.optString("city"), p.optString("county"), p.optString("state"))
                .filter { it.isNotBlank() && it != name }.distinct().take(2).joinToString(", ")
            SearchResult(name, listOf(kindLabel, where).filter { it.isNotBlank() }.joinToString(" · "),
                c.getDouble(1), c.getDouble(0), "Map", kindOf(key, value))
        }.distinctBy { "${it.name}|${"%.3f".format(it.lat)}|${"%.3f".format(it.lon)}" }
    }

    fun kindOf(key: String, value: String): PlaceKind = when {
        key == "place" && value in setOf("city", "town", "village", "hamlet", "suburb", "locality", "isolated_dwelling") -> PlaceKind.TOWN
        value == "fuel" -> PlaceKind.FUEL
        value == "pub" || value == "bar" -> PlaceKind.PUB
        value in setOf("cafe", "restaurant", "fast_food", "bakery") -> PlaceKind.FOOD
        value in setOf("camp_site", "caravan_site", "camp_pitch") -> PlaceKind.CAMP
        value in setOf("drinking_water", "water_point", "water_tap") -> PlaceKind.WATER
        value == "viewpoint" -> PlaceKind.LOOKOUT
        value in setOf("wilderness_hut", "alpine_hut", "shelter") -> PlaceKind.HUT
        value == "toilets" -> PlaceKind.TOILETS
        value in setOf("motorcycle", "car_repair", "tyres") -> PlaceKind.MECHANIC
        key == "natural" && value in setOf("peak", "hill", "saddle", "volcano", "ridge", "cliff") -> PlaceKind.PEAK
        key == "waterway" || (key == "natural" && value in setOf("water", "spring", "waterfall")) -> PlaceKind.WATERWAY
        key == "boundary" || key == "leisure" && value in setOf("park", "nature_reserve") -> PlaceKind.PARK
        key == "highway" -> PlaceKind.ROAD
        else -> PlaceKind.PLACE
    }

    private fun kindLabel(key: String, value: String): String = when {
        key == "boundary" && value == "protected_area" -> "Protected area"
        key == "boundary" && value == "national_park" -> "National park"
        key == "highway" && value == "track" -> "Track"
        key == "highway" && value in setOf("unclassified", "tertiary", "secondary", "primary", "trunk", "residential") -> "Road"
        else -> value.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    // ---------- Nearby categories (Overpass) ----------

    // Overpass servers are often busy; try the main one, then two community mirrors.
    private val OVERPASS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    )

    /** The nearest places of a [Category] around [centre]: 40 km first, then 120 km if that finds few. */
    suspend fun nearby(cat: Category, centre: GpxPoint): List<SearchResult> = withContext(Dispatchers.IO) {
        var out = nearbyWithin(cat, centre, 40_000)
        if (out.size < 5) out = nearbyWithin(cat, centre, 120_000)
        out
    }

    /**
     * Places of a [Category] within 3 km of a route, ordered by how far along the route they are
     * ("Fuel along your route"). The detail says how far along and how far off the route each one is.
     */
    suspend fun alongRoute(cat: Category, route: List<GpxPoint>, from: GpxPoint?): List<SearchResult> = withContext(Dispatchers.IO) {
        alongRouteHits(cat, route, from, 3000)
            .filter { it.alongM > -1000 }
            .take(40)
            .map { h ->
                val where = (if (h.alongM < 1000) "Just ahead" else "%,.0f km along".format(h.alongM / 1000)) +
                    (if (h.offM > 300) " · %.1f km off route".format(h.offM / 1000) else " · on route")
                h.result.copy(detail = listOf(where, h.result.detail).filter { it.isNotBlank() }.joinToString(" · "))
            }
    }

    /**
     * The longest stretch of [route] with no fuel station within 1.5 km of it, in km, counting from the
     * start and to the end. Null if the search couldn't be done.
     */
    suspend fun longestFuelGapKm(route: List<GpxPoint>): Double? = withContext(Dispatchers.IO) {
        if (route.size < 2) return@withContext null
        val total = route.zipWithNext { a, b -> TrackSimulator.distanceM(a, b) }.sum()
        val hits = runCatching { alongRouteHits(Category.FUEL, route, null, 1500) }.getOrNull() ?: return@withContext null
        val marks = listOf(0.0) + hits.map { it.alongM }.sorted() + total
        marks.zipWithNext { a, b -> b - a }.maxOrNull()?.div(1000)
    }

    class RouteHit(val result: SearchResult, val alongM: Double, val offM: Double)

    private fun alongRouteHits(cat: Category, route: List<GpxPoint>, from: GpxPoint?, radiusM: Int): List<RouteHit> {
        // Cumulative distance at each vertex, then a thinned copy (at most ~120 points) for the query.
        val cum = DoubleArray(route.size)
        for (i in 1 until route.size) cum[i] = cum[i - 1] + TrackSimulator.distanceM(route[i - 1], route[i])
        val step = (cum.last() / 120).coerceAtLeast(500.0)
        val thin = mutableListOf(0)
        for (i in 1 until route.size) if (cum[i] - cum[thin.last()] >= step) thin += i
        if (thin.last() != route.lastIndex) thin += route.lastIndex
        val line = thin.joinToString(",") { "%.4f,%.4f".format(java.util.Locale.ROOT, route[it].lat, route[it].lon) }
        val parts = cat.tags.joinToString("") { t ->
            val (k, v) = t.split('=')
            "nwr[\"$k\"=\"$v\"](around:$radiusM,$line);"
        }
        val ql = "[out:json][timeout:25];($parts);out center 300;"
        var body: String? = null
        var last: Throwable? = null
        for (endpoint in OVERPASS) {
            // A long route makes a heavy query: give it longer.
            try { body = post(URL(endpoint), "data=" + URLEncoder.encode(ql, "UTF-8"), readMs = 30000); break } catch (t: Throwable) { last = t }
        }
        val found = parseOverpass(body ?: throw (last ?: IllegalStateException("Along-route search failed")), cat, route.first(), limit = 300)
        // Where along the route (nearest thinned vertex), measured from the rider if given.
        val startAt = from?.let { f -> thin.minByOrNull { TrackSimulator.distanceM(route[it], f) } }?.let { cum[it] } ?: 0.0
        return found.map { r ->
            val i = thin.minByOrNull { TrackSimulator.distanceM(route[it], r.point) } ?: 0
            RouteHit(r, cum[i] - startAt, TrackSimulator.distanceM(route[i], r.point))
        }.sortedBy { it.alongM }
    }

    private fun nearbyWithin(cat: Category, centre: GpxPoint, radiusM: Int): List<SearchResult> {
        // Two decimal places (about 1 km) is plenty for "nearest fuel".
        val lat = "%.2f".format(java.util.Locale.ROOT, centre.lat)
        val lon = "%.2f".format(java.util.Locale.ROOT, centre.lon)
        val parts = cat.tags.joinToString("") { t ->
            val (k, v) = t.split('=')
            "nwr[\"$k\"=\"$v\"](around:$radiusM,$lat,$lon);"
        }
        val ql = "[out:json][timeout:20];($parts);out center 150;"
        var last: Throwable? = null
        for (endpoint in OVERPASS) {
            try {
                val body = post(URL(endpoint), "data=" + URLEncoder.encode(ql, "UTF-8"))
                return parseOverpass(body, cat, centre)
            } catch (t: Throwable) { last = t }
        }
        throw last ?: IllegalStateException("Nearby search failed")
    }

    private fun parseOverpass(body: String, cat: Category, centre: GpxPoint, limit: Int = 40): List<SearchResult> {
        val els = JSONObject(body).optJSONArray("elements") ?: JSONArray()
        return (0 until els.length()).mapNotNull { i ->
            val e = els.getJSONObject(i)
            val lat = if (e.has("lat")) e.getDouble("lat") else e.optJSONObject("center")?.optDouble("lat") ?: return@mapNotNull null
            val lon = if (e.has("lon")) e.getDouble("lon") else e.optJSONObject("center")?.optDouble("lon") ?: return@mapNotNull null
            val tags = e.optJSONObject("tags") ?: JSONObject()
            val name = tags.optString("name").ifBlank { tags.optString("brand") }.ifBlank { tags.optString("operator") }
            val (k, v) = cat.tags.firstOrNull { t -> t.split('=').let { tags.optString(it[0]) == it[1] } }?.split('=') ?: listOf("", "")
            val label = kindLabel(k, v)
            val town = listOf("addr:suburb", "addr:city", "addr:place", "is_in").map { tags.optString(it) }.firstOrNull { it.isNotBlank() } ?: ""
            val extra = when (cat) {
                Category.FUEL -> listOfNotNull(
                    if (tags.optString("opening_hours") == "24/7") "24 h" else null,
                    if (tags.optString("fuel:octane_98") == "yes") "98" else null,
                    if (tags.optString("fuel:diesel") == "yes") "Diesel" else null,
                ).joinToString(" ")
                Category.CAMP -> listOfNotNull(
                    if (tags.optString("fee") == "no") "Free" else null,
                    if (tags.optString("drinking_water") == "yes") "Water" else null,
                    if (tags.optString("toilets") == "yes") "Toilets" else null,
                ).joinToString(" · ")
                else -> ""
            }
            SearchResult(
                name.ifBlank { label.ifBlank { cat.label } },
                listOf(if (name.isBlank()) "" else label, town, extra).filter { it.isNotBlank() }.joinToString(" · "),
                lat, lon, "Map", cat.kind,
            )
        }.sortedBy { TrackSimulator.distanceM(centre, it.point) }
            .distinctBy { "${it.name}|${"%.3f".format(it.lat)}|${"%.3f".format(it.lon)}" }
            .take(limit)
    }

    // ---------- HTTP ----------

    private fun get(url: URL): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 10000
            setRequestProperty("User-Agent", UA)
        }
        try {
            if (conn.responseCode != 200) error("search service answered ${conn.responseCode}")
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }

    private fun post(url: URL, form: String, readMs: Int = 15000): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = readMs
            requestMethod = "POST"; doOutput = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(form.toByteArray()) }
            if (conn.responseCode != 200) error("nearby search answered ${conn.responseCode}")
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }
}

/**
 * Typed coordinates: decimal degrees, degrees-minutes(-seconds) with or without N/S/E/W, and
 * UTM / MGA grid references (e.g. "56H 334000 6252000" or "MGA 55 690000 6050000").
 * Two plain positive numbers that look Australian ("33.86 151.21") are read as south and east.
 */
object Coords {
    fun parse(text: String): GpxPoint? {
        val t = text.trim().uppercase()
            .replace('′', '\'').replace('″', '"').replace("''", "\"").replace('’', '\'').replace('”', '"')
        if (t.isEmpty()) return null
        return parseGrid(t) ?: parseDegrees(t)
    }

    private val GRID = Regex("""^(?:MGA|UTM|ZONE|Z)?\s*(\d{1,2})\s*([C-HJ-NP-X])?[\s,]+(\d{5,6}(?:\.\d+)?)\s*(?:M?E)?[\s,]+(\d{6,7}(?:\.\d+)?)\s*(?:M?N)?$""")

    private fun parseGrid(t: String): GpxPoint? {
        val m = GRID.matchEntire(t.replace("MGA94", "MGA").replace("MGA2020", "MGA").trim()) ?: return null
        val zone = m.groupValues[1].toInt()
        if (zone !in 1..60) return null
        val band = m.groupValues[2]
        val south = band.isEmpty() || band[0] < 'N'
        val e = m.groupValues[3].toDouble()
        val n = m.groupValues[4].toDouble()
        if (e !in 100_000.0..900_000.0) return null
        return utmToLatLon(zone, south, e, n).takeIf { it.lat in -90.0..90.0 }
    }

    private fun parseDegrees(t: String): GpxPoint? {
        // Anything but numbers, hemisphere letters and degree marks means it isn't coordinates.
        val cleaned = t.replace("DEG", " ").replace(Regex("[°º'\":,;/]"), " ")
        if (Regex("[A-Z&&[^NSEW]]").containsMatchIn(cleaned)) return null
        val tokens = Regex("""-?\d+(?:\.\d+)?|[NSEW]""").findAll(cleaned).map { it.value }.toList()
        val nums = tokens.filter { it[0] != 'N' && it[0] != 'S' && it[0] != 'E' && it[0] != 'W' }
        val letters = tokens.filter { it.length == 1 && it[0] in "NSEW" }
        val groups: List<Pair<List<String>, Char?>> = when {
            letters.isEmpty() -> {
                if (nums.size !in setOf(2, 4, 6)) return null
                val h = nums.size / 2
                listOf(nums.take(h) to null, nums.drop(h) to null)
            }
            letters.size != 2 -> return null
            tokens.first().let { it.length == 1 && it[0] in "NSEW" } -> {
                // Prefix style: S 33 52 10 E 151 12 30
                val i = tokens.indexOf(letters[1]).let { if (it == 0) tokens.lastIndexOf(letters[1]) else it }
                listOf(tokens.subList(1, i) to letters[0][0], tokens.subList(i + 1, tokens.size) to letters[1][0])
            }
            else -> {
                // Suffix style: 33 52 10 S 151 12 30 E
                val i = tokens.indexOf(letters[0])
                if (tokens.last().let { !(it.length == 1 && it[0] in "NSEW") }) return null
                listOf(tokens.subList(0, i) to letters[0][0], tokens.subList(i + 1, tokens.size - 1) to letters[1][0])
            }
        }
        val values = groups.map { (g, hemi) ->
            if (g.isEmpty() || g.size > 3) return null
            val parts = g.map { it.toDouble() }
            if (parts.drop(1).any { it < 0 || it >= 60 }) return null
            val neg = parts[0] < 0 || g[0].startsWith("-")
            val v = abs(parts[0]) + parts.getOrElse(1) { 0.0 } / 60 + parts.getOrElse(2) { 0.0 } / 3600
            val signed = if (neg) -v else v
            Triple(if (hemi == 'S' || hemi == 'W') -abs(signed) else signed, hemi, g.size)
        }
        // Plain numbers need a decimal point or minutes, so "12 34" isn't read as a place.
        if (letters.isEmpty() && nums.size == 2 && nums.none { it.contains('.') }) return null
        var (a, ha) = values[0].let { it.first to it.second }
        var (b, hb) = values[1].let { it.first to it.second }
        if (ha == 'E' || ha == 'W' || hb == 'N' || hb == 'S') { val x = a; a = b; b = x; val y = ha; ha = hb; hb = y }
        if (ha == null && hb == null) {
            if (abs(a) > 90 && abs(b) <= 90) { val x = a; a = b; b = x }
            // Australia: "33.86 151.21" means 33.86 S.
            if (a > 0 && b > 0 && a in 9.0..45.0 && b in 110.0..160.0) a = -a
        }
        if (a !in -90.0..90.0 || b !in -180.0..180.0) return null
        return GpxPoint(a, b)
    }

    /** UTM / MGA (GRS80, which matches WGS84 to well under a metre) to latitude and longitude. */
    fun utmToLatLon(zone: Int, south: Boolean, easting: Double, northing: Double): GpxPoint {
        val a = 6378137.0
        val f = 1 / 298.257222101
        val k0 = 0.9996
        val e2 = f * (2 - f)
        val ep2 = e2 / (1 - e2)
        val x = easting - 500_000.0
        val y = if (south) northing - 10_000_000.0 else northing
        val m = y / k0
        val mu = m / (a * (1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2.pow(3) / 256))
        val e1 = (1 - sqrt(1 - e2)) / (1 + sqrt(1 - e2))
        val phi1 = mu + (3 * e1 / 2 - 27 * e1.pow(3) / 32) * sin(2 * mu) +
            (21 * e1 * e1 / 16 - 55 * e1.pow(4) / 32) * sin(4 * mu) +
            (151 * e1.pow(3) / 96) * sin(6 * mu) + (1097 * e1.pow(4) / 512) * sin(8 * mu)
        val sin1 = sin(phi1)
        val n1 = a / sqrt(1 - e2 * sin1 * sin1)
        val t1 = tan(phi1).pow(2)
        val c1 = ep2 * cos(phi1).pow(2)
        val r1 = a * (1 - e2) / (1 - e2 * sin1 * sin1).pow(1.5)
        val d = x / (n1 * k0)
        val lat = phi1 - (n1 * tan(phi1) / r1) * (d * d / 2 -
            (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * ep2) * d.pow(4) / 24 +
            (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * ep2 - 3 * c1 * c1) * d.pow(6) / 720)
        val lon = (d - (1 + 2 * t1 + c1) * d.pow(3) / 6 +
            (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * ep2 + 24 * t1 * t1) * d.pow(5) / 120) / cos(phi1)
        val lon0 = (zone - 1) * 6 - 180 + 3
        return GpxPoint(Math.toDegrees(lat), lon0 + Math.toDegrees(lon))
    }

    fun format(p: GpxPoint) = "%.5f, %.5f".format(java.util.Locale.ROOT, p.lat, p.lon)

    /** MGA / UTM grid reference for a point, e.g. "56H 334012 6252034". */
    fun toGrid(p: GpxPoint): String {
        val zone = ((p.lon + 180) / 6).toInt() + 1
        val bands = "CDEFGHJKLMNPQRSTUVWX"
        val band = bands[((p.lat + 80) / 8).toInt().coerceIn(0, bands.length - 1)]
        val a = 6378137.0
        val f = 1 / 298.257222101
        val k0 = 0.9996
        val e2 = f * (2 - f)
        val ep2 = e2 / (1 - e2)
        val lat = Math.toRadians(p.lat)
        val lon0 = Math.toRadians(((zone - 1) * 6 - 180 + 3).toDouble())
        val n = a / sqrt(1 - e2 * sin(lat).pow(2))
        val t = tan(lat).pow(2)
        val c = ep2 * cos(lat).pow(2)
        val aa = cos(lat) * (Math.toRadians(p.lon) - lon0)
        val m = a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2.pow(3) / 256) * lat -
            (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2.pow(3) / 1024) * sin(2 * lat) +
            (15 * e2 * e2 / 256 + 45 * e2.pow(3) / 1024) * sin(4 * lat) -
            (35 * e2.pow(3) / 3072) * sin(6 * lat))
        val easting = k0 * n * (aa + (1 - t + c) * aa.pow(3) / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * aa.pow(5) / 120) + 500_000
        var northing = k0 * (m + n * tan(lat) * (aa * aa / 2 + (5 - t + 9 * c + 4 * c * c) * aa.pow(4) / 24 +
            (61 - 58 * t + t * t + 600 * c - 330 * ep2) * aa.pow(6) / 720))
        if (p.lat < 0) northing += 10_000_000
        return "%d%c %06.0f %07.0f".format(java.util.Locale.ROOT, zone, band, easting, northing)
    }
}

/** Recent searches and favourite places, kept on the phone. */
class SavedPlaces(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("motonav_places", Context.MODE_PRIVATE)

    private fun read(key: String): List<SearchResult> = runCatching {
        val a = JSONArray(prefs.getString(key, "[]"))
        (0 until a.length()).map { SearchResult.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun write(key: String, list: List<SearchResult>) {
        prefs.edit().putString(key, JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun same(a: SearchResult, b: SearchResult) =
        a.name == b.name && abs(a.lat - b.lat) < 1e-4 && abs(a.lon - b.lon) < 1e-4

    fun recents() = read("recents")
    fun favourites() = read("favourites")

    fun addRecent(r: SearchResult): List<SearchResult> {
        val list = (listOf(r) + recents().filterNot { same(it, r) }).take(15)
        write("recents", list)
        return list
    }

    fun removeRecent(r: SearchResult): List<SearchResult> = recents().filterNot { same(it, r) }.also { write("recents", it) }
    fun clearRecents() = write("recents", emptyList())

    fun isFavourite(name: String, lat: Double, lon: Double) =
        favourites().any { it.name == name && abs(it.lat - lat) < 1e-4 && abs(it.lon - lon) < 1e-4 }

    fun toggleFavourite(r: SearchResult): Boolean {
        val list = favourites()
        val on = list.none { same(it, r) }
        write("favourites", if (on) list + r else list.filterNot { same(it, r) })
        return on
    }
}
