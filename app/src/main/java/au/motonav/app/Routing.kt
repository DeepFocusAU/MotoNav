package au.motonav.app

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** ADV routing profiles, mapped onto Valhalla's motorcycle costing. */
enum class RouteProfile(val label: String, val useHighways: Double, val useTrails: Double, val useTolls: Double) {
    TAR("Tar", 0.5, 0.0, 0.5),
    GRAVEL("Gravel", 0.1, 0.5, 0.2),
    ADVENTURE("Adventure", 0.0, 1.0, 0.0),
}

data class Maneuver(
    val instruction: String,
    val verbal: String,
    val lengthKm: Double,
    val beginIndex: Int,
    val type: Int,
)

data class RouteResult(
    val points: List<GpxPoint>,
    val maneuvers: List<Maneuver>,
    val lengthKm: Double,
    val timeSec: Double,
    val profile: RouteProfile,
    /** Surface breakdown, when it could be worked out (offline, from the routing data). */
    val surface: RouteSurface? = null,
    /** Short tag for the route options list, e.g. "Fastest" or "Most dirt". */
    val tag: String = "",
    /** Main roads used, e.g. "via Bells Line of Road", from the longest stretches. */
    val via: String = "",
) {
    val track: GpxTrack get() = GpxTrack("Route (${profile.label})", points)
}

/** How much of a route is sealed, unsealed (gravel, dirt) and 4WD track, plus the dirt stretches to draw on the map. */
data class RouteSurface(
    val sealedKm: Double,
    val unsealedKm: Double,
    val trackKm: Double,
    val dirtLines: List<List<GpxPoint>>,
) {
    val totalKm get() = sealedKm + unsealedKm
    val dirtPercent get() = if (totalKm > 0) (100 * unsealedKm / totalKm).toInt() else 0
}

/**
 * Offline routing with Valhalla. Tiles live in a single tiles.tar in the app's external files
 * folder (Android/data/au.motonav.app/files/routing/tiles.tar), built by the "Routing tiles" CI job.
 */
object Router {
    private var engine: Valhalla? = null

    fun tilesFile(ctx: Context) = File(ctx.getExternalFilesDir("routing"), "tiles.tar")
    fun available(ctx: Context) = tilesFile(ctx).let { it.exists() && it.length() > 0 }

    private fun engine(ctx: Context): Valhalla =
        engine ?: Valhalla(ctx, config(ctx)).also { engine = it }

    /** Valhalla's motorcycle limit is 500 km; raise it to 5,000 km (the car limit) for long rides. */
    private fun config(ctx: Context) = ValhallaConfigFactory.usingTileExtract(tilesFile(ctx).absolutePath).let { c ->
        val limits = c.serviceLimits ?: return@let c
        val moto = limits.motorcycle ?: com.valhalla.config.models.ServiceLimitsBicycle()
        c.copy(serviceLimits = limits.copy(motorcycle = moto.copy(maxDistance = 5_000_000)))
    }

    /** Turn a Valhalla error into something a rider can act on. */
    fun friendlyError(t: Throwable): String {
        val m = t.message ?: ""
        val code = Regex("""code=(\d+)""").find(m)?.groupValues?.get(1)?.toIntOrNull()
        return when (code) {
            154 -> "That's too far to route in one go. Add a stop on the way."
            170, 442 -> "No road connects those two points (a ferry or closed road may be needed)."
            171 -> "No road found near that point. Try a point on a road."
            null -> if (m.contains("No routing data")) m else "Couldn't find a route."
            else -> "Couldn't find a route (Valhalla error $code)."
        }
    }

    suspend fun route(ctx: Context, from: GpxPoint, to: GpxPoint, profile: RouteProfile): RouteResult =
        routeVia(ctx, listOf(from, to), profile)

    /** A route through [stops] (start, any stops on the way, destination). */
    suspend fun routeVia(ctx: Context, stops: List<GpxPoint>, profile: RouteProfile): RouteResult =
        withContext(Dispatchers.Default) {
            if (!available(ctx)) error("No routing data on this phone yet")
            parse(JSONObject(engine(ctx).routeRaw(request(stops, profile, 0).toString())).getJSONObject("trip"), profile)
        }

    /**
     * Route options to [stops]: the best route for [profile] plus up to two different ways there
     * (Valhalla alternates; only for a plain A to B), each with its surface breakdown, tagged
     * "Fastest", "Shortest" or "Most dirt".
     */
    suspend fun options(ctx: Context, stops: List<GpxPoint>, profile: RouteProfile): List<RouteResult> =
        withContext(Dispatchers.Default) {
            if (!available(ctx)) error("No routing data on this phone yet")
            val e = engine(ctx)
            val alts = if (stops.size == 2) 2 else 0
            val json = JSONObject(e.routeRaw(request(stops, profile, alts).toString()))
            val trips = mutableListOf(json.getJSONObject("trip"))
            json.optJSONArray("alternates")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).optJSONObject("trip")?.let { trips += it } }
            val routes = trips.map { trip ->
                val r = parse(trip, profile)
                r.copy(surface = runCatching { surface(e, trip) }.getOrNull(), via = via(trip))
            }
                // Drop near-duplicates (within 2% on both distance and time).
                .fold(mutableListOf<RouteResult>()) { acc, r ->
                    if (acc.none { kotlin.math.abs(it.lengthKm - r.lengthKm) < 0.02 * r.lengthKm && kotlin.math.abs(it.timeSec - r.timeSec) < 0.02 * r.timeSec }) acc += r
                    acc
                }
            tagged(routes)
        }

    private fun tagged(routes: List<RouteResult>): List<RouteResult> {
        if (routes.size < 2) return routes.map { it.copy(tag = "Best") }
        val fastest = routes.minByOrNull { it.timeSec }
        val shortest = routes.minByOrNull { it.lengthKm }
        val dirtiest = routes.filter { (it.surface?.unsealedKm ?: 0.0) > 1 }.maxByOrNull { it.surface?.dirtPercent ?: 0 }
        return routes.map { r ->
            r.copy(tag = when {
                r === fastest -> "Fastest"
                r === dirtiest -> "Most dirt"
                r === shortest -> "Shortest"
                else -> "Alternative"
            })
        }
    }

    private fun request(stops: List<GpxPoint>, profile: RouteProfile, alternates: Int) = JSONObject()
        .put("locations", JSONArray().apply {
            stops.forEachIndexed { i, p ->
                put(JSONObject().put("lat", p.lat).put("lon", p.lon)
                    .put("type", if (i == 0 || i == stops.lastIndex) "break" else "through"))
            }
        })
        .put("costing", "motorcycle")
        .put(
            "costing_options",
            JSONObject().put(
                "motorcycle",
                JSONObject()
                    .put("use_highways", profile.useHighways)
                    .put("use_trails", profile.useTrails)
                    .put("use_tolls", profile.useTolls),
            ),
        )
        .put("units", "kilometers")
        .put("language", "en-AU")
        .apply { if (alternates > 0) put("alternates", alternates) }

    /** The two longest named roads on the trip, for "via ..." in the route list. */
    private fun via(trip: JSONObject): String {
        val byName = mutableMapOf<String, Double>()
        val legs = trip.getJSONArray("legs")
        for (l in 0 until legs.length()) {
            val ms = legs.getJSONObject(l).getJSONArray("maneuvers")
            for (i in 0 until ms.length()) {
                val m = ms.getJSONObject(i)
                val names = m.optJSONArray("street_names") ?: continue
                if (names.length() == 0) continue
                val n = names.getString(0)
                byName[n] = (byName[n] ?: 0.0) + m.optDouble("length", 0.0)
            }
        }
        val top = byName.entries.sortedByDescending { it.value }.take(2).map { it.key }
        return if (top.isEmpty()) "" else "via " + top.joinToString(" and ")
    }

    /**
     * Surface along the trip from Valhalla's own map data (trace_attributes, edge by edge along the
     * route's shape): sealed, unsealed (Valhalla's "unpaved") and 4WD track (road use "track").
     */
    private fun surface(e: Valhalla, trip: JSONObject): RouteSurface {
        var sealed = 0.0; var unsealed = 0.0; var track = 0.0
        val dirt = mutableListOf<List<GpxPoint>>()
        val legs = trip.getJSONArray("legs")
        for (l in 0 until legs.length()) {
            val shape = legs.getJSONObject(l).getString("shape")
            val req = JSONObject()
                .put("encoded_polyline", shape)
                .put("shape_match", "edge_walk")
                .put("costing", "motorcycle")
                .put("units", "kilometers")
                .put("filters", JSONObject()
                    .put("attributes", JSONArray(listOf("edge.length", "edge.unpaved", "edge.use", "edge.surface",
                        "edge.begin_shape_index", "edge.end_shape_index", "shape")))
                    .put("action", "include"))
            val res = JSONObject(e.traceAttributesRaw(req.toString()))
            val pts = res.optString("shape").takeIf { it.isNotEmpty() }?.let { decodePolyline6(it) } ?: decodePolyline6(shape)
            val edges = res.optJSONArray("edges") ?: continue
            var run: MutableList<GpxPoint>? = null
            for (i in 0 until edges.length()) {
                val ed = edges.getJSONObject(i)
                val len = ed.optDouble("length", 0.0)
                val isTrack = ed.optString("use") == "track"
                val surf = ed.optString("surface")
                val rough = ed.optBoolean("unpaved", false) || isTrack ||
                    surf in setOf("compacted", "gravel", "dirt", "path", "impassable")
                if (rough) unsealed += len else sealed += len
                if (isTrack) track += len
                val b = ed.optInt("begin_shape_index", -1)
                val en = ed.optInt("end_shape_index", -1)
                if (rough && b >= 0 && en > b && en < pts.size) {
                    val seg = pts.subList(b, en + 1)
                    if (run != null && run.last() == seg.first()) run.addAll(seg.drop(1)) else { run = seg.toMutableList(); dirt += run }
                } else run = null
            }
        }
        return RouteSurface(sealed, unsealed, track, dirt)
    }

    private fun parse(trip: JSONObject, profile: RouteProfile): RouteResult {
        val legs = trip.getJSONArray("legs")
        val points = mutableListOf<GpxPoint>()
        val maneuvers = mutableListOf<Maneuver>()
        for (l in 0 until legs.length()) {
            val leg = legs.getJSONObject(l)
            val offset = points.size
            points += decodePolyline6(leg.getString("shape"))
            val ms = leg.getJSONArray("maneuvers")
            for (i in 0 until ms.length()) {
                val m = ms.getJSONObject(i)
                maneuvers += Maneuver(
                    instruction = m.optString("instruction"),
                    verbal = m.optString("verbal_pre_transition_instruction", m.optString("instruction")),
                    lengthKm = m.optDouble("length", 0.0),
                    beginIndex = offset + m.optInt("begin_shape_index", 0),
                    type = m.optInt("type", 0),
                )
            }
        }
        val summary = trip.getJSONObject("summary")
        return RouteResult(points, maneuvers, summary.optDouble("length"), summary.optDouble("time"), profile)
    }

    /** Valhalla shapes are Google polylines with 6 decimal places. */
    fun decodePolyline6(s: String): List<GpxPoint> {
        val out = ArrayList<GpxPoint>()
        var i = 0; var lat = 0L; var lon = 0L
        while (i < s.length) {
            for (k in 0..1) {
                var shift = 0; var result = 0L
                while (true) {
                    val b = s[i++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                    if (b < 0x20) break
                }
                val d = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                if (k == 0) lat += d else lon += d
            }
            out += GpxPoint(lat / 1e6, lon / 1e6)
        }
        return out
    }
}
