package au.motonav.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

data class GpxPoint(val lat: Double, val lon: Double, val ele: Double? = null)
data class GpxWaypoint(val point: GpxPoint, val name: String, val desc: String)
data class GpxTrack(val name: String, val points: List<GpxPoint>)
data class GpxData(
    val name: String,
    val tracks: List<GpxTrack>,
    val waypoints: List<GpxWaypoint>,
) {
    val allPoints: List<GpxPoint> get() = tracks.flatMap { it.points } + waypoints.map { it.point }

    /** Total climb in metres, ignoring wiggles under 5 m (GPS and DEM noise), or null with no elevations. */
    val ascentM: Double?
        get() {
            var total = 0.0; var any = false
            tracks.forEach { t ->
                var low: Double? = null
                t.points.forEach { p ->
                    val e = p.ele ?: return@forEach
                    any = true
                    val l = low
                    if (l == null || e < l) low = e
                    else if (e - l >= 5) { total += e - l; low = e }
                }
            }
            return if (any) total else null
        }
}

/** Minimal GPX 1.0/1.1 reader: waypoints, tracks (all segments) and routes (as tracks). */
object GpxParser {
    fun parse(input: InputStream): GpxData {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)

        var docName = ""
        val tracks = mutableListOf<GpxTrack>()
        val waypoints = mutableListOf<GpxWaypoint>()

        // Current element context.
        var inMetadata = false
        var trackName = ""
        var trackPoints: MutableList<GpxPoint>? = null
        var wptPoint: GpxPoint? = null
        var wptName = ""
        var wptDesc = ""
        val text = StringBuilder()

        fun local(n: String) = n.substringAfter(':')
        fun point() = GpxPoint(
            p.getAttributeValue(null, "lat").toDouble(),
            p.getAttributeValue(null, "lon").toDouble(),
        )

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    text.setLength(0)
                    when (local(p.name)) {
                        "metadata" -> inMetadata = true
                        "trk", "rte" -> { trackName = ""; trackPoints = mutableListOf() }
                        "trkpt", "rtept" -> trackPoints?.add(point())
                        "wpt" -> { wptPoint = point(); wptName = ""; wptDesc = "" }
                    }
                }
                XmlPullParser.TEXT -> text.append(p.text)
                XmlPullParser.END_TAG -> {
                    val t = text.toString().trim()
                    when (local(p.name)) {
                        "metadata" -> inMetadata = false
                        "name" -> when {
                            wptPoint != null -> wptName = t
                            trackPoints != null && trackName.isEmpty() -> trackName = t
                            inMetadata && docName.isEmpty() -> docName = t
                        }
                        "ele" -> trackPoints?.let { pts ->
                            if (pts.isNotEmpty() && wptPoint == null) pts[pts.size - 1] = pts.last().copy(ele = t.toDoubleOrNull())
                        }
                        "desc", "cmt" -> if (wptPoint != null && wptDesc.isEmpty()) wptDesc = t
                        "wpt" -> {
                            wptPoint?.let { waypoints.add(GpxWaypoint(it, wptName, wptDesc)) }
                            wptPoint = null
                        }
                        "trk", "rte" -> {
                            trackPoints?.let {
                                if (it.size >= 2) tracks.add(GpxTrack(trackName.ifEmpty { "Track ${tracks.size + 1}" }, it))
                            }
                            trackPoints = null
                        }
                    }
                    text.setLength(0)
                }
            }
        }
        return GpxData(docName, tracks, waypoints)
    }
}
