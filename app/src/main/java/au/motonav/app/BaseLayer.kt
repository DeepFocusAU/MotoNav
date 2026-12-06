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
) {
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

    fun covers(lat: Double, lon: Double) = lon >= bounds[0] && lon <= bounds[2] && lat >= bounds[1] && lat <= bounds[3]

    /** A minimal MapLibre style with this layer as a single raster source. */
    fun styleJson(): String = """
        {
          "version": 8,
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "sources": {
            "base": {
              "type": "raster",
              "tiles": ["$tileUrl"],
              "tileSize": 256,
              "maxzoom": $maxZoom,
              "bounds": [${bounds.joinToString(",")}],
              "attribution": "${attribution.replace("\"", "\\\"")}"
            }
          },
          "layers": [
            { "id": "background", "type": "background", "paint": { "background-color": "#efeadf" } },
            { "id": "base", "type": "raster", "source": "base" }
          ]
        }
    """.trimIndent()
}
