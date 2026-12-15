package au.motonav.app

import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

const val GPX_WAYPOINT_LAYER = "gpx-wpt-circles"

private val TRACK_COLOURS = listOf("#e6007e", "#0057e7", "#f28c00", "#008744", "#7b2cbf", "#d62d20")

/** Draws imported GPX tracks and waypoints on top of the base layer. Call after every style load. */
fun Style.showGpx(gpx: GpxData) {
    listOf("gpx-wpt-labels", GPX_WAYPOINT_LAYER, "gpx-track-line", "gpx-track-casing").forEach { removeLayer(it) }
    listOf("gpx-tracks", "gpx-wpts").forEach { removeSource(it) }

    val trackFeatures = gpx.tracks.mapIndexed { i, t ->
        Feature.fromGeometry(LineString.fromLngLats(t.points.map { Point.fromLngLat(it.lon, it.lat) })).apply {
            addStringProperty("name", t.name)
            // Colour from the track itself, so it keeps its colour when others are shown, hidden or added.
            val key = (t.name + t.points.size + (t.points.firstOrNull()?.let { "${it.lat}${it.lon}" } ?: "")).hashCode()
            addStringProperty("colour", TRACK_COLOURS[Math.floorMod(key, TRACK_COLOURS.size)])
        }
    }
    val wptFeatures = gpx.waypoints.map { w ->
        Feature.fromGeometry(Point.fromLngLat(w.point.lon, w.point.lat)).apply {
            addStringProperty("name", w.name)
            addStringProperty("desc", w.desc)
        }
    }
    addSource(GeoJsonSource("gpx-tracks", FeatureCollection.fromFeatures(trackFeatures)))
    addSource(GeoJsonSource("gpx-wpts", FeatureCollection.fromFeatures(wptFeatures)))

    addOverlay(
        LineLayer("gpx-track-casing", "gpx-tracks").withProperties(
            PropertyFactory.lineColor("#ffffff"),
            PropertyFactory.lineWidth(8f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    addOverlay(
        LineLayer("gpx-track-line", "gpx-tracks").withProperties(
            PropertyFactory.lineColor(Expression.get("colour")),
            PropertyFactory.lineWidth(4.5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    addOverlay(
        CircleLayer(GPX_WAYPOINT_LAYER, "gpx-wpts").withProperties(
            PropertyFactory.circleRadius(
                Expression.interpolate(Expression.linear(), Expression.zoom(),
                    Expression.stop(7, 2.5f), Expression.stop(11, 5f), Expression.stop(14, 8f)),
            ),
            PropertyFactory.circleColor("#ffd400"),
            PropertyFactory.circleStrokeColor("#222222"),
            PropertyFactory.circleStrokeWidth(2f),
        )
    )
    addOverlay(
        SymbolLayer("gpx-wpt-labels", "gpx-wpts").withProperties(
            PropertyFactory.textField(Expression.get("name")),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(12f),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
            PropertyFactory.textHaloColor("#ffffff"),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.textOptional(true),
        ).withProperties(PropertyFactory.textAllowOverlap(false))
            .apply { minZoom = 11f }
    )
}

fun MapLibreMap.zoomTo(gpx: GpxData) {
    val pts = gpx.allPoints
    if (pts.isEmpty()) return
    if (pts.size == 1) {
        animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(pts[0].lat, pts[0].lon), 13.0))
        return
    }
    val b = LatLngBounds.Builder()
    pts.forEach { b.include(LatLng(it.lat, it.lon)) }
    // Keep the track clear of the buttons: right-hand column, bottom row and compass.
    val d = android.content.res.Resources.getSystem().displayMetrics.density
    animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), (24 * d).toInt(), (120 * d).toInt(), (76 * d).toInt(), (96 * d).toInt()))
}

/** Draws the ride being recorded as a red line. */
fun Style.showRecording(points: List<RecPoint>) {
    val fc = if (points.size >= 2) {
        FeatureCollection.fromFeature(
            Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) }))
        )
    } else FeatureCollection.fromFeatures(emptyList())
    val src = getSourceAs<GeoJsonSource>("rec-track")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("rec-track", fc))
    addOverlay(
        LineLayer("rec-track-line", "rec-track").withProperties(
            PropertyFactory.lineColor("#ff2d2d"),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
}

/** Draws the active route as a thick blue line under the GPX tracks. */
fun Style.showRoute(points: List<GpxPoint>?) {
    val fc = if (points != null && points.size >= 2) {
        FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) })))
    } else FeatureCollection.fromFeatures(emptyList())
    val src = getSourceAs<GeoJsonSource>("route")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("route", fc))
    val casing = LineLayer("route-casing", "route").withProperties(
        PropertyFactory.lineColor("#ffffff"), PropertyFactory.lineWidth(11f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val line = LineLayer("route-line", "route").withProperties(
        PropertyFactory.lineColor("#1565c0"), PropertyFactory.lineWidth(7f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    if (getLayer("gpx-track-casing") != null) {
        addLayerBelow(casing, "gpx-track-casing"); addLayerBelow(line, "gpx-track-casing")
    } else {
        addOverlay(casing); addOverlay(line)
    }
}

const val TRACKER_LAYER = "tracker-dot"

/** An external tracker tag (find-my-bike beacon), drawn as a purple dot with a label. null clears it. */
fun Style.showTracker(lat: Double?, lon: Double?, label: String?) {
    val fc = if (lat != null && lon != null)
        FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
            addStringProperty("name", label ?: "Tracker")
        })
    else FeatureCollection.fromFeatures(emptyList())
    val src = getSourceAs<GeoJsonSource>("tracker")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("tracker", fc))
    addOverlay(CircleLayer(TRACKER_LAYER, "tracker").withProperties(
        PropertyFactory.circleRadius(9f),
        PropertyFactory.circleColor("#8e24aa"),
        PropertyFactory.circleStrokeColor("#ffffff"),
        PropertyFactory.circleStrokeWidth(3f),
    ))
    addOverlay(SymbolLayer("tracker-label", "tracker").withProperties(
        PropertyFactory.textField(Expression.get("name")),
        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
        PropertyFactory.textSize(11f),
        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
        PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
        PropertyFactory.textColor("#8e24aa"),
        PropertyFactory.textHaloColor("#ffffff"),
        PropertyFactory.textHaloWidth(1.6f),
    ))
}

/** A dropped pin (long-press), drawn as a red dot with a white ring. Pass null to clear it. */
fun Style.showPin(lat: Double?, lon: Double?) {
    val fc = if (lat != null && lon != null) FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(lon, lat)))
    else FeatureCollection.fromFeatures(emptyList())
    val src = getSourceAs<GeoJsonSource>("pin")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("pin", fc))
    addOverlay(
        CircleLayer("pin-dot", "pin").withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor("#e53935"),
            PropertyFactory.circleStrokeColor("#ffffff"),
            PropertyFactory.circleStrokeWidth(3f),
        )
    )
}

/** Measure line between two points (dashed orange). Pass null to clear it. */
fun Style.showMeasure(points: List<GpxPoint>?) {
    val fc = if (points != null && points.size >= 2) {
        FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) })))
    } else FeatureCollection.fromFeatures(emptyList())
    val src = getSourceAs<GeoJsonSource>("measure")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("measure", fc))
    addOverlay(
        LineLayer("measure-line", "measure").withProperties(
            PropertyFactory.lineColor("#ff6d00"),
            PropertyFactory.lineWidth(4f),
            PropertyFactory.lineDasharray(arrayOf(2f, 1.5f)),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        )
    )
}

/** Add a map overlay under the "you are here" puck, so routes and waypoints never hide your position. */
internal fun Style.addOverlay(layer: org.maplibre.android.style.layers.Layer) {
    val puck = layers.firstOrNull { it.id.contains("location") }
    if (puck != null) addLayerBelow(layer, puck.id) else addLayer(layer)
}
