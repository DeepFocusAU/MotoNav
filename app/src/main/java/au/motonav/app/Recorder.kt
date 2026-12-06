package au.motonav.app

import android.content.ContentValues
import android.content.Context
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class RecPoint(val lat: Double, val lon: Double, val ele: Double?, val timeMs: Long)

data class SavedRide(val location: String, val name: String, val gpx: String)

data class RecState(
    val recording: Boolean = false,
    val points: List<RecPoint> = emptyList(),
    val distanceM: Double = 0.0,
    val startMs: Long = 0L,
)

/**
 * Holds the track being recorded. Fed by [RecordingService] (live GPS, keeps running with the
 * screen off) or directly by the simulator.
 */
object Recorder {
    private val _state = MutableStateFlow(RecState())
    val state: StateFlow<RecState> = _state

    /** Ignore fixes worse than this, and moves shorter than this, to keep jitter out. */
    private const val MAX_ACCURACY_M = 30f
    private const val MIN_STEP_M = 5.0

    fun start() {
        _state.value = RecState(recording = true, startMs = System.currentTimeMillis())
    }

    fun add(loc: Location) {
        val s = _state.value
        if (!s.recording) return
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return
        val p = RecPoint(loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else null, loc.time)
        val last = s.points.lastOrNull()
        val step = last?.let { TrackSimulator.distanceM(GpxPoint(it.lat, it.lon), GpxPoint(p.lat, p.lon)) } ?: 0.0
        if (last != null && step < MIN_STEP_M) return
        _state.value = s.copy(points = s.points + p, distanceM = s.distanceM + step)
    }

    /** Stops recording and saves the track. Returns what was saved, or null if empty. */
    fun stop(ctx: Context): SavedRide? {
        val s = _state.value
        _state.value = s.copy(recording = false)
        if (s.points.size < 2) return null
        val name = "MotoNav " + SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date(s.startMs))
        val xml = toGpx(name, s.points)
        return SavedRide(save(ctx, "$name.gpx".replace(' ', '_'), xml), name, xml)
    }

    fun clear() { _state.value = RecState() }

    private fun toGpx(name: String, pts: List<RecPoint>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<gpx version=\"1.1\" creator=\"MotoNav\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            append("<metadata><name>").append(name).append("</name></metadata>\n")
            append("<trk><name>").append(name).append("</name><trkseg>\n")
            pts.forEach { p ->
                append("<trkpt lat=\"%.7f\" lon=\"%.7f\">".format(Locale.US, p.lat, p.lon))
                p.ele?.let { append("<ele>%.1f</ele>".format(Locale.US, it)) }
                append("<time>").append(iso.format(Date(p.timeMs))).append("</time></trkpt>\n")
            }
            append("</trkseg></trk>\n</gpx>\n")
        }
    }

    /** Saves to Downloads/MotoNav on Android 10+, else the app's own files folder. */
    private fun save(ctx: Context, fileName: String, xml: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/gpx+xml")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MotoNav")
            }
            val uri: Uri? = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(xml.toByteArray()) }
                return "Downloads/MotoNav/$fileName"
            }
        }
        val dir = File(ctx.getExternalFilesDir(null), "recordings").apply { mkdirs() }
        File(dir, fileName).writeText(xml)
        return File(dir, fileName).absolutePath
    }
}
