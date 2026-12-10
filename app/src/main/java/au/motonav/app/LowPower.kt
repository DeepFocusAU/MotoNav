package au.motonav.app

import android.content.Intent
import android.os.BatteryManager
import androidx.compose.runtime.mutableStateOf
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer

/**
 * L/Power: a dark map and fewer redraws, to save the phone's battery on a ride.
 *
 * The Husky701 Dash (github.com/DeepFocusAU/husky701-dash) decides it when it's running: its
 * L/Power (the last step of its brightness cycle, on by itself below 25 % battery) is sent here as
 * launch extra / broadcast [EXTRA_ON]. Without the dash, MotoNav uses the same battery rule itself:
 * on below 25 %, off again at 30 %. Brightness is never changed.
 *
 * - The raster map is inverted (light paper becomes black, which is off on an OLED screen), with
 *   the hue turned back so water stays blue and forest green.
 * - The map draws at most [MAX_FPS] frames a second, and the location puck animates at that rate.
 */
object LowPower {
    const val ACTION = "au.motonav.app.action.LOW_POWER"
    const val EXTRA_ON = "au.motonav.app.extra.LOW_POWER_ON"

    const val AUTO_ON_PCT = 25
    const val AUTO_OFF_PCT = 30
    const val MAX_FPS = 15
    /** "No limit": above any screen's refresh rate. */
    private const val NORMAL_FPS = 240

    /** True while L/Power is on. Compose reads this. */
    val on = mutableStateOf(false)

    /** The dash's L/Power state, once the dash has said; it wins over the battery rule. */
    private var fromDash: Boolean? = null
    private var batteryLow = false

    /** A launch intent or broadcast from the dash. */
    fun readDash(intent: Intent?) {
        if (intent?.hasExtra(EXTRA_ON) != true) return
        fromDash = intent.getBooleanExtra(EXTRA_ON, false)
        update()
    }

    /** An ACTION_BATTERY_CHANGED intent (sticky, sent on every % change). */
    fun readBattery(intent: Intent?) {
        intent ?: return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val pct = level * 100 / scale
        if (pct < AUTO_ON_PCT) batteryLow = true else if (pct >= AUTO_OFF_PCT) batteryLow = false
        update()
    }

    private fun update() {
        val v = fromDash ?: batteryLow
        if (on.value != v) on.value = v
    }

    /**
     * Dark (inverted) raster map, or back to normal. Call again after every style load.
     * [vectorStyle]: the style's own colours are left alone (it is loaded as [darkStyleJson]).
     */
    fun applyToStyle(style: Style, dark: Boolean, vectorStyle: Boolean) {
        for (l in style.layers) when (l) {
            is RasterLayer -> l.setProperties(
                PropertyFactory.rasterBrightnessMin(if (dark) 1f else 0f),
                PropertyFactory.rasterBrightnessMax(if (dark) 0f else 1f),
                PropertyFactory.rasterHueRotate(if (dark) 180f else 0f),
                PropertyFactory.rasterSaturation(if (dark) -0.2f else 0f),
                PropertyFactory.rasterContrast(if (dark) 0.1f else 0f),
            )
            is BackgroundLayer -> if (!vectorStyle) l.setProperties(
                PropertyFactory.backgroundColor(if (dark) "#000000" else BACKGROUND),
            )
            else -> {}
        }
    }

    // ---- vector styles (MotoNav Topo): a dark copy of the style JSON ----

    /** True if the style draws vector layers, which need [darkStyleJson] (raster ones use paint props). */
    fun hasVectorLayers(json: String): Boolean =
        Regex("\"type\"\\s*:\\s*\"(fill|line|symbol|fill-extrusion|circle|hillshade)\"").containsMatchIn(json)

    private val colourRe = Regex("^(#[0-9a-fA-F]{3,8}|rgba?\\([^)]*\\)|hsla?\\([^)]*\\)|white|black)$")

    /**
     * The same style, dark: paper, water and parks go near black (lightness turned over, hues
     * kept), dark lines and text go light, light lines (roads) stay light so they stand out, text
     * halos go dark. Works inside expressions too, since it only rewrites colour strings in each
     * layer's paint. Hillshade's highlight and shadow swap back so slopes still read lit from the
     * same side.
     */
    fun darkStyleJson(json: String): String = runCatching { darkStyle(json) }.getOrDefault(json)

    private fun darkStyle(json: String): String {
        val style = org.json.JSONObject(json)
        val layers = style.optJSONArray("layers") ?: return json
        for (i in 0 until layers.length()) {
            val layer = layers.optJSONObject(i) ?: continue
            val paint = layer.optJSONObject("paint") ?: continue
            val type = layer.optString("type")
            if (type == "raster") continue                     // done with paint props in applyToStyle
            val keys = paint.keys().asSequence().toList()
            for (k in keys) {
                val mode = when {
                    type == "line" -> Mode.KEEP_LIGHT
                    k == "text-color" || k == "icon-color" -> Mode.KEEP_LIGHT
                    else -> Mode.INVERT
                }
                paint.put(k, darken(paint.get(k), mode))
            }
            if (type == "hillshade") {
                val hi = paint.opt("hillshade-highlight-color")
                val sh = paint.opt("hillshade-shadow-color")
                if (hi != null && sh != null) { paint.put("hillshade-highlight-color", sh); paint.put("hillshade-shadow-color", hi) }
            }
        }
        return style.toString()
    }

    private enum class Mode { INVERT, KEEP_LIGHT }

    /** Walks a paint value (a colour, or an expression holding colours). */
    private fun darken(v: Any, mode: Mode): Any = when (v) {
        is String -> if (colourRe.matches(v.trim())) (convert(v, mode) ?: v) else v
        is org.json.JSONArray -> org.json.JSONArray().also { out -> for (i in 0 until v.length()) out.put(darken(v.get(i), mode)) }
        is org.json.JSONObject -> {
            // legacy {"stops": [[z, colour], ...]} functions
            v.keys().asSequence().toList().forEach { k -> v.put(k, darken(v.get(k), mode)) }
            v
        }
        else -> v
    }

    private fun convert(c: String, mode: Mode): String? = invert(c, keepLight = mode == Mode.KEEP_LIGHT)

    /** One CSS colour, lightness turned over. Null if it can't be read (left as it is). */
    internal fun invert(c: String, keepLight: Boolean = false): String? {
        val rgba = parse(c.trim().lowercase()) ?: return null
        val (r, g, b, a) = rgba
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val l = (max + min) / 2f
        val d = max - min
        var h = 0f; var sat = 0f
        if (d > 1e-6f) {
            sat = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
            h = when (max) {
                r -> ((g - b) / d + (if (g < b) 6f else 0f))
                g -> ((b - r) / d + 2f)
                else -> ((r - g) / d + 4f)
            } * 60f
        }
        val l2 = (if (keepLight) maxOf(l, 1f - l) else 1f - l).coerceIn(0f, 1f)
        return "hsla(%.0f, %.0f%%, %.0f%%, %s)".format(java.util.Locale.US, h, sat * 100f, l2 * 100f,
            "%.3f".format(java.util.Locale.US, a).trimEnd('0').trimEnd('.').ifEmpty { "0" })
    }

    /** r, g, b, a in 0..1. */
    private fun parse(c: String): FloatArray? {
        when (c) {
            "white" -> return floatArrayOf(1f, 1f, 1f, 1f)
            "black" -> return floatArrayOf(0f, 0f, 0f, 1f)
        }
        if (c.startsWith("#")) {
            val h = c.substring(1)
            val full = when (h.length) {
                3, 4 -> h.map { "$it$it" }.joinToString("")
                6, 8 -> h
                else -> return null
            }
            val v = full.chunked(2).map { it.toIntOrNull(16) ?: return null }
            return floatArrayOf(v[0] / 255f, v[1] / 255f, v[2] / 255f, if (v.size > 3) v[3] / 255f else 1f)
        }
        val open = c.indexOf('(')
        if (open < 0 || !c.endsWith(")")) return null
        val fn = c.substring(0, open)
        val parts = c.substring(open + 1, c.length - 1).split(',').map { it.trim() }
        if (parts.size < 3) return null
        fun num(s: String, scale: Float): Float? =
            if (s.endsWith("%")) s.dropLast(1).toFloatOrNull()?.div(100f) else s.toFloatOrNull()?.div(scale)
        val a = if (parts.size > 3) num(parts[3], 1f) ?: return null else 1f
        return when (fn) {
            "rgb", "rgba" -> floatArrayOf(num(parts[0], 255f) ?: return null, num(parts[1], 255f) ?: return null,
                num(parts[2], 255f) ?: return null, a)
            "hsl", "hsla" -> {
                val h = parts[0].removeSuffix("deg").toFloatOrNull() ?: return null
                val sa = num(parts[1], 100f) ?: return null
                val li = num(parts[2], 100f) ?: return null
                val q = if (li < 0.5f) li * (1 + sa) else li + sa - li * sa
                val p = 2 * li - q
                fun hue(t0: Float): Float {
                    var t = t0; if (t < 0) t += 1f; if (t > 1) t -= 1f
                    return when { t < 1f / 6 -> p + (q - p) * 6 * t; t < 0.5f -> q; t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6; else -> p }
                }
                val hh = ((h % 360) + 360) % 360 / 360f
                floatArrayOf(hue(hh + 1f / 3), hue(hh), hue(hh - 1f / 3), a)
            }
            else -> null
        }
    }

    /** Fewer frames a second for the map and the location puck. */
    fun applyToMap(mapView: MapView, map: MapLibreMap?, low: Boolean) {
        runCatching { mapView.setMaximumFps(if (low) MAX_FPS else NORMAL_FPS) }
        map?.locationComponent?.takeIf { it.isLocationComponentActivated }?.let { lc ->
            runCatching { lc.setMaxAnimationFps(if (low) MAX_FPS else NORMAL_FPS) }
        }
    }

    /** The normal background colour, as in BaseLayer.styleJson(). */
    private const val BACKGROUND = "#efeadf"
}
