package au.motonav.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * What a library item is.
 * - TRACK: a breadcrumb of where someone actually rode (imported GPX).
 * - RECORDED: a track MotoNav recorded on this phone (track history).
 * - ROUTE: a planned path between points, made by MotoNav's router, that Nav follows turn by turn.
 * - PLACES: the user's saved waypoints.
 */
enum class ItemKind { TRACK, RECORDED, ROUTE, PLACES }

data class LibraryItem(
    val id: String,
    val name: String,
    val visible: Boolean,
    val addedMs: Long,
    val data: GpxData,
    val kind: ItemKind = ItemKind.TRACK,
    /** Indexes into data.waypoints that are hidden on the map. */
    val hiddenWpts: Set<Int> = emptySet(),
    /** For routes: the routing profile, so Nav can work the route out again. */
    val profile: String? = null,
) {
    val lengthKm: Double
        get() = data.tracks.sumOf { t ->
            t.points.zipWithNext { a, b -> TrackSimulator.distanceM(a, b) }.sum()
        } / 1000
}

/** Saved GPX files (imported, recorded, routes, places), each shown on the map or hidden. */
class Library(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "library").apply { mkdirs() }
    private val index = File(dir, "index.json")

    fun load(): List<LibraryItem> {
        migrateLegacy()
        if (!index.exists()) return emptyList()
        val arr = runCatching { JSONArray(index.readText()) }.getOrElse { return emptyList() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val id = o.getString("id")
            val f = File(dir, "$id.gpx")
            val data = runCatching { f.inputStream().use { GpxParser.parse(it) } }.getOrNull() ?: return@mapNotNull null
            val name = o.optString("name", data.name)
            val kind = o.optString("kind", "").let { k -> ItemKind.entries.firstOrNull { it.name == k } }
                ?: when {
                    id == PLACES_ID -> ItemKind.PLACES
                    name.startsWith("MotoNav ") -> ItemKind.RECORDED
                    else -> ItemKind.TRACK
                }
            val hidden = o.optJSONArray("hiddenWpts")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() } ?: emptySet()
            LibraryItem(id, name, o.optBoolean("visible", true), o.optLong("added"), data, kind, hidden,
                o.optString("profile", "").ifBlank { null })
        }
    }

    fun importUri(uri: Uri, items: List<LibraryItem>): List<LibraryItem> {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Can't open that file")
        return addBytes(bytes, fallbackName = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".gpx"), items = items)
    }

    fun addBytes(
        bytes: ByteArray,
        fallbackName: String?,
        items: List<LibraryItem>,
        kind: ItemKind = ItemKind.TRACK,
    ): List<LibraryItem> {
        // The same file again: point at the copy already saved instead of adding a duplicate.
        items.firstOrNull { it.kind == kind && File(dir, "${it.id}.gpx").let { f -> f.length() == bytes.size.toLong() && f.readBytes().contentEquals(bytes) } }
            ?.let { throw AlreadyImported(it) }
        val data = runCatching { GpxParser.parse(bytes.inputStream()) }.getOrElse { error("Not a GPX file") }
        if (data.tracks.isEmpty() && data.waypoints.isEmpty()) error("No tracks or waypoints in it")
        // The same ride saved or shared again (another app can rewrite the file, e.g. new timestamps or
        // metadata): the same track points mean the same thing, so no second copy (#28).
        val sig = data.signature()
        if (sig != null) items.firstOrNull { it.kind == kind && it.data.signature() == sig }?.let { throw AlreadyImported(it) }
        val id = UUID.randomUUID().toString()
        File(dir, "$id.gpx").writeBytes(bytes)
        val name = data.name.ifBlank { fallbackName ?: data.tracks.firstOrNull()?.name ?: "GPX" }
        return save(listOf(LibraryItem(id, name, true, System.currentTimeMillis(), data, kind)) + items)
    }

    /** Saves a worked-out route so it can be shown again or navigated later. */
    fun saveRoute(items: List<LibraryItem>, route: RouteResult, name: String): List<LibraryItem> {
        val id = UUID.randomUUID().toString()
        val track = GpxTrack(name, route.points)
        File(dir, "$id.gpx").writeText(gpxXml(name, listOf(track), emptyList()))
        val item = LibraryItem(id, name, true, System.currentTimeMillis(), GpxData(name, listOf(track), emptyList()),
            ItemKind.ROUTE, profile = route.profile.name)
        return save(listOf(item) + items)
    }

    fun setVisible(items: List<LibraryItem>, id: String, visible: Boolean) =
        save(items.map { if (it.id == id) it.copy(visible = visible) else it })

    fun setWaypointVisible(items: List<LibraryItem>, id: String, index: Int, visible: Boolean) =
        save(items.map {
            if (it.id != id) it
            else it.copy(hiddenWpts = if (visible) it.hiddenWpts - index else it.hiddenWpts + index, visible = it.visible || visible)
        })

    /** Adds a waypoint to "My waypoints", creating it the first time. */
    fun addWaypoint(items: List<LibraryItem>, wpt: GpxWaypoint): List<LibraryItem> {
        val existing = items.firstOrNull { it.id == PLACES_ID }
        return writePlaces(items, (existing?.data?.waypoints ?: emptyList()) + wpt, existing?.hiddenWpts ?: emptySet())
    }

    fun renameWaypoint(items: List<LibraryItem>, index: Int, name: String): List<LibraryItem> {
        val p = items.firstOrNull { it.id == PLACES_ID } ?: return items
        val w = p.data.waypoints.toMutableList().also { it[index] = it[index].copy(name = name) }
        return writePlaces(items, w, p.hiddenWpts)
    }

    fun deleteWaypoint(items: List<LibraryItem>, index: Int): List<LibraryItem> {
        val p = items.firstOrNull { it.id == PLACES_ID } ?: return items
        val w = p.data.waypoints.filterIndexed { i, _ -> i != index }
        val hidden = p.hiddenWpts.filter { it != index }.map { if (it > index) it - 1 else it }.toSet()
        return writePlaces(items, w, hidden)
    }

    private fun writePlaces(items: List<LibraryItem>, wpts: List<GpxWaypoint>, hidden: Set<Int>): List<LibraryItem> {
        val existing = items.firstOrNull { it.id == PLACES_ID }
        File(dir, "$PLACES_ID.gpx").writeText(gpxXml(PLACES_NAME, emptyList(), wpts))
        val data = GpxData(PLACES_NAME, emptyList(), wpts)
        val item = existing?.copy(data = data, hiddenWpts = hidden, name = PLACES_NAME)
            ?: LibraryItem(PLACES_ID, PLACES_NAME, true, System.currentTimeMillis(), data, ItemKind.PLACES)
        return save(listOf(item) + items.filter { it.id != PLACES_ID })
    }

    private fun gpxXml(name: String, tracks: List<GpxTrack>, wpts: List<GpxWaypoint>) = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"MotoNav\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("<metadata><name>${esc(name)}</name></metadata>\n")
        wpts.forEach { w ->
            append("<wpt lat=\"%.6f\" lon=\"%.6f\"><name>%s</name>".format(Locale.US, w.point.lat, w.point.lon, esc(w.name)))
            if (w.desc.isNotBlank()) append("<desc>${esc(w.desc)}</desc>")
            append("</wpt>\n")
        }
        tracks.forEach { t ->
            append("<trk><name>${esc(t.name)}</name><trkseg>\n")
            t.points.forEach { p ->
                append("<trkpt lat=\"%.6f\" lon=\"%.6f\"".format(Locale.US, p.lat, p.lon))
                val e = p.ele
                if (e != null) append("><ele>%.1f</ele></trkpt>\n".format(Locale.US, e)) else append("/>\n")
            }
            append("</trkseg></trk>\n")
        }
        append("</gpx>\n")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun rename(items: List<LibraryItem>, id: String, name: String) =
        save(items.map { if (it.id == id) it.copy(name = name) else it })

    fun delete(items: List<LibraryItem>, id: String): List<LibraryItem> {
        File(dir, "$id.gpx").delete()
        return save(items.filter { it.id != id })
    }

    /** Delete every track, route and waypoint. Saved map tiles are separate and are kept. */
    fun clearAll(items: List<LibraryItem>): List<LibraryItem> {
        items.forEach { File(dir, "${it.id}.gpx").delete() }
        return save(emptyList())
    }

    private fun save(items: List<LibraryItem>): List<LibraryItem> {
        val arr = JSONArray()
        items.forEach {
            val o = JSONObject().put("id", it.id).put("name", it.name).put("visible", it.visible)
                .put("added", it.addedMs).put("kind", it.kind.name)
                .put("hiddenWpts", JSONArray(it.hiddenWpts.sorted()))
            it.profile?.let { p -> o.put("profile", p) }
            arr.put(o)
        }
        index.writeText(arr.toString())
        return items
    }

    /** Earlier builds kept a single last.gpx; move it into the library once. */
    private fun migrateLegacy() {
        val legacy = File(ctx.filesDir, "last.gpx")
        if (!legacy.exists()) return
        runCatching { addBytes(legacy.readBytes(), "Imported GPX", emptyList()) }
        legacy.delete()
    }

    companion object {
        const val PLACES_ID = "saved-places"
        const val PLACES_NAME = "My waypoints"
    }
}

/** All visible items merged into one set of tracks and waypoints for the map (hidden waypoints left out). */
fun List<LibraryItem>.visibleGpx(): GpxData? {
    val v = filter { it.visible }
    if (v.isEmpty()) return null
    return GpxData(
        "",
        v.flatMap { it.data.tracks },
        v.flatMap { item -> item.data.waypoints.filterIndexed { i, _ -> i !in item.hiddenWpts } },
    )
}

/** Thrown when a GPX file is already in the library. */
/** What a GPX holds, ignoring names, times and metadata: track point counts plus first, middle and last points
 *  (to 5 decimals, about 1 m), and waypoint positions. Null when it holds nothing to compare. */
private fun GpxData.signature(): String? {
    fun p(g: GpxPoint) = "%.5f,%.5f".format(java.util.Locale.US, g.lat, g.lon)
    val t = tracks.filter { it.points.isNotEmpty() }.joinToString("|") { tr ->
        val pts = tr.points
        "${pts.size}:${p(pts.first())}:${p(pts[pts.size / 2])}:${p(pts.last())}"
    }
    val w = waypoints.joinToString("|") { p(it.point) }
    return if (t.isEmpty() && w.isEmpty()) null else "$t#$w"
}

class AlreadyImported(val item: LibraryItem) : Exception("Already in My tracks: ${item.name}")
