package au.motonav.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

data class OfflineStatus(
    val active: Boolean = false,
    val paused: Boolean = false,
    val waitingForWifi: Boolean = false,
    val queued: Int = 0,
    val doneThisSession: Int = 0,
    val savedTiles: Int = 0,
    val savedBytes: Long = 0,
    val current: String = "",
    val areas: List<OfflineArea> = emptyList(),
)

/** An area the user chose to download in full. [doneTiles] counts tiles already saved. */
data class OfflineArea(
    val name: String,
    val layer: BaseLayer,
    val west: Double, val south: Double, val east: Double, val north: Double,
    val tiles: Int,
    val doneTiles: Int = 0,
)

/**
 * Offline maps. Every tile you view is kept in MapLibre's cache (up to 4 GB) and used again with no
 * signal; anything not saved is fetched live. On top of that, for layers whose providers allow bulk
 * downloads, this:
 * - downloads in the background with no prompts: the area you look at, and a corridor along visible
 *   tracks and the active route;
 * - downloads whole areas the user picks (Settings > Download maps), at the layer's full resolution.
 * Tiles go into the cache under their normal URLs with a one-year expiry.
 */
class OfflineMaps(private val ctx: Context) {
    private val om = OfflineManager.getInstance(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val doneFile = File(ctx.filesDir, "offline-tiles-v2.txt")  // v1 tiles went where the map never read them
    private val done: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private val queue = ConcurrentLinkedDeque<Pair<String, String>>()  // tile key (LAYER/z/x/y), label
    private val queuedKeys: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private var worker: Job? = null
    private val prefs = ctx.getSharedPreferences("motonav", Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(OfflineStatus())
    val status: StateFlow<OfflineStatus> = _status

    var wifiOnly: Boolean
        get() = prefs.getBoolean("offline_wifi_only", true)
        set(v) { prefs.edit().putBoolean("offline_wifi_only", v).apply(); kick() }

    var paused: Boolean
        get() = prefs.getBoolean("offline_paused", false)
        set(v) { prefs.edit().putBoolean("offline_paused", v).apply(); kick() }

    init {
        om.setMaximumAmbientCacheSize(CACHE_BYTES, object : OfflineManager.FileSourceCallback {
            override fun onSuccess() = Unit
            override fun onError(message: String) = Unit
        })
        scope.launch {
            if (doneFile.exists()) doneFile.forEachLine { l ->
                val k = l.substringBefore(' ').trim()
                if (k.isNotBlank()) done += k
            }
            File(ctx.filesDir, "offline-tiles.txt").delete()
            areas = loadAreas()
            savedBytes = prefs.getLong("offline_bytes_v2", 0)
            publish()
        }
    }

    private var savedBytes = 0L
    private var sessionDone = 0
    private var current = ""

    private var areas: List<OfflineArea> = emptyList()

    /** The area on screen, zoom 8 to 15 (or the layer's limit), if it is a sensible size. */
    fun enqueueView(b: LatLngBounds, layer: BaseLayer, zoom: Int) {
        if (!layer.bulkOk) return
        // Only the latest view, one or two zooms deeper than shown, and only a screenful's worth:
        // panning around must never pile up a huge queue.
        cancel(VIEW_LABEL)
        val top = minOf(layer.maxZoom, zoom + 2)
        val from = maxOf(MIN_ZOOM, zoom)
        if (from > top || estimate(b, from, top) > MAX_VIEW_TILES) return
        for (z in from..top) eachTile(b, z) { x, y -> add(tileLayer(layer, z), z, x, y, VIEW_LABEL) }
        kick()
    }

    /** Drop everything still waiting under [label] (tiles already saved are kept). */
    fun cancel(label: String) {
        val gone = queue.filter { it.second == label }
        if (gone.isEmpty()) return
        queue.removeAll(gone.toSet())
        gone.forEach { queuedKeys -= it.first }
        publish()
    }

    /** A corridor along a track: the tile under each point plus its neighbours, zoom 10 to 15. */
    fun enqueueTrack(points: List<GpxPoint>, label: String, layer: BaseLayer) {
        if (points.isEmpty() || !layer.bulkOk) return
        for (z in 10..minOf(MAX_ZOOM, layer.maxZoom)) {
            val keys = LinkedHashSet<Pair<Int, Int>>()
            points.filter { layer.covers(it.lat, it.lon) }.forEach { p ->
                val x = lonToX(p.lon, z); val y = latToY(p.lat, z)
                val r = if (z >= 14) 1 else 0
                for (dx in -r..r) for (dy in -r..r) keys += (x + dx) to (y + dy)
            }
            keys.forEach { (x, y) -> add(tileLayer(layer, z), z, x, y, label) }
        }
        kick()
    }

    /**
     * Every tile within [radiusM] of a route, at full resolution, for the topo layers that allow
     * bulk downloads. Where [layer] can't be bulk-downloaded (OpenTopoMap, OSM), the best allowed
     * topo is saved instead: the state layer where it covers, otherwise Australia Topo.
     * Returns the number of tiles queued.
     */
    suspend fun enqueueCorridor(points: List<GpxPoint>, label: String, layer: BaseLayer, radiusM: Double = 5000.0): Int =
        kotlinx.coroutines.withContext(Dispatchers.Default) {
            if (points.size < 2) return@withContext 0
            // Each tile remembers how far along the route it is first needed, so the download can run
            // from the start of the route to the end, every zoom of one stretch before the next.
            val firstSeen = HashMap<String, Double>()
            val dLat = radiusM / 111_320.0
            for (z in CORRIDOR_MIN_ZOOM..MAX_CORRIDOR_ZOOM) {
                val n = 2.0.pow(z)
                val midLat = points[points.size / 2].lat
                val tileM = 40_075_016.0 * cos(midLat * PI / 180) / n
                val step = minOf(tileM, radiusM)
                var along = 0.0
                for (i in 0 until points.size - 1) {
                    val a = points[i]; val b = points[i + 1]
                    val d = TrackSimulator.distanceM(a, b)
                    val parts = maxOf(1, kotlin.math.ceil(d / step).toInt())
                    for (k in 0..parts) {
                        val f = k.toDouble() / parts
                        val lat = a.lat + (b.lat - a.lat) * f
                        val lon = a.lon + (b.lon - a.lon) * f
                        val dLon = radiusM / (111_320.0 * cos(lat * PI / 180))
                        val x0 = lonToX(lon - dLon, z); val x1 = lonToX(lon + dLon, z)
                        val y0 = latToY(lat + dLat, z); val y1 = latToY(lat - dLat, z)
                        for (x in x0..x1) for (y in y0..y1) {
                            val tLon = (x + 0.5) / n * 360 - 180
                            val tLat = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * (y + 0.5) / n))))
                            val l = corridorLayer(layer, z, tLat, tLon) ?: continue
                            firstSeen.putIfAbsent("${l.name}/$z/$x/$y", along + d * f)
                        }
                    }
                    along += d
                }
                if (firstSeen.size > MAX_AREA_TILES) break  // stop adding finer zooms past the cap
            }
            // 2 km stretches in route order; within a stretch, overview zooms first.
            val ordered = firstSeen.entries.sortedWith(
                compareBy<Map.Entry<String, Double>>({ (it.value / 2000).toInt() }, { it.key.split('/')[1].toInt() })
            )
            // Ahead of anything else waiting (even if already queued), first stretch first.
            ordered.asReversed().forEach { (k, _) ->
                if (k !in done) { queuedKeys += k; queue.addFirst(k to label) }
            }
            kick()
            firstSeen.size
        }

    /** Which bulk-downloadable topo to save for a tile on a route corridor, or null for none. */
    private fun corridorLayer(layer: BaseLayer, z: Int, lat: Double, lon: Double): BaseLayer? {
        val candidates = if (layer.bulkOk && layer != BaseLayer.AUS_TOPO) listOf(layer)
        else listOf(BaseLayer.NSW_TOPO, BaseLayer.QLD_TOPO, BaseLayer.TAS_TOPO)
        candidates.firstOrNull { it.covers(lat, lon) && z >= it.minZoom && z <= it.maxZoom }?.let { return it }
        return if (z <= BaseLayer.AUS_TOPO.maxZoom) BaseLayer.AUS_TOPO else null
    }

    /** Download a whole area at full resolution (zoom 6 up to the layer's most detailed zoom). */
    fun downloadArea(b: LatLngBounds, layer: BaseLayer, name: String): Boolean {
        if (!layer.bulkOk) return false
        val n = estimateArea(b, layer)
        if (n > MAX_AREA_TILES) return false
        val area = OfflineArea(name, layer, b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth, n.toInt())
        areas = listOf(area) + areas
        saveAreas()
        for (z in AREA_MIN_ZOOM..layer.maxZoom) eachTile(b, z) { x, y -> add(tileLayer(layer, z), z, x, y, name) }
        kick()
        return true
    }

    /** List an area saved some other way (MotoNav Topo vector tiles) under Downloaded areas. */
    fun recordArea(b: LatLngBounds, layer: BaseLayer, name: String, tiles: Int) {
        areas = listOf(OfflineArea(name, layer, b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth, tiles)) + areas
        saveAreas()
        publish()
    }

    fun estimateArea(b: LatLngBounds, layer: BaseLayer): Long = estimate(b, AREA_MIN_ZOOM, layer.maxZoom)

    fun deleteArea(a: OfflineArea) {
        areas = areas.filter { it != a && !(it.name == a.name && it.west == a.west && it.north == a.north) }
        saveAreas()
        publish()
    }

    /** Below a state layer's first zoom the map shows national topo, so that is what gets saved there. */
    private fun tileLayer(layer: BaseLayer, z: Int): BaseLayer =
        if (z < layer.minZoom) BaseLayer.AUS_TOPO else layer

    private fun eachTile(b: LatLngBounds, z: Int, f: (Int, Int) -> Unit) {
        val x0 = lonToX(b.longitudeWest, z); val x1 = lonToX(b.longitudeEast, z)
        val y0 = latToY(b.latitudeNorth, z); val y1 = latToY(b.latitudeSouth, z)
        for (x in x0..x1) for (y in y0..y1) f(x, y)
    }

    private fun areaDone(a: OfflineArea): Int {
        if (a.layer == BaseLayer.VECTOR_TOPO) return a.tiles // recorded only once fully saved
        var n = 0
        val b = LatLngBounds.from(a.north, a.east, a.south, a.west)
        for (z in AREA_MIN_ZOOM..a.layer.maxZoom) eachTile(b, z) { x, y -> if ("${tileLayer(a.layer, z).name}/$z/$x/$y" in done) n++ }
        return n
    }

    private fun loadAreas(): List<OfflineArea> = runCatching {
        val arr = org.json.JSONArray(prefs.getString("offline_areas", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val layer = BaseLayer.entries.firstOrNull { it.name == o.getString("layer") } ?: return@mapNotNull null
            OfflineArea(o.getString("name"), layer, o.getDouble("w"), o.getDouble("s"), o.getDouble("e"), o.getDouble("n"), o.getInt("tiles"))
        }
    }.getOrDefault(emptyList())

    private fun saveAreas() {
        val arr = org.json.JSONArray()
        areas.forEach { a ->
            arr.put(org.json.JSONObject().put("name", a.name).put("layer", a.layer.name)
                .put("w", a.west).put("s", a.south).put("e", a.east).put("n", a.north).put("tiles", a.tiles))
        }
        prefs.edit().putString("offline_areas", arr.toString()).apply()
    }

    private fun add(layer: BaseLayer, z: Int, x: Int, y: Int, label: String) {
        val key = "${layer.name}/$z/$x/$y"
        if (key in done || !queuedKeys.add(key)) return
        queue.add(key to label)
    }

    private fun estimate(b: LatLngBounds, minZ: Int, maxZ: Int): Long = (minZ..maxZ).sumOf { z ->
        (lonToX(b.longitudeEast, z) - lonToX(b.longitudeWest, z) + 1).toLong() *
            (latToY(b.latitudeSouth, z) - latToY(b.latitudeNorth, z) + 1).toLong()
    }

    private fun canDownload(): Boolean {
        if (paused) return false
        if (!wifiOnly) return true
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun kick() {
        publish()
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (isActive && queue.isNotEmpty()) {
                if (!canDownload()) { publish(); delay(15_000); continue }
                // Up to 6 tiles at a time.
                val batch = (0 until 6).mapNotNull { queue.poll() }
                val jobs = batch.map { (key, label) ->
                    launch {
                        if (key in done) return@launch  // queued twice (a route moved it to the front)
                        current = label
                        val (ln, z, x, y) = key.split('/')
                        val layer = BaseLayer.valueOf(ln)
                        val url = layer.tileUrl.replace("{z}", z).replace("{x}", x).replace("{y}", y)
                        val data = fetch(url)
                        if (data != null) {
                            TileStore.save(layer, z.toInt(), x.toInt(), y.toInt(), data)
                            synchronized(this@OfflineMaps) {
                                savedBytes += data.size
                                sessionDone++
                                done += key
                                doneFile.appendText("$key\n")
                            }
                        }
                        queuedKeys -= key
                    }
                }
                jobs.forEach { it.join() }
                if (sessionDone % 20 == 0) prefs.edit().putLong("offline_bytes_v2", savedBytes).apply()
                publish()
            }
            prefs.edit().putLong("offline_bytes_v2", savedBytes).apply()
            current = ""
            publish()
        }
    }

    private var lastAreaCount = 0L

    private fun publish() {
        // Recount area progress now and then (it walks every tile key of each area).
        val now = System.currentTimeMillis()
        val withProgress = if (now - lastAreaCount > 3000 || queue.isEmpty()) {
            lastAreaCount = now
            areas.map { it.copy(doneTiles = areaDone(it)) }.also { areas = it }
        } else areas
        _status.value = OfflineStatus(
            areas = withProgress,
            active = worker?.isActive == true && queue.isNotEmpty() && canDownloadQuiet(),
            paused = paused,
            waitingForWifi = queue.isNotEmpty() && !paused && !canDownloadQuiet(),
            queued = queue.size,
            doneThisSession = sessionDone,
            savedTiles = done.size,
            savedBytes = savedBytes,
            current = current,
        )
    }

    private fun canDownloadQuiet() = runCatching { canDownload() }.getOrDefault(false)

    private fun fetch(url: String): ByteArray? {
        repeat(3) { attempt ->
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("User-Agent", "MotoNav/0.x (Android; offline map download)")
                when (c.responseCode) {
                    200 -> return c.inputStream.use { it.readBytes() }
                    404 -> return null
                }
            }
            Thread.sleep(1000L * (attempt + 1))
        }
        return null
    }

    fun clearSaved() {
        queue.clear(); queuedKeys.clear(); done.clear()
        doneFile.delete()
        TileStore.clear()
        savedBytes = 0; sessionDone = 0
        prefs.edit().putLong("offline_bytes_v2", 0).apply()
        om.clearAmbientCache(object : OfflineManager.FileSourceCallback {
            override fun onSuccess() = Unit
            override fun onError(message: String) = Unit
        })
        publish()
    }

    companion object {
        const val MIN_ZOOM = 8
        const val MAX_ZOOM = 15
        const val MAX_VIEW_TILES = 600L
        const val VIEW_LABEL = "map view"
        const val AREA_MIN_ZOOM = 6
        const val CORRIDOR_MIN_ZOOM = 6
        const val MAX_CORRIDOR_ZOOM = 16
        /** About 2.5 to 5 GB at typical topo tile sizes. */
        const val MAX_AREA_TILES = 150_000L
        const val AVG_TILE_BYTES = 25_000L
        const val CACHE_BYTES = 4L * 1024 * 1024 * 1024

        private fun lonToX(lon: Double, z: Int) = floor((lon + 180) / 360 * 2.0.pow(z)).toInt()
        private fun latToY(lat: Double, z: Int): Int {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * 2.0.pow(z)).toInt()
        }
    }
}
