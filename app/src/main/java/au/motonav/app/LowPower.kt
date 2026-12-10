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

    /** Dark (inverted) raster map, or back to normal. Call again after every style load. */
    fun applyToStyle(style: Style, dark: Boolean) {
        for (l in style.layers) when (l) {
            is RasterLayer -> l.setProperties(
                PropertyFactory.rasterBrightnessMin(if (dark) 1f else 0f),
                PropertyFactory.rasterBrightnessMax(if (dark) 0f else 1f),
                PropertyFactory.rasterHueRotate(if (dark) 180f else 0f),
                PropertyFactory.rasterSaturation(if (dark) -0.2f else 0f),
                PropertyFactory.rasterContrast(if (dark) 0.1f else 0f),
            )
            is BackgroundLayer -> l.setProperties(
                PropertyFactory.backgroundColor(if (dark) "#000000" else BACKGROUND),
            )
            else -> {}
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
