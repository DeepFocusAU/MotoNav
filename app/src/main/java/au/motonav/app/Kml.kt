package au.motonav.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import org.maplibre.android.geometry.LatLng
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlin.math.cos
import kotlin.math.sin

/** A KML <GroundOverlay>: a georeferenced image and the four ground corners it covers. */
class KmlOverlay(val name: String, val bitmap: Bitmap, val corners: List<LatLng>)

/** What a KML/KMZ held: vector features (as GPX tracks/waypoints) and any ground-overlay images. */
class KmlResult(val data: GpxData, val overlays: List<KmlOverlay>)

/**
 * Reads KML and KMZ. Vector features — Placemarks with a Point (waypoint), LineString, LinearRing,
 * Polygon ring or gx:Track (track) — are returned as a [GpxData] so they join "My tracks" like a GPX.
 * <GroundOverlay> images (KMZ-embedded only; remote hrefs are skipped to stay offline) come back as
 * [KmlOverlay]s to show like a GeoPDF overlay.
 */
object Kml {
    fun looksLikeKml(bytes: ByteArray, name: String): Boolean {
        if (name.endsWith(".kml", true) || name.endsWith(".kmz", true)) return true
        if (isZip(bytes)) return true  // a KMZ is a zip; GPX never is
        val head = String(bytes, 0, minOf(bytes.size, 512)).lowercase()
        return head.contains("<kml") || head.contains("kml/2.")
    }

    private fun isZip(b: ByteArray) = b.size >= 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() &&
        b[2] == 3.toByte() && b[3] == 4.toByte()

    fun parse(bytes: ByteArray): KmlResult {
        if (isZip(bytes)) {
            var kml: ByteArray? = null
            val images = HashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    val data = zip.readBytes()
                    val n = e.name
                    if (n.endsWith(".kml", true) && (kml == null || n.endsWith("doc.kml", true))) kml = data
                    else if (!e.isDirectory) images[n] = data
                    e = zip.nextEntry
                }
            }
            val k = kml ?: throw Exception("the KMZ has no .kml inside")
            return parseKml(ByteArrayInputStream(k), images)
        }
        return parseKml(ByteArrayInputStream(bytes), emptyMap())
    }

    /** Turns parsed vector features into a minimal GPX document, so the Library can store them. */
    fun toGpx(data: GpxData): ByteArray = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"MotoNav\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        if (data.name.isNotBlank()) append("<metadata><name>${esc(data.name)}</name></metadata>\n")
        data.waypoints.forEach { w ->
            append("<wpt lat=\"${w.point.lat}\" lon=\"${w.point.lon}\">")
            append("<name>${esc(w.name)}</name>")
            if (w.desc.isNotBlank()) append("<desc>${esc(w.desc)}</desc>")
            append("</wpt>\n")
        }
        data.tracks.forEach { t ->
            append("<trk><name>${esc(t.name)}</name><trkseg>")
            t.points.forEach { p -> append("<trkpt lat=\"${p.lat}\" lon=\"${p.lon}\"/>") }
            append("</trkseg></trk>\n")
        }
        append("</gpx>\n")
    }.toByteArray()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    // --- KML parsing ---------------------------------------------------------------------------

    private fun parseKml(input: InputStream, images: Map<String, ByteArray>): KmlResult {
        val tracks = mutableListOf<GpxTrack>()
        val waypoints = mutableListOf<GpxWaypoint>()
        val overlays = mutableListOf<KmlOverlay>()
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        input.use {
            p.setInput(it, null)
            // Current Placemark / GroundOverlay fields.
            var name = ""
            var desc = ""
            var href = ""
            var box: DoubleArray? = null   // [north, south, east, west]
            var rotation = 0.0
            var inGroundOverlay = false
            // gx:Track accumulation.
            val gxPts = mutableListOf<GpxPoint>()
            var inGxTrack = false
            // Stack of container tags only; text-leaf tags are consumed with nextText() (which eats
            // their END_TAG) so they are never stacked. The top of the stack is the enclosing geometry.
            val tagStack = ArrayDeque<String>()
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = p.name.substringAfter(':')  // drop any namespace prefix
                        when (tag) {
                            "name" -> name = text(p)
                            "description" -> desc = text(p)
                            "href" -> if (inGroundOverlay) href = text(p)
                            "north" -> box = ensureBox(box).also { it[0] = text(p).toDoubleOrNull() ?: 0.0 }
                            "south" -> box = ensureBox(box).also { it[1] = text(p).toDoubleOrNull() ?: 0.0 }
                            "east" -> box = ensureBox(box).also { it[2] = text(p).toDoubleOrNull() ?: 0.0 }
                            "west" -> box = ensureBox(box).also { it[3] = text(p).toDoubleOrNull() ?: 0.0 }
                            "rotation" -> if (inGroundOverlay) rotation = text(p).toDoubleOrNull() ?: 0.0
                            "coord" -> if (inGxTrack) parsePoint(text(p), spaceSep = true)?.let { gxPts += it }
                            "coordinates" -> {
                                val enclosing = tagStack.lastOrNull()
                                val text = text(p)
                                if (enclosing == "Point") {
                                    parseCoords(text).firstOrNull()?.let { waypoints += GpxWaypoint(it, name.ifBlank { "Waypoint" }, desc) }
                                } else {
                                    val pts = parseCoords(text)
                                    if (pts.size >= 2) tracks += GpxTrack(name.ifBlank { "KML track" }, pts)
                                }
                            }
                            else -> {  // a container tag
                                tagStack.addLast(tag)
                                when (tag) {
                                    "Placemark" -> { name = ""; desc = "" }
                                    "GroundOverlay" -> { inGroundOverlay = true; name = ""; href = ""; box = null; rotation = 0.0 }
                                    "Track" -> { inGxTrack = true; gxPts.clear() }
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = p.name.substringAfter(':')
                        if (tagStack.lastOrNull() == tag) tagStack.removeLast()
                        when (tag) {
                            "Track" -> {
                                inGxTrack = false
                                if (gxPts.size >= 2) tracks += GpxTrack(name.ifBlank { "KML track" }, gxPts.toList())
                            }
                            "GroundOverlay" -> {
                                buildOverlay(name, href, box, rotation, images)?.let { overlays += it }
                                inGroundOverlay = false
                            }
                        }
                    }
                }
                event = p.next()
            }
        }
        return KmlResult(GpxData("", tracks, waypoints), overlays)
    }

    /** Read an element's text content, tolerating stray markup, and leave the parser on its END_TAG. */
    private fun text(p: XmlPullParser): String = runCatching { p.nextText().trim() }.getOrDefault("")

    private fun ensureBox(box: DoubleArray?) = box ?: DoubleArray(4)

    /** KML coordinates are whitespace-separated "lon,lat[,alt]" tuples. */
    private fun parseCoords(text: String): List<GpxPoint> =
        text.trim().split(Regex("\\s+")).mapNotNull { parsePoint(it, spaceSep = false) }

    private fun parsePoint(token: String, spaceSep: Boolean): GpxPoint? {
        val t = token.trim()
        if (t.isEmpty()) return null
        val parts = if (spaceSep) t.split(Regex("\\s+")) else t.split(',')
        if (parts.size < 2) return null
        val lon = parts[0].toDoubleOrNull() ?: return null
        val lat = parts[1].toDoubleOrNull() ?: return null
        val ele = parts.getOrNull(2)?.toDoubleOrNull()
        return GpxPoint(lat, lon, ele)
    }

    private fun buildOverlay(name: String, href: String, box: DoubleArray?, rotation: Double, images: Map<String, ByteArray>): KmlOverlay? {
        if (box == null || href.isBlank()) return null
        // Only images carried inside the KMZ, to stay offline. Match by file name.
        val file = href.substringAfterLast('/')
        val bytes = images[href] ?: images.entries.firstOrNull { it.key.substringAfterLast('/') == file }?.value ?: return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val n = box[0]; val s = box[1]; val e = box[2]; val w = box[3]
        // Corners in LatLngQuad order: TL, TR, BR, BL.
        var corners = listOf(LatLng(n, w), LatLng(n, e), LatLng(s, e), LatLng(s, w))
        if (rotation != 0.0) {
            val clat = (n + s) / 2; val clon = (e + w) / 2
            val r = Math.toRadians(rotation)  // KML rotation is counter-clockwise, in degrees
            val cosL = cos(Math.toRadians(clat)).coerceAtLeast(1e-6)
            corners = corners.map { c ->
                val dx = (c.longitude - clon) * cosL
                val dy = c.latitude - clat
                val rx = dx * cos(r) - dy * sin(r)
                val ry = dx * sin(r) + dy * cos(r)
                LatLng(clat + ry, clon + rx / cosL)
            }
        }
        return KmlOverlay(name.ifBlank { "Overlay" }, bmp, corners)
    }
}
