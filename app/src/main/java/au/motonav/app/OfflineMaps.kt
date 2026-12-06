package au.motonav.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

data class SavedArea(
    val id: String,
    val name: String,
    val layer: String,
    val north: Double, val south: Double, val east: Double, val west: Double,
    val required: Long,
    val completed: Long,
    val bytes: Long,
) {
    val complete get() = completed >= required
}

/**
 * Saves map tiles for an area so it works with no signal.
 *
 * MapLibre's own offline downloader can't load a style from a local file, so we fetch the tiles
 * ourselves and put them into MapLibre's tile cache under their normal URLs, with a long expiry.
 * The live map then finds them there when there's no network.
 */
class OfflineMaps(private val ctx: Context) {
    private val om = OfflineManager.getInstance(ctx)
    private val index = File(ctx.filesDir, "offline-areas.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var job: Job? = null

    init {
        om.setMaximumAmbientCacheSize(CACHE_BYTES, object : OfflineManager.FileSourceCallback {
            override fun onSuccess() = Unit
            override fun onError(message: String) = Unit
        })
    }

    val downloading get() = job?.isActive == true

    fun estimateTiles(b: LatLngBounds, minZ: Int, maxZ: Int): Long =
        (minZ..maxZ).sumOf { z ->
            val (x0, x1, y0, y1) = range(b.latitudeNorth, b.latitudeSouth, b.longitudeEast, b.longitudeWest, z)
            (x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong()
        }

    fun list(): List<SavedArea> = runCatching {
        val a = JSONArray(index.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SavedArea(
                o.getString("id"), o.getString("name"), o.getString("layer"),
                o.getDouble("n"), o.getDouble("s"), o.getDouble("e"), o.getDouble("w"),
                o.getLong("required"), o.getLong("completed"), o.getLong("bytes"),
            )
        }
    }.getOrDefault(emptyList())

    private fun saveList(items: List<SavedArea>) {
        val a = JSONArray()
        items.forEach {
            a.put(
                JSONObject().put("id", it.id).put("name", it.name).put("layer", it.layer)
                    .put("n", it.north).put("s", it.south).put("e", it.east).put("w", it.west)
                    .put("required", it.required).put("completed", it.completed).put("bytes", it.bytes),
            )
        }
        index.writeText(a.toString())
    }

    private suspend fun update(area: SavedArea) = lock.withLock {
        saveList(list().map { if (it.id == area.id) area else it })
    }

    /** Starts (or resumes) downloading. [onProgress] is called on the main thread. */
    fun download(
        layer: BaseLayer,
        bounds: LatLngBounds,
        name: String,
        onProgress: (SavedArea) -> Unit,
    ): SavedArea {
        val area = SavedArea(
            UUID.randomUUID().toString(), name, layer.name,
            bounds.latitudeNorth, bounds.latitudeSouth, bounds.longitudeEast, bounds.longitudeWest,
            estimateTiles(bounds, MIN_ZOOM, MAX_ZOOM), 0, 0,
        )
        saveList(list() + area)
        run(area, onProgress)
        return area
    }

    fun resume(area: SavedArea, onProgress: (SavedArea) -> Unit) = run(area, onProgress)

    private fun run(start: SavedArea, onProgress: (SavedArea) -> Unit) {
        job?.cancel()
        val layer = BaseLayer.valueOf(start.layer)
        job = scope.launch {
            val done = AtomicLong(0)
            val bytes = AtomicLong(0)
            var area = start
            val far = System.currentTimeMillis() + 365L * 24 * 3600 * 1000
            val urls = sequence {
                for (z in MIN_ZOOM..MAX_ZOOM) {
                    val (x0, x1, y0, y1) = range(start.north, start.south, start.east, start.west, z)
                    for (x in x0..x1) for (y in y0..y1) {
                        yield(layer.tileUrl.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y"))
                    }
                }
            }.toList()
            // 4 parallel workers over the tile list.
            val workers = (0 until 4).map { w ->
                launch {
                    var i = w
                    while (i < urls.size && isActive) {
                        val data = fetch(urls[i])
                        if (data != null) {
                            om.putResourceWithUrl(urls[i], data, System.currentTimeMillis(), far, "", false)
                            bytes.addAndGet(data.size.toLong())
                        }
                        val n = done.incrementAndGet()
                        if (n % 25 == 0L || n == urls.size.toLong()) {
                            area = area.copy(completed = n, bytes = bytes.get(), required = urls.size.toLong())
                            update(area)
                            val snapshot = area
                            withContext(Dispatchers.Main) { onProgress(snapshot) }
                        }
                        i += 4
                    }
                }
            }
            workers.forEach { it.join() }
        }
    }

    private fun fetch(url: String): ByteArray? {
        repeat(3) {
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("User-Agent", "MotoNav/0.x (Android; offline map download)")
                if (c.responseCode == 200) return c.inputStream.use { it.readBytes() }
                if (c.responseCode == 404) return null
            }
        }
        return null
    }

    fun delete(area: SavedArea) {
        if (downloading) job?.cancel()
        saveList(list().filter { it.id != area.id })
        // Tiles stay in the cache until MapLibre evicts them; that's harmless.
    }

    private data class Range(val x0: Int, val x1: Int, val y0: Int, val y1: Int)

    private fun range(n: Double, s: Double, e: Double, w: Double, z: Int) =
        Range(lonToX(w, z), lonToX(e, z), latToY(n, z), latToY(s, z))

    companion object {
        const val MAX_TILES = 60_000L
        const val MIN_ZOOM = 8
        const val MAX_ZOOM = 15
        const val AVG_TILE_BYTES = 15_000L
        const val CACHE_BYTES = 4L * 1024 * 1024 * 1024

        private fun lonToX(lon: Double, z: Int) = floor((lon + 180) / 360 * 2.0.pow(z)).toInt()
        private fun latToY(lat: Double, z: Int): Int {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * 2.0.pow(z)).toInt()
        }
    }
}
