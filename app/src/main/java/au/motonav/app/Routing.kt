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
) {
    val track: GpxTrack get() = GpxTrack("Route (${profile.label})", points)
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
        withContext(Dispatchers.Default) {
            if (!available(ctx)) error("No routing data on this phone yet")
            val req = JSONObject()
                .put(
                    "locations",
                    JSONArray()
                        .put(JSONObject().put("lat", from.lat).put("lon", from.lon))
                        .put(JSONObject().put("lat", to.lat).put("lon", to.lon)),
                )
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
            parse(engine(ctx).routeRaw(req.toString()), profile)
        }

    private fun parse(json: String, profile: RouteProfile): RouteResult {
        val trip = JSONObject(json).getJSONObject("trip")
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
