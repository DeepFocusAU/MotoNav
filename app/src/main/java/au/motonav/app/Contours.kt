package au.motonav.app

import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Contour lines built on the phone from Terrarium elevation tiles, served to MapLibre as vector
 * tiles (layer "contour", properties ele, idx = 1 on index lines, lvl = 1 on lines shown below
 * zoom 13). No contour dataset to download or host: they come from the same tiles as hillshade.
 *
 * A contour tile z/x/y uses the elevation tile z/x/y plus a 3 px border from its 8 neighbours,
 * so lines meet exactly at tile edges.
 */
object Contours {
    private const val SIZE = 256
    private const val B = 3 // border px (two smoothing passes need 2, +1 for the shared edge)
    private const val G = SIZE + 2 * B
    private const val EXTENT = 4096

    /** Contour interval and index interval (m) for each tile zoom. */
    private fun intervals(z: Int): Pair<Int, Int> = when {
        z <= 10 -> 100 to 500
        z == 11 -> 50 to 250
        else -> 20 to 100
    }

    private val demCache = object : LruCache<String, FloatArray>(48) {}

    private fun dem(z: Int, x: Int, y: Int): FloatArray? {
        val n = 1 shl z
        if (y < 0 || y >= n) return null
        val xx = ((x % n) + n) % n
        val key = "$z/$xx/$y"
        demCache.get(key)?.let { return it }
        val bytes = VectorTopo.demTile(z, xx, y) ?: return null
        val opts = BitmapFactory.Options().apply { inPremultiplied = false }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val px = IntArray(SIZE * SIZE)
        bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        bmp.recycle()
        val out = FloatArray(SIZE * SIZE) { i ->
            val c = px[i]
            ((c shr 16) and 0xff) * 256f + ((c shr 8) and 0xff) + (c and 0xff) / 256f - 32768f
        }
        demCache.put(key, out)
        return out
    }

    /**
     * Encoded vector tile; empty array when there are no lines (sea, flat). Null if no elevation data.
     * [complete] is false when a neighbouring elevation tile couldn't be had: the edges are then
     * approximate, so the caller shouldn't keep the result.
     */
    class Result(val mvt: ByteArray, val complete: Boolean)

    fun tile(z: Int, x: Int, y: Int): Result? {
        val centre = dem(z, x, y) ?: return null
        val grid = FloatArray(G * G)
        val tiles = HashMap<Long, FloatArray?>()
        fun around(dx: Int, dy: Int): FloatArray? =
            if (dx == 0 && dy == 0) centre
            else tiles.getOrPut(((dx + 1) * 3 + dy + 1).toLong()) { dem(z, x + dx, y + dy) }
        for (gy in 0 until G) {
            val py = gy - B
            val ty = if (py < 0) -1 else if (py >= SIZE) 1 else 0
            for (gx in 0 until G) {
                val px = gx - B
                val tx = if (px < 0) -1 else if (px >= SIZE) 1 else 0
                val t = around(tx, ty)
                grid[gy * G + gx] = if (t != null) {
                    t[(py - ty * SIZE) * SIZE + (px - tx * SIZE)]
                } else {
                    centre[py.coerceIn(0, SIZE - 1) * SIZE + px.coerceIn(0, SIZE - 1)]
                }
            }
        }
        // Two passes of 3x3 smoothing take the stair-steps and SRTM noise out of the lines.
        var v = grid
        repeat(2) {
            val src = v
            val dst = FloatArray(G * G)
            for (gy in 1 until G - 1) for (gx in 1 until G - 1) {
                var s = 0f
                for (oy in -1..1) for (ox in -1..1) s += src[(gy + oy) * G + gx + ox]
                dst[gy * G + gx] = s / 9f
            }
            v = dst
        }
        // Nodes are pixel centres 0..256 (grid index +B); cells 0..255.
        val sm = v
        fun at(p: Int, q: Int) = sm[(q + B) * G + p + B]
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (q in 0..SIZE) for (p in 0..SIZE) { val e = at(p, q); if (e < lo) lo = e; if (e > hi) hi = e }

        val (step, index) = intervals(z)
        val first = maxOf(step, (ceil(lo / step) * step).toInt())
        val lines = ArrayList<Pair<Int, List<FloatArray>>>()
        var level = first
        while (level <= floor(hi)) {
            for (line in trace(level.toFloat(), ::at)) if (!tiny(line)) lines += level to line
            level += step
        }
        val complete = tiles.values.all { it != null } && tiles.size == 8
        if (lines.isEmpty()) return Result(ByteArray(0), complete)
        return Result(encode(lines, index, z), complete)
    }

    /** Small closed loops (under ~4 px across) are noise at this scale. */
    private fun tiny(line: List<FloatArray>): Boolean {
        val a = line.first(); val b = line.last()
        if (a[0] != b[0] || a[1] != b[1]) return false
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (p in line) { x0 = minOf(x0, p[0]); x1 = maxOf(x1, p[0]); y0 = minOf(y0, p[1]); y1 = maxOf(y1, p[1]) }
        return x1 - x0 < 4f && y1 - y0 < 4f
    }

    /** One round of Chaikin corner cutting; the end points stay put so lines still meet at tile edges. */
    private fun chaikin(pts: List<FloatArray>): List<FloatArray> {
        if (pts.size < 3) return pts
        val closed = pts.first()[0] == pts.last()[0] && pts.first()[1] == pts.last()[1]
        val out = ArrayList<FloatArray>(pts.size * 2)
        if (!closed) out += pts.first()
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            out += floatArrayOf(0.75f * a[0] + 0.25f * b[0], 0.75f * a[1] + 0.25f * b[1])
            out += floatArrayOf(0.25f * a[0] + 0.75f * b[0], 0.25f * a[1] + 0.75f * b[1])
        }
        if (closed) out += out.first() else out += pts.last()
        return out
    }

    /** Marching squares at one level; segments joined into polylines (points in pixel units). */
    private fun trace(level: Float, at: (Int, Int) -> Float): List<List<FloatArray>> {
        // Edge ids: horizontal edge from node (p,q) to (p+1,q) = (q*S1+p)*2; vertical (p,q)-(p,q+1) = ...*2+1.
        val s1 = SIZE + 1
        fun h(p: Int, q: Int) = (q * s1 + p) * 2
        fun vt(p: Int, q: Int) = (q * s1 + p) * 2 + 1
        val point = HashMap<Int, FloatArray>()
        fun pt(id: Int, p: Int, q: Int): Int {
            if (id !in point) {
                val horiz = id % 2 == 0
                val a = at(p, q)
                val b = if (horiz) at(p + 1, q) else at(p, q + 1)
                val t = ((level - a) / (b - a)).coerceIn(0f, 1f)
                point[id] = if (horiz) floatArrayOf(p + t, q.toFloat()) else floatArrayOf(p.toFloat(), q + t)
            }
            return id
        }
        val segA = ArrayList<Int>(); val segB = ArrayList<Int>()
        fun seg(a: Int, b: Int) { segA += a; segB += b }
        for (q in 0 until SIZE) for (p in 0 until SIZE) {
            val tl = at(p, q); val tr = at(p + 1, q); val br = at(p + 1, q + 1); val bl = at(p, q + 1)
            val c = (if (tl >= level) 8 else 0) or (if (tr >= level) 4 else 0) or
                (if (br >= level) 2 else 0) or (if (bl >= level) 1 else 0)
            if (c == 0 || c == 15) continue
            when (c) {
                1, 14 -> seg(pt(vt(p, q), p, q), pt(h(p, q + 1), p, q + 1))
                2, 13 -> seg(pt(h(p, q + 1), p, q + 1), pt(vt(p + 1, q), p + 1, q))
                3, 12 -> seg(pt(vt(p, q), p, q), pt(vt(p + 1, q), p + 1, q))
                4, 11 -> seg(pt(h(p, q), p, q), pt(vt(p + 1, q), p + 1, q))
                6, 9 -> seg(pt(h(p, q), p, q), pt(h(p, q + 1), p, q + 1))
                7, 8 -> seg(pt(vt(p, q), p, q), pt(h(p, q), p, q))
                5, 10 -> {
                    val left = pt(vt(p, q), p, q); val top = pt(h(p, q), p, q)
                    val right = pt(vt(p + 1, q), p + 1, q); val bottom = pt(h(p, q + 1), p, q + 1)
                    // 5: top-right and bottom-left high. 10: top-left and bottom-right high.
                    val centreHigh = (tl + tr + br + bl) / 4f >= level
                    if ((c == 5) == centreHigh) { seg(top, left); seg(bottom, right) }
                    else { seg(top, right); seg(left, bottom) }
                }
            }
        }
        // Join: each edge point belongs to at most two segments.
        val byEnd = HashMap<Int, IntArray>()
        for (i in segA.indices) for (e in intArrayOf(segA[i], segB[i])) {
            val l = byEnd[e]
            byEnd[e] = if (l == null) intArrayOf(i, -1) else intArrayOf(l[0], i)
        }
        val used = BooleanArray(segA.size)
        val out = ArrayList<List<FloatArray>>()
        fun other(seg: Int, end: Int) = if (segA[seg] == end) segB[seg] else segA[seg]
        fun next(end: Int, from: Int): Int {
            val l = byEnd[end] ?: return -1
            return if (l[0] != from && l[0] >= 0 && !used[l[0]]) l[0] else if (l[1] != from && l[1] >= 0 && !used[l[1]]) l[1] else -1
        }
        for (i in segA.indices) {
            if (used[i]) continue
            used[i] = true
            val ids = ArrayDeque<Int>().apply { add(segA[i]); add(segB[i]) }
            var seg = i
            var end = segB[i]
            while (true) { val n = next(end, seg); if (n < 0) break; used[n] = true; end = other(n, end); ids.addLast(end); seg = n }
            seg = i; end = segA[i]
            while (true) { val n = next(end, seg); if (n < 0) break; used[n] = true; end = other(n, end); ids.addFirst(end); seg = n }
            out += ids.map { point[it]!! }
        }
        return out
    }

    // ---- Mapbox Vector Tile encoding ----------------------------------------------------

    private fun encode(lines: List<Pair<Int, List<FloatArray>>>, index: Int, z: Int): ByteArray {
        val scale = EXTENT.toFloat() / SIZE
        val values = ArrayList<Int>() // int values, deduplicated
        fun valueIdx(v: Int): Int { val i = values.indexOf(v); if (i >= 0) return i; values += v; return values.size - 1 }
        val layer = ByteArrayOutputStream()
        val features = ArrayList<ByteArray>()
        for ((ele, pts) in lines) {
            val simple = simplify(chaikin(pts).map { floatArrayOf((it[0] + 0.5f) * scale, (it[1] + 0.5f) * scale) }, 3f)
            val coords = ArrayList<IntArray>()
            for (p in simple) {
                val c = intArrayOf(p[0].roundToInt(), p[1].roundToInt())
                if (coords.isEmpty() || coords.last()[0] != c[0] || coords.last()[1] != c[1]) coords += c
            }
            if (coords.size < 2) continue
            val geom = ArrayList<Int>()
            geom += command(1, 1); geom += zig(coords[0][0]); geom += zig(coords[0][1])
            geom += command(2, coords.size - 1)
            for (k in 1 until coords.size) { geom += zig(coords[k][0] - coords[k - 1][0]); geom += zig(coords[k][1] - coords[k - 1][1]) }
            val idx = if (ele % index == 0) 1 else 0
            val lvl = if (z < 12 || ele % 40 == 0) 1 else 0
            val tags = intArrayOf(0, valueIdx(ele), 1, valueIdx(idx), 2, valueIdx(lvl))
            val f = ByteArrayOutputStream()
            packed(f, 2, tags.toList())
            tag(f, 3, 0); varint(f, 2L) // LINESTRING
            packed(f, 4, geom)
            features += f.toByteArray()
        }
        if (features.isEmpty()) return ByteArray(0)
        tag(layer, 15, 0); varint(layer, 2L)
        bytesField(layer, 1, "contour".toByteArray())
        features.forEach { bytesField(layer, 2, it) }
        for (k in listOf("ele", "idx", "lvl")) bytesField(layer, 3, k.toByteArray())
        for (v in values) {
            val vb = ByteArrayOutputStream(); tag(vb, 4, 0); varint(vb, v.toLong())
            bytesField(layer, 4, vb.toByteArray())
        }
        tag(layer, 5, 0); varint(layer, EXTENT.toLong())
        val tile = ByteArrayOutputStream()
        bytesField(tile, 3, layer.toByteArray())
        return tile.toByteArray()
    }

    private fun command(id: Int, count: Int) = (id and 7) or (count shl 3)
    private fun zig(n: Int) = (n shl 1) xor (n shr 31)

    private fun varint(o: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) { o.write(((v and 0x7f) or 0x80).toInt()); v = v ushr 7 }
        o.write(v.toInt())
    }

    private fun tag(o: ByteArrayOutputStream, field: Int, wire: Int) = varint(o, ((field shl 3) or wire).toLong())

    private fun bytesField(o: ByteArrayOutputStream, field: Int, b: ByteArray) {
        tag(o, field, 2); varint(o, b.size.toLong()); o.write(b)
    }

    private fun packed(o: ByteArrayOutputStream, field: Int, vals: List<Int>) {
        val b = ByteArrayOutputStream()
        vals.forEach { varint(b, it.toLong() and 0xffffffffL) }
        bytesField(o, field, b.toByteArray())
    }

    /** Douglas-Peucker. */
    private fun simplify(pts: List<FloatArray>, tol: Float): List<FloatArray> {
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size); keep[0] = true; keep[pts.size - 1] = true
        val stack = ArrayDeque<IntArray>().apply { add(intArrayOf(0, pts.size - 1)) }
        val t2 = tol * tol
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast().let { it[0] to it[1] }
            if (b <= a + 1) continue
            val ax = pts[a][0]; val ay = pts[a][1]; val dx = pts[b][0] - ax; val dy = pts[b][1] - ay
            val len2 = dx * dx + dy * dy
            var best = -1; var bestD = t2
            for (i in a + 1 until b) {
                val px = pts[i][0] - ax; val py = pts[i][1] - ay
                val d = if (len2 == 0f) px * px + py * py else {
                    val cr = px * dy - py * dx; cr * cr / len2
                }
                if (d > bestD) { bestD = d; best = i }
            }
            if (best >= 0) { keep[best] = true; stack += intArrayOf(a, best); stack += intArrayOf(best, b) }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }
}
