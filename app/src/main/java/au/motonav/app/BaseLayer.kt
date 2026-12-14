package au.motonav.app

/**
 * Base map layers for the spike. These are ONLINE tile services, used only to
 * compare how each map reads on the phone. Offline PMTiles packs replace them
 * in the next milestone (see docs/PLAN.md).
 */
enum class BaseLayer(
    val label: String,
    val tileUrl: String,
    val maxZoom: Int,
    val attribution: String,
    /** Whether the provider allows downloading tiles in bulk for offline use. */
    val bulkOk: Boolean,
    /** Area the layer covers (west, south, east, north); tiles are only asked for inside it. */
    val bounds: DoubleArray,
    val note: String,
    /** Below this zoom the layer isn't drawn (state topo turns to speckle when zoomed far out). */
    val minZoom: Int = 0,
) {
    VECTOR_TOPO(
        label = "MotoNav Topo",
        // Not used to fetch tiles (the vector style in VectorTopo.kt has its own sources); kept so
        // TileStore's URL matching has a pattern that never matches a raster request.
        tileUrl = "https://tiles.openfreemap.org/planet/{z}/{x}/{y}.pbf",
        maxZoom = 14,
        attribution = "© OpenStreetMap contributors · OpenMapTiles · OpenFreeMap · Terrain Tiles",
        // Downloads go through VectorTopo.download (OpenFreeMap rule: 3,000 tiles / 50 MB each), not the bulk queue.
        bulkOk = false,
        bounds = doubleArrayOf(-180.0, -85.0, 180.0, 85.0),
        note = "Modern topo: dirt roads, 4WD tracks, fuel, hillshade, contours. Kept as you view it.",
    ),
    AUS_TOPO(
        label = "Australia Topo (Geoscience Australia)",
        tileUrl = "https://services.ga.gov.au/gis/rest/services/Topographic_Base_Map/MapServer/tile/{z}/{y}/{x}",
        maxZoom = 13,
        attribution = "© Commonwealth of Australia (Geoscience Australia), CC BY 4.0",
        bulkOk = true,
        bounds = doubleArrayOf(112.9, -43.7, 153.7, -9.1),
        note = "All of Australia, 1:250k detail. Free to download.",
    ),
    NSW_TOPO(
        label = "NSW Topo",
        // NSW Spatial Services cached topographic map (Web Mercator, 256 px tiles).
        tileUrl = "https://maps.six.nsw.gov.au/arcgis/rest/services/sixmaps/LPITopoMap/MapServer/tile/{z}/{y}/{x}",
        maxZoom = 16,
        attribution = "© State of New South Wales (Spatial Services), CC BY 4.0",
        bulkOk = true,
        bounds = doubleArrayOf(140.99, -37.51, 153.64, -28.15),
        note = "NSW only, full topo detail. Free to download.",
        // The NSW overview tiles (z<12) are a coloured speckle; show national topo there instead.
        minZoom = 12,
    ),
    QLD_TOPO(
        label = "QLD Topo",
        tileUrl = "https://spatial-gis.information.qld.gov.au/arcgis/rest/services/Basemaps/QldMap_Topo/MapServer/tile/{z}/{y}/{x}",
        maxZoom = 16,
        attribution = "© State of Queensland, CC BY 4.0",
        bulkOk = true,
        bounds = doubleArrayOf(137.99, -29.18, 153.56, -9.14),
        note = "Queensland only, full topo detail. Free to download.",
    ),
    TAS_TOPO(
        label = "Tasmania Topo (theLIST)",
        tileUrl = "https://services.thelist.tas.gov.au/arcgis/rest/services/Basemaps/Topographic/MapServer/tile/{z}/{y}/{x}",
        maxZoom = 16,
        attribution = "© State of Tasmania (theLIST)",
        bulkOk = true,
        bounds = doubleArrayOf(143.8, -43.7, 148.5, -39.5),
        note = "Tasmania only, full topo detail.",
    ),
    OPEN_TOPO(
        label = "OSM Topo (OpenTopoMap)",
        tileUrl = "https://tile.opentopomap.org/{z}/{x}/{y}.png",
        maxZoom = 17,
        attribution = "© OpenStreetMap contributors, SRTM | © OpenTopoMap (CC-BY-SA)",
        bulkOk = false,
        bounds = doubleArrayOf(-180.0, -85.0, 180.0, 85.0),
        note = "Everywhere, shows tracks. Kept as you view it; can't be downloaded in bulk (OpenTopoMap rules).",
    ),
    OSM(
        label = "OSM",
        tileUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        maxZoom = 19,
        attribution = "© OpenStreetMap contributors",
        bulkOk = false,
        bounds = doubleArrayOf(-180.0, -85.0, 180.0, 85.0),
        note = "Everywhere, street map. Kept as you view it; can't be downloaded in bulk (OSM rules).",
    );

    /** Inside the box, and for the state layers also on the right side of the state borders. */
    fun covers(lat: Double, lon: Double): Boolean {
        if (lon < bounds[0] || lon > bounds[2] || lat < bounds[1] || lat > bounds[3]) return false
        return when (this) {
            NSW_TOPO -> !inVic(lat, lon) && !inQldNorthOfNsw(lat, lon)
            QLD_TOPO -> !(lon < 148.9 && lat < -29.0) && (lon >= 141.0 || lat > -26.0)
            else -> true
        }
    }

    private companion object {
        // The Murray, then the straight line to Cape Howe: a rough NSW/Vic border (lon, lat).
        val murray = listOf(
            140.99 to -33.98, 142.4 to -34.6, 143.6 to -35.3, 144.9 to -36.0,
            146.0 to -36.0, 147.0 to -36.1, 148.2 to -36.8, 149.98 to -37.505,
        )

        fun inVic(lat: Double, lon: Double): Boolean {
            if (lat > -33.98) return false
            for (i in 0 until murray.size - 1) {
                val (x0, y0) = murray[i]; val (x1, y1) = murray[i + 1]
                if (lon in x0..x1) return lat < y0 + (y1 - y0) * (lon - x0) / (x1 - x0)
            }
            return false
        }

        // West of the border rivers the NSW/QLD line is 29°S.
        fun inQldNorthOfNsw(lat: Double, lon: Double) = lon < 148.9 && lat > -29.0
    }

    /** State layers sit on top of the national topo, so the map isn't blank outside the state. */
    private val fallback: BaseLayer? get() = if (this in listOf(NSW_TOPO, QLD_TOPO, TAS_TOPO)) AUS_TOPO else null

    private fun source(l: BaseLayer) = """
            {
              "type": "raster",
              "tiles": ["${l.tileUrl}"],
              "tileSize": 256,
              "minzoom": ${l.minZoom},
              "maxzoom": ${l.maxZoom},
              "bounds": [${l.bounds.joinToString(",")}],
              "attribution": "${l.attribution.replace("\"", "\\\"")}"
            }"""

    /** A minimal MapLibre style: this layer as a raster source, over the national topo where needed. */
    fun styleJson(): String {
        if (this == VECTOR_TOPO) return VectorTopo.styleJson()
        val fb = fallback
        val sources = buildString {
            append("\"base\": ${source(this@BaseLayer)}")
            if (fb != null) append(", \"fallback\": ${source(fb)}")
        }
        val fbLayer = if (fb != null) """{ "id": "fallback", "type": "raster", "source": "fallback" },""" else ""
        return """
        {
          "version": 8,
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "sources": { $sources },
          "layers": [
            { "id": "background", "type": "background", "paint": { "background-color": "#efeadf" } },
            $fbLayer
            { "id": "base", "type": "raster", "source": "base", "minzoom": ${minZoom} }
          ]
        }
        """.trimIndent()
    }
}
