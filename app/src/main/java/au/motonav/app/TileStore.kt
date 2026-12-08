package au.motonav.app

import android.content.Context
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Downloaded topo tiles, one file each (tiles/LAYER/z/x/y). MapLibre's own cache only reuses tiles
 * it drew itself, so every map tile request goes through [interceptor]: a saved tile is served from
 * disk with no network; anything else goes to the server as normal.
 */
object TileStore {
    private lateinit var root: File

    fun init(ctx: Context) {
        root = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "tiles")
        VectorTopo.init(ctx, root)
        HttpRequestUtil.setOkHttpClient(
            OkHttpClient.Builder()
                .addInterceptor(VectorTopo.interceptor)
                .addInterceptor(interceptor)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build(),
        )
        // MapLibre skips tile requests when it thinks there's no network; saved tiles need them.
        MapLibre.setConnected(true)
    }

    fun file(layer: BaseLayer, z: Int, x: Int, y: Int) = File(root, "${layer.name}/$z/$x/$y")

    fun has(layer: BaseLayer, z: Int, x: Int, y: Int) = file(layer, z, x, y).let { it.exists() && it.length() > 0 }

    fun save(layer: BaseLayer, z: Int, x: Int, y: Int, data: ByteArray) {
        val f = file(layer, z, x, y)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".part")
        tmp.writeBytes(data)
        tmp.renameTo(f)
    }

    fun clear() { if (::root.isInitialized) root.deleteRecursively() }

    /** Matches a tile URL to a layer and z/x/y, from that layer's URL template. */
    private val patterns: List<Pair<BaseLayer, Regex>> by lazy {
        BaseLayer.entries.map { l ->
            val order = Regex("""\{([zxy])\}""").findAll(l.tileUrl).map { it.groupValues[1] }.toList()
            val rx = Regex.escape(l.tileUrl)
                .replace("{z}", "\\E(\\d+)\\Q").replace("{x}", "\\E(\\d+)\\Q").replace("{y}", "\\E(\\d+)\\Q")
            l to Regex("^$rx(?:\\?.*)?$").also { orders[l] = order }
        }
    }
    private val orders = HashMap<BaseLayer, List<String>>()

    private fun lookup(url: String): File? {
        for ((l, rx) in patterns) {
            val m = rx.find(url) ?: continue
            val o = orders[l] ?: continue
            val v = o.zip(m.groupValues.drop(1)).toMap()
            val f = file(l, v["z"]!!.toInt(), v["x"]!!.toInt(), v["y"]!!.toInt())
            return if (f.exists() && f.length() > 0) f else null
        }
        return null
    }

    private val interceptor = Interceptor { chain ->
        val req = chain.request()
        val f = if (::root.isInitialized) runCatching { lookup(req.url.toString()) }.getOrNull() else null
        if (f != null) {
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Cache-Control", "max-age=31536000")
                .body(f.readBytes().toResponseBody("image/png".toMediaType()))
                .build()
        } else {
            chain.proceed(req)
        }
    }
}
