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
)

/**
 * Downloads NSW Topo tiles in the background, with no prompts: the area you look at, and a
 * corridor along visible GPX tracks and the active route. Tiles go into MapLibre's tile cache
 * under their normal URLs with a one-year expiry, so the map shows them with no signal.
 */
class OfflineMaps(private val ctx: Context) {
    private val om = OfflineManager.getInstance(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val doneFile = File(ctx.filesDir, "offline-tiles.txt")
    private val done: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private val queue = ConcurrentLinkedDeque<Pair<String, String>>()  // tile key, label
    private val queuedKeys: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private var worker: Job? = null
    private val layer = BaseLayer.NSW_TOPO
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
            if (doneFile.exists()) doneFile.forEachLine { l -> if (l.isNotBlank()) done += l.substringBefore(' ') }
            savedBytes = prefs.getLong("offline_bytes", 0)
            publish()
        }
    }

    private var savedBytes = 0L
    private var sessionDone = 0
    private var current = ""

    /** The area on screen, zoom 8 to 15, if it is a sensible size. */
    fun enqueueView(b: LatLngBounds) {
        if (estimate(b) > MAX_VIEW_TILES) return
        for (z in MIN_ZOOM..MAX_ZOOM) {
            val x0 = lonToX(b.longitudeWest, z); val x1 = lonToX(b.longitudeEast, z)
            val y0 = latToY(b.latitudeNorth, z); val y1 = latToY(b.latitudeSouth, z)
            for (x in x0..x1) for (y in y0..y1) add("$z/$x/$y", "map view")
        }
        kick()
    }

    /** A corridor along a track: the tile under each point plus its neighbours, zoom 10 to 15. */
    fun enqueueTrack(points: List<GpxPoint>, label: String) {
        if (points.isEmpty()) return
        for (z in 10..MAX_ZOOM) {
            val keys = LinkedHashSet<String>()
            points.forEach { p ->
                val x = lonToX(p.lon, z); val y = latToY(p.lat, z)
                val r = if (z >= 14) 1 else 0
                for (dx in -r..r) for (dy in -r..r) keys += "$z/${x + dx}/${y + dy}"
            }
            keys.forEach { add(it, label) }
        }
        kick()
    }

    private fun add(key: String, label: String) {
        if (key in done || !queuedKeys.add(key)) return
        queue.add(key to label)
    }

    fun estimate(b: LatLngBounds): Long = (MIN_ZOOM..MAX_ZOOM).sumOf { z ->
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
            val far = System.currentTimeMillis() + 365L * 24 * 3600 * 1000
            while (isActive && queue.isNotEmpty()) {
                if (!canDownload()) { publish(); delay(15_000); continue }
                // Up to 4 tiles at a time.
                val batch = (0 until 4).mapNotNull { queue.poll() }
                val jobs = batch.map { (key, label) ->
                    launch {
                        current = label
                        val (z, x, y) = key.split('/')
                        val url = layer.tileUrl.replace("{z}", z).replace("{x}", x).replace("{y}", y)
                        val data = fetch(url)
                        if (data != null) {
                            om.putResourceWithUrl(url, data, System.currentTimeMillis(), far, "", false)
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
                if (sessionDone % 20 == 0) prefs.edit().putLong("offline_bytes", savedBytes).apply()
                publish()
            }
            prefs.edit().putLong("offline_bytes", savedBytes).apply()
            current = ""
            publish()
        }
    }

    private fun publish() {
        _status.value = OfflineStatus(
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
        savedBytes = 0; sessionDone = 0
        prefs.edit().putLong("offline_bytes", 0).apply()
        om.clearAmbientCache(object : OfflineManager.FileSourceCallback {
            override fun onSuccess() = Unit
            override fun onError(message: String) = Unit
        })
        publish()
    }

    companion object {
        const val MIN_ZOOM = 8
        const val MAX_ZOOM = 15
        const val MAX_VIEW_TILES = 20_000L
        const val CACHE_BYTES = 4L * 1024 * 1024 * 1024

        private fun lonToX(lon: Double, z: Int) = floor((lon + 180) / 360 * 2.0.pow(z)).toInt()
        private fun latToY(lat: Double, z: Int): Int {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * 2.0.pow(z)).toInt()
        }
    }
}
