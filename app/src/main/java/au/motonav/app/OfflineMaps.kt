package au.motonav.app

import android.content.Context
import org.json.JSONObject
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.io.File
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

data class SavedArea(
    val region: OfflineRegion,
    val name: String,
    val layer: String,
    val completed: Long,
    val required: Long,
    val bytes: Long,
    val complete: Boolean,
)

/**
 * Saves map tiles for an area so it works with no signal. Uses MapLibre's offline database,
 * so the normal map reads the saved tiles automatically.
 */
class OfflineMaps(private val ctx: Context) {
    private val om = OfflineManager.getInstance(ctx).apply { setOfflineMapboxTileCountLimit(MAX_TILES) }

    /** The offline database keys tiles by URL, so the style only has to match the live one. */
    private fun styleUrl(layer: BaseLayer): String {
        val f = File(ctx.filesDir, "styles/${layer.name}.json")
        f.parentFile?.mkdirs()
        f.writeText(layer.styleJson())
        return "file://" + f.absolutePath
    }

    fun estimateTiles(b: LatLngBounds, minZ: Int, maxZ: Int): Long =
        (minZ..maxZ).sumOf { z ->
            val x0 = lonToX(b.longitudeWest, z); val x1 = lonToX(b.longitudeEast, z)
            val y0 = latToY(b.latitudeNorth, z); val y1 = latToY(b.latitudeSouth, z)
            (x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong()
        }

    fun download(
        layer: BaseLayer,
        bounds: LatLngBounds,
        minZ: Int,
        maxZ: Int,
        name: String,
        onProgress: (done: Long, required: Long, bytes: Long, complete: Boolean) -> Unit,
        onError: (String) -> Unit,
    ) {
        val def = OfflineTilePyramidRegionDefinition(
            styleUrl(layer), bounds, minZ.toDouble(), maxZ.toDouble(), ctx.resources.displayMetrics.density,
        )
        val meta = JSONObject().put("name", name).put("layer", layer.name).toString().toByteArray()
        om.createOfflineRegion(def, meta, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        onProgress(status.completedResourceCount, status.requiredResourceCount, status.completedResourceSize, status.isComplete)
                        if (status.isComplete) offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                    override fun onError(error: OfflineRegionError) {
                        // Individual tile failures are retried by MapLibre; report but keep going.
                        onError(error.message)
                    }
                    override fun mapboxTileCountLimitExceeded(limit: Long) {
                        onError("Area too big (over $limit tiles). Zoom in and try again.")
                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                })
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }
            override fun onError(error: String) = onError(error)
        })
    }

    fun list(onResult: (List<SavedArea>) -> Unit) {
        om.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val regions = offlineRegions?.toList().orEmpty()
                if (regions.isEmpty()) { onResult(emptyList()); return }
                val out = arrayOfNulls<SavedArea>(regions.size)
                var pending = regions.size
                regions.forEachIndexed { i, r ->
                    val meta = runCatching { JSONObject(String(r.metadata)) }.getOrNull()
                    val name = meta?.optString("name") ?: "Area ${r.id}"
                    val layer = meta?.optString("layer") ?: ""
                    r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: OfflineRegionStatus?) {
                            out[i] = SavedArea(
                                r, name, layer,
                                status?.completedResourceCount ?: 0, status?.requiredResourceCount ?: 0,
                                status?.completedResourceSize ?: 0, status?.isComplete ?: false,
                            )
                            if (--pending == 0) onResult(out.filterNotNull())
                        }
                        override fun onError(error: String?) {
                            out[i] = SavedArea(r, name, layer, 0, 0, 0, false)
                            if (--pending == 0) onResult(out.filterNotNull())
                        }
                    })
                }
            }
            override fun onError(error: String) = onResult(emptyList())
        })
    }

    fun resume(area: SavedArea) = area.region.setDownloadState(OfflineRegion.STATE_ACTIVE)

    fun delete(area: SavedArea, done: () -> Unit) {
        area.region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = done()
            override fun onError(error: String) = done()
        })
    }

    companion object {
        const val MAX_TILES = 60_000L
        const val MIN_ZOOM = 8
        const val MAX_ZOOM = 15
        /** Rough average size of a NSW topo tile, for the download estimate. */
        const val AVG_TILE_BYTES = 15_000L

        private fun lonToX(lon: Double, z: Int) = floor((lon + 180) / 360 * 2.0.pow(z)).toInt()
        private fun latToY(lat: Double, z: Int): Int {
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return floor((1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2 * 2.0.pow(z)).toInt()
        }
    }
}
