package au.motonav.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

/**
 * A GeoPDF imported onto the map. The page's map frame has been rendered to a PNG and tied to the
 * ground by its four corners, so it shows as an overlay like a saved raster layer and works offline.
 *
 * `corners` are the ground positions of the rendered image's corners, in the order MapLibre's
 * LatLngQuad wants: top-left, top-right, bottom-right, bottom-left.
 */
data class GeoPdfMap(
    val id: String,
    val name: String,
    /** PNG of the map frame, in the app's files dir. */
    val pngPath: String,
    val topLeft: LatLng,
    val topRight: LatLng,
    val bottomRight: LatLng,
    val bottomLeft: LatLng,
    val visible: Boolean = true,
) {
    val sourceId get() = "geopdf-$id"
    val layerId get() = "geopdf-layer-$id"
    fun corners() = listOf(topLeft, topRight, bottomRight, bottomLeft)
}

/** A GeoPDF whose page carries no georeferencing we can read. */
class NotGeoreferenced(msg: String) : Exception(msg)

/**
 * Imports, stores and renders GeoPDFs. Georeferencing is read from the ISO 32000 geospatial form
 * (a /VP viewport array whose /Measure is /Subtype /GEO, with /GPTS lat/long control points and
 * /LPTS their positions in the viewport /BBox) — the form NSW and Geoscience Australia topo sheets
 * use. The control points are treated as WGS84; GDA94/GDA2020 differ by under ~2 m, which is well
 * inside a topo sheet's own accuracy. The older TerraGo /LGIDict form is not read yet.
 */
object GeoPdfStore {
    /** Cap on the long side of the rendered map frame, to bound memory on a phone. */
    private const val MAX_PX = 4096

    private fun dir(ctx: Context) = File(ctx.filesDir, "geopdf").apply { mkdirs() }
    private fun index(ctx: Context) = File(dir(ctx), "index.json")

    fun load(ctx: Context): List<GeoPdfMap> {
        val f = index(ctx)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i -> fromJson(arr.getJSONObject(i)) }
        }.getOrElse { emptyList() }
    }

    private fun save(ctx: Context, maps: List<GeoPdfMap>) {
        val arr = JSONArray()
        maps.forEach { arr.put(toJson(it)) }
        index(ctx).writeText(arr.toString())
    }

    /** Adds an overlay from an already-decoded image and its four ground corners (TL, TR, BR, BL):
     *  used for KML/KMZ GroundOverlays, which are stored and shown exactly like a GeoPDF. */
    fun addImageOverlay(ctx: Context, name: String, bmp: android.graphics.Bitmap, corners: List<LatLng>, maps: List<GeoPdfMap>): Pair<List<GeoPdfMap>, GeoPdfMap> {
        val id = UUID.randomUUID().toString().take(8)
        val png = File(dir(ctx), "$id.png")
        png.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val map = GeoPdfMap(id, name, png.absolutePath, corners[0], corners[1], corners[2], corners[3])
        val next = maps + map
        save(ctx, next)
        return next to map
    }

    fun setVisible(ctx: Context, maps: List<GeoPdfMap>, id: String, visible: Boolean): List<GeoPdfMap> =
        maps.map { if (it.id == id) it.copy(visible = visible) else it }.also { save(ctx, it) }

    fun remove(ctx: Context, maps: List<GeoPdfMap>, id: String): List<GeoPdfMap> {
        maps.firstOrNull { it.id == id }?.let { runCatching { File(it.pngPath).delete() } }
        return maps.filterNot { it.id == id }.also { save(ctx, it) }
    }

    /**
     * Reads a GeoPDF from [uri], renders its map frame to a PNG and saves it to the store.
     * Throws NotGeoreferenced if the page has no readable GEO viewport, or another Exception on a
     * broken or unreadable file. The returned list is the new store contents.
     */
    fun import(ctx: Context, uri: Uri, maps: List<GeoPdfMap>): Pair<List<GeoPdfMap>, GeoPdfMap> {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        val id = UUID.randomUUID().toString().take(8)
        val name = displayName(ctx, uri)
        // Copy to a seekable local file: PdfRenderer needs a file descriptor, and this keeps it offline.
        val pdf = File(dir(ctx), "$id.pdf")
        ctx.contentResolver.openInputStream(uri)?.use { input -> pdf.outputStream().use { input.copyTo(it) } }
            ?: throw Exception("couldn't open the file")
        try {
            val geo = PDDocument.load(pdf).use { doc ->
                if (doc.numberOfPages < 1) throw Exception("the PDF has no pages")
                readGeo(doc.getPage(0).cosObject) ?: throw NotGeoreferenced("no map georeferencing found on page 1")
            }
            val png = File(dir(ctx), "$id.png")
            val corners = renderFrame(pdf, geo, png)
            val map = GeoPdfMap(id, name, png.absolutePath, corners[0], corners[1], corners[2], corners[3])
            val next = maps + map
            save(ctx, next)
            return next to map
        } finally {
            runCatching { pdf.delete() }  // the rendered PNG is what we keep; the source PDF isn't needed again
        }
    }

    private fun displayName(ctx: Context, uri: Uri): String {
        var n: String? = null
        runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) n = c.getString(i)
            }
        }
        return (n ?: uri.lastPathSegment ?: "GeoPDF").substringAfterLast('/').removeSuffix(".pdf").removeSuffix(".PDF")
    }

    // --- Georeferencing from the page's /VP viewport array -------------------------------------

    /** The georeferencing of one viewport: its page-space BBox and an affine page->(lon,lat) fit. */
    private class Geo(val bbox: DoubleArray, val a: DoubleArray, val d: DoubleArray)

    private fun readGeo(page: COSDictionary): Geo? {
        val vp = page.getDictionaryObject(COSName.getPDFName("VP")) as? COSArray ?: return null
        // Pick the viewport with the largest BBox: the main map frame (GDAL does the same).
        var best: Geo? = null
        var bestArea = -1.0
        for (i in 0 until vp.size()) {
            val d = vp.getObject(i) as? COSDictionary ?: continue
            val bbox = numbers(d.getDictionaryObject(COSName.getPDFName("BBox"))) ?: continue
            if (bbox.size < 4) continue
            val measure = d.getDictionaryObject(COSName.getPDFName("Measure")) as? COSDictionary ?: continue
            val subtype = measure.getDictionaryObject(COSName.getPDFName("Subtype")) as? COSName
            if (subtype?.name != "GEO") continue
            val gpts = numbers(measure.getDictionaryObject(COSName.getPDFName("GPTS"))) ?: continue
            if (gpts.size < 6) continue  // need at least 3 control points (pairs)
            // LPTS: positions in the BBox as fractions. Default = the four corners, counter-clockwise
            // from the lower-left: (0,0) (0,1) (1,1) (1,0).
            val lpts = numbers(measure.getDictionaryObject(COSName.getPDFName("LPTS")))
                ?: doubleArrayOf(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 1.0, 0.0)
            val fit = fitAffine(bbox, lpts, gpts) ?: continue
            val area = abs((bbox[2] - bbox[0]) * (bbox[3] - bbox[1]))
            if (area > bestArea) { bestArea = area; best = Geo(bbox, fit.first, fit.second) }
        }
        return best
    }

    /** Read a COS array of numbers to a DoubleArray (resolving indirect refs), or null. */
    private fun numbers(base: COSBase?): DoubleArray? {
        val arr = base as? COSArray ?: return null
        val out = DoubleArray(arr.size())
        for (i in 0 until arr.size()) {
            val n = arr.getObject(i) as? COSNumber ?: return null
            out[i] = n.doubleValue()
        }
        return out
    }

    /**
     * Least-squares fit of an affine map from page user space to geographic (lon, lat). Control
     * points pair each LPTS fraction of the BBox (page point) with the matching GPTS lat/long.
     * Returns (lonCoeffs, latCoeffs), each [cx, cy, c0] so value = cx*x + cy*y + c0, or null.
     */
    private fun fitAffine(bbox: DoubleArray, lpts: DoubleArray, gpts: DoubleArray): Pair<DoubleArray, DoubleArray>? {
        val n = minOf(lpts.size / 2, gpts.size / 2)
        if (n < 3) return null
        val x0 = bbox[0]; val y0 = bbox[1]; val w = bbox[2] - bbox[0]; val h = bbox[3] - bbox[1]
        // Normal-equation accumulators for a 3-parameter model (x, y, 1).
        val ata = Array(3) { DoubleArray(3) }
        val atbLon = DoubleArray(3)
        val atbLat = DoubleArray(3)
        for (i in 0 until n) {
            val px = x0 + lpts[2 * i] * w
            val py = y0 + lpts[2 * i + 1] * h
            val lat = gpts[2 * i]
            val lon = gpts[2 * i + 1]
            val r = doubleArrayOf(px, py, 1.0)
            for (a in 0 until 3) {
                for (b in 0 until 3) ata[a][b] += r[a] * r[b]
                atbLon[a] += r[a] * lon
                atbLat[a] += r[a] * lat
            }
        }
        val inv = invert3(ata) ?: return null
        val lon = mul3(inv, atbLon)
        val lat = mul3(inv, atbLat)
        return lon to lat
    }

    private fun mul3(m: Array<DoubleArray>, v: DoubleArray) = DoubleArray(3) { r ->
        m[r][0] * v[0] + m[r][1] * v[1] + m[r][2] * v[2]
    }

    private fun invert3(m: Array<DoubleArray>): Array<DoubleArray>? {
        val a = m[0][0]; val b = m[0][1]; val c = m[0][2]
        val d = m[1][0]; val e = m[1][1]; val f = m[1][2]
        val g = m[2][0]; val h = m[2][1]; val i = m[2][2]
        val A = e * i - f * h; val B = -(d * i - f * g); val C = d * h - e * g
        val det = a * A + b * B + c * C
        if (abs(det) < 1e-12) return null
        val id = 1.0 / det
        return arrayOf(
            doubleArrayOf(A * id, (c * h - b * i) * id, (b * f - c * e) * id),
            doubleArrayOf(B * id, (a * i - c * g) * id, (c * d - a * f) * id),
            doubleArrayOf(C * id, (b * g - a * h) * id, (a * e - b * d) * id),
        )
    }

    // --- Rendering the map frame to a PNG ------------------------------------------------------

    /** Renders the GEO viewport's BBox region to [png] and returns its four ground corners. */
    private fun renderFrame(pdf: File, geo: Geo, png: File): List<LatLng> {
        val pfd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val page = renderer.openPage(0)
        val wPt = page.width.toDouble()   // points (1/72")
        val hPt = page.height.toDouble()
        val pageHpt = hPt
        val scale = (MAX_PX / max(wPt, hPt)).toFloat()
        val full = Bitmap.createBitmap((wPt * scale).toInt(), (hPt * scale).toInt(), Bitmap.Config.ARGB_8888)
        full.eraseColor(Color.WHITE)  // PDFs have a transparent background
        page.render(full, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        page.close()
        renderer.close()
        pfd.close()
        // Crop to the BBox region. PdfRenderer puts page (0,0) at bitmap top-left, y growing downward.
        val b = geo.bbox
        val left = (b[0] * scale).toInt().coerceIn(0, full.width - 1)
        val right = (b[2] * scale).toInt().coerceIn(left + 1, full.width)
        val top = ((pageHpt - b[3]) * scale).toInt().coerceIn(0, full.height - 1)
        val bottom = ((pageHpt - b[1]) * scale).toInt().coerceIn(top + 1, full.height)
        val crop = Bitmap.createBitmap(full, left, top, right - left, bottom - top)
        if (crop != full) full.recycle()
        png.outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        crop.recycle()
        // Ground corners of the BBox, in LatLngQuad order: TL, TR, BR, BL (page y is bottom-up).
        fun geoAt(x: Double, y: Double): LatLng {
            val lon = geo.a[0] * x + geo.a[1] * y + geo.a[2]
            val lat = geo.d[0] * x + geo.d[1] * y + geo.d[2]
            return LatLng(lat, lon)
        }
        return listOf(
            geoAt(b[0], b[3]), // top-left
            geoAt(b[2], b[3]), // top-right
            geoAt(b[2], b[1]), // bottom-right
            geoAt(b[0], b[1]), // bottom-left
        )
    }

    // --- JSON ----------------------------------------------------------------------------------

    private fun toJson(m: GeoPdfMap) = JSONObject().apply {
        put("id", m.id); put("name", m.name); put("png", m.pngPath); put("visible", m.visible)
        put("corners", JSONArray().apply {
            m.corners().forEach { put(JSONArray().put(it.latitude).put(it.longitude)) }
        })
    }

    private fun fromJson(o: JSONObject): GeoPdfMap? {
        val c = o.optJSONArray("corners") ?: return null
        if (c.length() < 4) return null
        fun ll(i: Int) = c.getJSONArray(i).let { LatLng(it.getDouble(0), it.getDouble(1)) }
        val png = o.optString("png")
        if (png.isEmpty() || !File(png).exists()) return null
        return GeoPdfMap(o.getString("id"), o.optString("name", "GeoPDF"), png, ll(0), ll(1), ll(2), ll(3),
            o.optBoolean("visible", true))
    }
}
