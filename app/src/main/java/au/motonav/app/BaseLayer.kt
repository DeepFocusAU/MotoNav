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
) {
    NSW_TOPO(
        label = "NSW Topo",
        // NSW Spatial Services cached topographic map (Web Mercator, 256 px tiles).
        tileUrl = "https://maps.six.nsw.gov.au/arcgis/rest/services/sixmaps/LPITopoMap/MapServer/tile/{z}/{y}/{x}",
        maxZoom = 16,
        attribution = "© State of New South Wales (Spatial Services)",
    ),
    OPEN_TOPO(
        label = "OSM Topo (OpenTopoMap)",
        // Covers Victoria until a Vicmap-based topo pack exists. Fair-use service: testing only.
        tileUrl = "https://tile.opentopomap.org/{z}/{x}/{y}.png",
        maxZoom = 17,
        attribution = "© OpenStreetMap contributors, SRTM | © OpenTopoMap (CC-BY-SA)",
    ),
    OSM(
        label = "OSM",
        // OSM Foundation tiles: light testing only, per their tile usage policy.
        tileUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        maxZoom = 19,
        attribution = "© OpenStreetMap contributors",
    );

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
