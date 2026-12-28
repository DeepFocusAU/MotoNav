package au.motonav.app

import android.graphics.BitmapFactory
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.ImageSource

// Our own vector overlays and the location puck sit above the base map; a GeoPDF image goes above the
// base map but below all of these, so tracks, routes, pins and the puck stay visible over it.
private val OVERLAY_PREFIXES = listOf("gpx-", "route", "rec-", "trip-", "search", "pin", "measure", "tracker")

/**
 * Draws the visible imported GeoPDFs on top of the base layer, and removes any that are no longer
 * shown. Call after every style load, and whenever the set of maps changes.
 */
fun Style.showGeoPdfs(maps: List<GeoPdfMap>) {
    val wanted = maps.map { it.sourceId }.toSet()
    // Drop GeoPDF layers/sources that shouldn't be there any more.
    layers.map { it.id }.filter { it.startsWith("geopdf-layer-") && it.removePrefix("geopdf-layer-").let { id -> "geopdf-$id" !in wanted } }
        .forEach { removeLayer(it) }
    sources.map { it.id }.filter { it.startsWith("geopdf-") && it !in wanted }
        .forEach { removeSource(it) }

    val anchor = layers.firstOrNull { l -> l.id.contains("location") || OVERLAY_PREFIXES.any { l.id.startsWith(it) } }?.id
    for (m in maps) {
        if (getLayer(m.layerId) != null) continue  // already shown
        val bmp = BitmapFactory.decodeFile(m.pngPath) ?: continue
        val quad = LatLngQuad(m.topLeft, m.topRight, m.bottomRight, m.bottomLeft)
        addSource(ImageSource(m.sourceId, quad, bmp))
        val layer = RasterLayer(m.layerId, m.sourceId).withProperties(
            PropertyFactory.rasterOpacity(1f),
            // Let the base map show through the white page margins a little less harshly.
            PropertyFactory.rasterFadeDuration(0f),
        )
        if (anchor != null) addLayerBelow(layer, anchor) else addLayer(layer)
    }
}

/** A box around every corner of these maps, for zooming to them. Null if there are none. */
fun geoPdfBounds(maps: List<GeoPdfMap>): LatLngBounds? {
    val pts = maps.flatMap { it.corners() }
    if (pts.isEmpty()) return null
    return LatLngBounds.Builder().includes(pts).build()
}
