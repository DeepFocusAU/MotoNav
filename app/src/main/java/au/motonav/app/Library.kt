package au.motonav.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class LibraryItem(
    val id: String,
    val name: String,
    val visible: Boolean,
    val addedMs: Long,
    val data: GpxData,
) {
    val lengthKm: Double
        get() = data.tracks.sumOf { t ->
            t.points.zipWithNext { a, b -> TrackSimulator.distanceM(a, b) }.sum()
        } / 1000
}

/** Saved GPX files (imported and recorded), each shown on the map or hidden. */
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
            LibraryItem(id, o.optString("name", data.name), o.optBoolean("visible", true), o.optLong("added"), data)
        }
    }

    fun importUri(uri: Uri, items: List<LibraryItem>): List<LibraryItem> {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Can't open that file")
        return addBytes(bytes, fallbackName = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".gpx"), items = items)
    }

    fun addBytes(bytes: ByteArray, fallbackName: String?, items: List<LibraryItem>): List<LibraryItem> {
        val data = GpxParser.parse(bytes.inputStream())
        if (data.tracks.isEmpty() && data.waypoints.isEmpty()) error("No tracks or waypoints in that file")
        val id = UUID.randomUUID().toString()
        File(dir, "$id.gpx").writeBytes(bytes)
        val name = data.name.ifBlank { fallbackName ?: data.tracks.firstOrNull()?.name ?: "GPX" }
        return save(listOf(LibraryItem(id, name, true, System.currentTimeMillis(), data)) + items)
    }

    fun setVisible(items: List<LibraryItem>, id: String, visible: Boolean) =
        save(items.map { if (it.id == id) it.copy(visible = visible) else it })

    /** Adds a waypoint to the "Saved places" item, creating it the first time. */
    fun addWaypoint(items: List<LibraryItem>, wpt: GpxWaypoint): List<LibraryItem> {
        val existing = items.firstOrNull { it.id == PLACES_ID }
        val wpts = (existing?.data?.waypoints ?: emptyList()) + wpt
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"MotoNav\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            append("<metadata><name>Saved places</name></metadata>\n")
            wpts.forEach { w ->
                append("<wpt lat=\"%.6f\" lon=\"%.6f\"><name>%s</name>".format(java.util.Locale.US, w.point.lat, w.point.lon, esc(w.name)))
                if (w.desc.isNotBlank()) append("<desc>${esc(w.desc)}</desc>")
                append("</wpt>\n")
            }
            append("</gpx>\n")
        }
        File(dir, "$PLACES_ID.gpx").writeText(xml)
        val data = GpxData("Saved places", emptyList(), wpts)
        val item = existing?.copy(data = data, visible = true) ?: LibraryItem(PLACES_ID, "Saved places", true, System.currentTimeMillis(), data)
        return save(listOf(item) + items.filter { it.id != PLACES_ID })
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun rename(items: List<LibraryItem>, id: String, name: String) =
        save(items.map { if (it.id == id) it.copy(name = name) else it })

    fun delete(items: List<LibraryItem>, id: String): List<LibraryItem> {
        File(dir, "$id.gpx").delete()
        return save(items.filter { it.id != id })
    }

    private fun save(items: List<LibraryItem>): List<LibraryItem> {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("visible", it.visible).put("added", it.addedMs))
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
}

/** All visible items merged into one set of tracks and waypoints for the map. */
fun List<LibraryItem>.visibleGpx(): GpxData? {
    val v = filter { it.visible }
    if (v.isEmpty()) return null
    return GpxData("", v.flatMap { it.data.tracks }, v.flatMap { it.data.waypoints })

    companion object { const val PLACES_ID = "saved-places" }
}
