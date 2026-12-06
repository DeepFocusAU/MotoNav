package au.motonav.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PointF
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.VibrationEffect
import android.speech.tts.TextToSpeech
import android.os.Vibrator
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import org.maplibre.android.geometry.LatLng
import org.maplibre.geojson.Point
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/** Blue Mountains, NSW: a sensible first view for the spike. */
private val START = LatLng(-33.70, 150.30)

data class WaypointInfo(val name: String, val desc: String)

@Composable
fun MapScreen(incomingGpx: Uri? = null, onIncomingHandled: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("motonav", Context.MODE_PRIVATE) }
    var layer by remember {
        mutableStateOf(runCatching { BaseLayer.valueOf(prefs.getString("layer", null) ?: "") }.getOrDefault(BaseLayer.NSW_TOPO))
    }
    var showSettings by remember { mutableStateOf(false) }
    val library = remember { Library(context) }
    var items by remember { mutableStateOf(library.load()) }
    val gpx = remember(items) { items.visibleGpx() }
    var showLibrary by remember { mutableStateOf(false) }
    var zoomTarget by remember { mutableStateOf<GpxData?>(null) }
    var selectedWpt by remember { mutableStateOf<WaypointInfo?>(null) }
    var selectedWptLatLng by remember { mutableStateOf<LatLng?>(null) }

    // Simulator: ride along a GPX track instead of using the real GPS.
    var simMode by remember { mutableStateOf(false) }
    var simRunning by remember { mutableStateOf(false) }
    var simTrackIndex by remember { mutableStateOf(0) }
    var simSpeedKmh by remember { mutableStateOf(60) }
    var simDistanceM by remember { mutableStateOf(0.0) }
    var showTrackPicker by remember { mutableStateOf(false) }
    // Turn-by-turn route, when one is active. It takes over from the GPX track for following and SIM.
    var activeRoute by remember { mutableStateOf<RouteResult?>(null) }
    var routeDest by remember { mutableStateOf<LatLng?>(null) }
    var routeProfile by remember { mutableStateOf(RouteProfile.GRAVEL) }
    var routing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val activeTrack = remember(gpx, simTrackIndex, activeRoute) {
        activeRoute?.track ?: gpx?.tracks?.getOrNull(simTrackIndex)
    }
    val simulator = remember(activeTrack) { activeTrack?.let { TrackSimulator(it) } }
    // The track being followed (the same one the simulator rides).
    val follower = remember(activeTrack) { activeTrack?.let { TrackFollower(it) } }
    var followTrack by remember { mutableStateOf(true) }

    // Latest position, from GPS or the simulator: drives the dashboard.
    var fix by remember { mutableStateOf<Location?>(null) }
    val rec by Recorder.state.collectAsState()

    // Offline map areas.
    val offline = remember { OfflineMaps(context) }
    var showOffline by remember { mutableStateOf(false) }
    var savedAreas by remember { mutableStateOf<List<SavedArea>>(emptyList()) }
    var downloadStatus by remember { mutableStateOf<String?>(null) }
    fun refreshAreas() { savedAreas = offline.list() }
    val onAreaProgress: (SavedArea) -> Unit = { a ->
        downloadStatus = if (a.complete) "Saved: %.0f MB. Works with no signal.".format(a.bytes / 1e6)
        else "Downloading %,d of %,d tiles (%.0f MB)".format(a.completed, a.required, a.bytes / 1e6)
        refreshAreas()
    }

    // Voice prompts.
    val tts = remember { TextToSpeech(context) { } }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    val announced = remember(activeRoute) { mutableSetOf<String>() }

    fun importGpx(uri: Uri) {
        runCatching { library.importUri(uri, items) }
            .onSuccess {
                items = it
                val added = it.first().data
                simTrackIndex = 0
                simRunning = false
                selectedWpt = null
                zoomTarget = added
                Toast.makeText(
                    context,
                    "Loaded ${added.tracks.size} tracks, ${added.waypoints.size} waypoints",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .onFailure { Toast.makeText(context, "Couldn't read GPX: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    val openGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importGpx(it) }
    }

    LaunchedEffect(incomingGpx) {
        incomingGpx?.let { importGpx(it); onIncomingHandled() }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var hasLocation by remember { mutableStateOf(context.hasLocationPermission()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted -> hasLocation = granted.values.any { it } }

    LaunchedEffect(Unit) {
        if (!hasLocation) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
    }

    fun startRoute(dest: LatLng, profile: RouteProfile, reroute: Boolean = false) {
        if (!Router.available(context)) {
            Toast.makeText(context, "No offline routing data on this phone yet", Toast.LENGTH_LONG).show()
            return
        }
        val from = fix?.let { GpxPoint(it.latitude, it.longitude) }
            ?: map?.cameraPosition?.target?.let { GpxPoint(it.latitude, it.longitude) }
            ?: return
        routing = true
        scope.launch {
            runCatching { Router.route(context, from, GpxPoint(dest.latitude, dest.longitude), profile) }
                .onSuccess { r ->
                    activeRoute = r
                    followTrack = true
                    simRunning = false
                    if (!reroute) zoomTarget = GpxData("", listOf(r.track), emptyList())
                    if (reroute) tts.speak("Rerouting", TextToSpeech.QUEUE_FLUSH, null, "reroute")
                }
                .onFailure { Toast.makeText(context, "Couldn't find a route: ${it.message}", Toast.LENGTH_LONG).show() }
            routing = false
        }
    }

    val mapView = rememberMapViewWithLifecycle()

    // (Re)load the style whenever the chosen base layer changes.
    LaunchedEffect(map, layer) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(layer.styleJson())) { loaded -> style = loaded }
    }

    // Draw the GPX on top of whichever base layer is showing.
    LaunchedEffect(style, gpx) {
        val s = style ?: return@LaunchedEffect
        s.showGpx(gpx ?: GpxData("", emptyList(), emptyList()))
    }
    LaunchedEffect(map, style, zoomTarget) {
        val m = map ?: return@LaunchedEffect
        val target = zoomTarget ?: return@LaunchedEffect
        if (style != null) {
            // Stop following the GPS so the camera stays on the trip.
            if (m.locationComponent.isLocationComponentActivated) m.locationComponent.cameraMode = CameraMode.NONE
            m.zoomTo(target)
            zoomTarget = null
        }
    }

    // Show the rider's position: real GPS in live mode, simulated fixes in sim mode.
    LaunchedEffect(style, hasLocation, simMode) {
        val m = map
        val s = style
        if (m == null || s == null) return@LaunchedEffect
        // Sit the rider in the lower-middle of the clear map area, above the bottom controls.
        val density = context.resources.displayMetrics.density
        m.moveCamera(
            CameraUpdateFactory.paddingTo(0.0, 160.0 * density, 0.0, (if (simMode) 300.0 else 120.0) * density)
        )
        if (simMode) {
            m.enableLocation(context, s, useGps = false)
            simulator?.let {
                val loc = it.locationAt(it.distanceM, 0.0)
                m.locationComponent.forceLocationUpdate(loc)
                fix = loc
            }
            m.locationComponent.cameraMode = CameraMode.TRACKING_GPS
        } else if (hasLocation) {
            m.enableLocation(context, s, useGps = true)
            // Back from the simulator: north up again.
            m.animateCamera(CameraUpdateFactory.bearingTo(0.0))
        }
    }

    // Live GPS for the dashboard (the map dot has its own engine).
    DisposableEffect(hasLocation, simMode) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener = LocationListener { fix = it }
        if (hasLocation && !simMode) {
            @SuppressLint("MissingPermission")
            fun register() = runCatching {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            }
            register()
        }
        onDispose { lm.removeUpdates(listener) }
    }

    // Draw the active route.
    LaunchedEffect(style, activeRoute) {
        style?.showRoute(activeRoute?.points)
    }

    // Draw the ride being recorded.
    LaunchedEffect(style, rec.points.size) {
        style?.showRecording(rec.points)
    }

    // Off-track alert: buzz once when the rider strays more than 100 m from the followed track.
    val progress = remember(fix, follower, followTrack) {
        val f = fix
        if (followTrack && f != null) follower?.progress(f.latitude, f.longitude) else null
    }
    val offTrack = (progress?.offTrackM ?: 0.0) > OFF_TRACK_M
    LaunchedEffect(offTrack) {
        if (offTrack) context.buzz()
    }

    // Turn-by-turn: the next manoeuvre ahead, voice prompts, and rerouting when off the route.
    val route = activeRoute
    val nextManeuver = remember(progress, route) {
        if (route == null || progress == null || follower == null) null
        else route.maneuvers.withIndex().firstOrNull { (_, m) -> follower.alongAt(m.beginIndex) > progress.alongM + 5 }
            ?.let { (i, m) -> Triple(i, m, follower.alongAt(m.beginIndex) - progress.alongM) }
    }
    LaunchedEffect(nextManeuver?.first, nextManeuver?.third?.let { (it / 50).toInt() }) {
        val (i, m, d) = nextManeuver ?: return@LaunchedEffect
        if (d < 600 && d > 150 && announced.add("far$i")) {
            tts.speak("In %d metres, %s".format(((d / 100).toInt() * 100).coerceAtLeast(100), m.verbal), TextToSpeech.QUEUE_FLUSH, null, "far$i")
        } else if (d <= 90 && announced.add("now$i")) {
            tts.speak(m.verbal, TextToSpeech.QUEUE_FLUSH, null, "now$i")
        }
    }
    LaunchedEffect(offTrack, route) {
        if (route == null || !offTrack || routing) return@LaunchedEffect
        delay(8000)  // still off the route after 8 s: work out a new one
        route.points.lastOrNull()?.let { startRoute(LatLng(it.lat, it.lon), route.profile, reroute = true) }
    }

    // Simulator clock: 4 fixes a second while playing.
    LaunchedEffect(simMode, simRunning, simulator) {
        val sim = simulator ?: return@LaunchedEffect
        simDistanceM = sim.distanceM
        if (!simMode || !simRunning) return@LaunchedEffect
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (!lc.isLocationComponentActivated) return@LaunchedEffect
        lc.cameraMode = CameraMode.TRACKING_GPS
        while (simRunning && !sim.finished) {
            delay(250)
            if (!simRunning || !simMode) break  // switched off while we were waiting
            val loc = sim.step(0.25, simSpeedKmh.toDouble())
            lc.forceLocationUpdate(loc)
            fix = loc
            Recorder.add(loc)
            simDistanceM = sim.distanceM
        }
        simRunning = false
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Scale touch targets for wider screens; the Note 10 (412 dp wide) uses the base size.
        val fabSize = if (maxWidth > 600.dp) 72.dp else 64.dp
        // Controls under the top bar move down while the turn-by-turn banner is showing.
        val top = if (activeRoute != null) 104.dp else 12.dp

        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { m ->
                        m.cameraPosition = CameraPosition.Builder().target(START).zoom(10.0).build()
                        m.uiSettings.isAttributionEnabled = true
                        m.uiSettings.isLogoEnabled = false
                        m.addOnMapClickListener { latLng ->
                            val pt: PointF = m.projection.toScreenLocation(latLng)
                            val hit = m.queryRenderedFeatures(pt, GPX_WAYPOINT_LAYER).firstOrNull()
                                ?: m.queryRenderedFeatures(
                                    android.graphics.RectF(pt.x - 40, pt.y - 40, pt.x + 40, pt.y + 40),
                                    GPX_WAYPOINT_LAYER,
                                ).firstOrNull()
                            selectedWptLatLng = (hit?.geometry() as? Point)?.let { LatLng(it.latitude(), it.longitude()) }
                            selectedWpt = hit?.let {
                                WaypointInfo(
                                    it.getStringProperty("name") ?: "",
                                    it.getStringProperty("desc") ?: "",
                                )
                            }
                            hit != null
                        }
                        m.addOnMapLongClickListener { latLng -> routeDest = latLng; true }
                        map = m
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Big, glove-friendly "centre on me" button, bottom right.
        FloatingActionButton(
            onClick = {
                if (hasLocation || simMode) {
                    map?.locationComponent?.let {
                        if (it.isLocationComponentActivated) {
                            it.cameraMode = if (simMode) CameraMode.TRACKING_GPS else CameraMode.TRACKING
                        }
                    }
                } else {
                    permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(20.dp)
                .size(fabSize),
        ) {
            Icon(Icons.Filled.LocationOn, contentDescription = "Centre on my location")
        }

        // Open a GPX file, bottom left.
        ExtendedFloatingActionButton(
            onClick = { if (items.isEmpty()) openGpx.launch(arrayOf("*/*")) else showLibrary = true },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(20.dp),
            text = { Text(if (items.isEmpty()) "Open GPX" else "My tracks", style = MaterialTheme.typography.titleMedium) },
            icon = {},
        )

        // Turn-by-turn banner over the top bar.
        activeRoute?.let { r ->
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(8.dp)
                    .fillMaxWidth(),
                colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF1565C0), contentColor = Color.White),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val nm = nextManeuver
                        Text(
                            nm?.let { formatDistance(it.third) } ?: "%.1f km".format(r.lengthKm),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            nm?.second?.instruction ?: "Route ready (${r.profile.label}), %.0f min".format(r.timeSec / 60),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2,
                        )
                    }
                    TextButton(onClick = { activeRoute = null; simRunning = false }) {
                        Text("End", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Route here: pick a profile, then go.
        routeDest?.let { dest ->
            AlertDialog(
                onDismissRequest = { routeDest = null },
                title = { Text("Route here") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (Router.available(context)) "Offline motorcycle route from " + (if (fix != null) "your position" else "the map centre") + "."
                            else "This phone has no offline routing data yet.",
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RouteProfile.entries.forEach { p ->
                                FilterChip(selected = routeProfile == p, onClick = { routeProfile = p }, label = { Text(p.label) })
                            }
                        }
                        Text(
                            when (routeProfile) {
                                RouteProfile.TAR -> "Sealed roads, avoids dirt."
                                RouteProfile.GRAVEL -> "Happy on gravel, avoids highways."
                                RouteProfile.ADVENTURE -> "Prefers tracks and fire trails, no highways."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (routing) Text("Working it out…", fontWeight = FontWeight.Bold)
                    }
                },
                confirmButton = {
                    TextButton(enabled = !routing, onClick = { startRoute(dest, routeProfile); routeDest = null }) { Text("Go") }
                },
                dismissButton = { TextButton(onClick = { routeDest = null }) { Text("Cancel") } },
            )
        }

        // Ride dashboard, top left. Tap it to pick the track to follow.
        Surface(
            onClick = { if ((gpx?.tracks?.size ?: 0) > 0) showTrackPicker = true },
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = top, start = 12.dp),
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 3.dp,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                val f = fix
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (f != null && f.hasSpeed()) "%.0f".format(f.speed * 3.6) else "--",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(" km/h", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text(
                    buildString {
                        append(if (f != null && f.hasBearing() && f.speed > 1) compass(f.bearing) else "-")
                        append("   ")
                        append(if (f != null && f.hasAltitude() && f.provider != "motonav-sim") "%.0f m".format(f.altitude) else "- m")
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                progress?.let { p ->
                    Text(
                        if (p.offTrackM > OFF_TRACK_M) "OFF TRACK %.0f m".format(p.offTrackM)
                        else "%.1f km to go".format(p.remainingM / 1000),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (p.offTrackM > OFF_TRACK_M) Color(0xFFD32F2F) else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Record button, right side above the centre-on-me button.
        Surface(
            onClick = {
                if (rec.recording) {
                    RecordingService.stop(context)
                    val saved = Recorder.stop(context)
                    saved?.let { r ->
                        runCatching { items = library.addBytes(r.gpx.toByteArray(), r.name, items) }
                    }
                    Recorder.clear()
                    Toast.makeText(
                        context,
                        saved?.let { "Ride saved to ${it.location} and My tracks" } ?: "Nothing recorded",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    Recorder.start()
                    if (!simMode) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                        if (hasLocation) RecordingService.start(context)
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = fabSize + 36.dp),
            shape = RoundedCornerShape(24.dp),
            color = if (rec.recording) Color(0xFFD32F2F) else MaterialTheme.colorScheme.surface,
            contentColor = if (rec.recording) Color.White else Color(0xFFD32F2F),
            shadowElevation = 3.dp,
        ) {
            Text(
                if (rec.recording) "■ %.1f km".format(rec.distanceM / 1000) else "● REC",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }

        // SIM / LIVE switch, top right.
        Surface(
            onClick = {
                if (!simMode && simulator == null) {
                    Toast.makeText(context, "Open a GPX with a track to use the simulator", Toast.LENGTH_SHORT).show()
                } else {
                    simMode = !simMode
                    simRunning = false
                    fix = null  // don't show stale numbers from the other mode
                }
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = top, end = 12.dp),
            shape = RoundedCornerShape(20.dp),
            color = if (simMode) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface,
            shadowElevation = 3.dp,
        ) {
            Text(
                if (simMode) "SIM" else "LIVE",
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }

        // Settings (map layer, offline maps), under the SIM switch.
        Surface(
            onClick = { showSettings = true },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = top + 52.dp, end = 12.dp),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 3.dp,
        ) {
            Text(
                "⚙",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.headlineSmall,
            )
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Settings") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Map", style = MaterialTheme.typography.titleSmall)
                        BaseLayer.entries.forEach { l ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { layer = l; prefs.edit().putString("layer", l.name).apply() },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.RadioButton(
                                    selected = layer == l,
                                    onClick = { layer = l; prefs.edit().putString("layer", l.name).apply() },
                                )
                                Text(l.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        HorizontalDivider()
                        TextButton(onClick = { showSettings = false; refreshAreas(); showOffline = true }) {
                            Text("Offline maps…")
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } },
            )
        }

        if (showOffline) {
            val bounds = map?.projection?.visibleRegion?.latLngBounds
            val tiles = bounds?.let { offline.estimateTiles(it, OfflineMaps.MIN_ZOOM, OfflineMaps.MAX_ZOOM) } ?: 0L
            AlertDialog(
                onDismissRequest = { showOffline = false },
                title = { Text("Offline maps") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (layer != BaseLayer.NSW_TOPO) {
                            Text("Switch to NSW Topo to save an area. OSM and OpenTopoMap don't allow bulk downloads.")
                        } else {
                            Text(
                                "Save the NSW Topo map for the area on screen (zoom 8 to 15): about %,d tiles, %.0f MB."
                                    .format(tiles, tiles * OfflineMaps.AVG_TILE_BYTES / 1e6),
                            )
                            if (tiles > OfflineMaps.MAX_TILES) Text("That's too big. Zoom in a bit first.", color = Color(0xFFD32F2F))
                        }
                        downloadStatus?.let { Text(it, fontWeight = FontWeight.Bold) }
                        if (savedAreas.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Saved areas", style = MaterialTheme.typography.titleSmall)
                            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                                items(savedAreas, key = { it.id }) { a ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(a.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                            Text(
                                                (if (a.complete) "Ready" else "%d%%".format(if (a.required > 0) a.completed * 100 / a.required else 0)) +
                                                    " · %.0f MB".format(a.bytes / 1e6),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        if (!a.complete) TextButton(onClick = { offline.resume(a, onAreaProgress) }) { Text("Resume") }
                                        TextButton(onClick = { offline.delete(a); refreshAreas() }) { Text("Delete") }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    if (layer == BaseLayer.NSW_TOPO && bounds != null && tiles in 1..OfflineMaps.MAX_TILES) {
                        TextButton(onClick = {
                            val c = bounds.center
                            val name = "NSW Topo %.2f, %.2f".format(c.latitude, c.longitude)
                            downloadStatus = "Starting download…"
                            offline.download(layer, bounds, name, onAreaProgress)
                            refreshAreas()
                        }) { Text("Download") }
                    }
                },
                dismissButton = { TextButton(onClick = { showOffline = false }) { Text("Close") } },
            )
        }

        // Simulator controls: a compact strip at the bottom, so the rider stays visible above it.
        if (simMode && simulator != null) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = fabSize + 96.dp)
                    .fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        simulator.track.name + if ((gpx?.tracks?.size ?: 0) > 1) "  ▾" else "",
                        modifier = Modifier.clickableIf((gpx?.tracks?.size ?: 0) > 1) { showTrackPicker = true },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (simulator.finished) simulator.reset()
                            simRunning = !simRunning
                        }) { Text(if (simRunning) "Pause" else if (simulator.finished) "Again" else "Play", maxLines = 1) }
                        TextButton(onClick = {
                            simRunning = false
                            simulator.reset()
                            simDistanceM = 0.0
                            map?.locationComponent?.let {
                                if (it.isLocationComponentActivated) {
                                    it.forceLocationUpdate(simulator.locationAt(0.0, 0.0))
                                    it.cameraMode = CameraMode.TRACKING_GPS
                                }
                            }
                        }) { Text("⏮", style = MaterialTheme.typography.titleLarge) }
                        Text(
                            "%.1f / %.1f km".format(simDistanceM / 1000, simulator.totalM / 1000),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(60, 100, 300).forEach { v ->
                            FilterChip(
                                selected = simSpeedKmh == v,
                                onClick = { simSpeedKmh = v },
                                label = { Text(if (v == 300) "Fast" else "$v km/h", maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }

        if (showLibrary) {
            AlertDialog(
                onDismissRequest = { showLibrary = false },
                title = { Text("My tracks") },
                text = {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(items, key = { it.id }) { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = item.visible,
                                    onCheckedChange = { v ->
                                        items = library.setVisible(items, item.id, v)
                                        simTrackIndex = 0
                                        simRunning = false
                                    },
                                )
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .clickable { zoomTarget = item.data; showLibrary = false },
                                ) {
                                    Text(item.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                                    Text(
                                        "${item.data.tracks.size} tracks · ${item.data.waypoints.size} waypoints · %.0f km".format(item.lengthKm),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                TextButton(onClick = {
                                    items = library.delete(items, item.id)
                                    simTrackIndex = 0
                                    simRunning = false
                                }) { Text("Delete") }
                            }
                            HorizontalDivider()
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLibrary = false; openGpx.launch(arrayOf("*/*")) }) { Text("Import GPX") }
                },
                dismissButton = { TextButton(onClick = { showLibrary = false }) { Text("Close") } },
            )
        }

        if (showTrackPicker) {
            AlertDialog(
                onDismissRequest = { showTrackPicker = false },
                title = { Text("Follow which track?") },
                text = {
                    Column {
                        gpx?.tracks?.forEachIndexed { i, t ->
                            TextButton(onClick = {
                                simRunning = false
                                simTrackIndex = i
                                followTrack = true
                                showTrackPicker = false
                            }) { Text(t.name, style = MaterialTheme.typography.bodyLarge) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showTrackPicker = false }) { Text("Cancel") } },
                dismissButton = {
                    TextButton(onClick = { followTrack = false; showTrackPicker = false }) { Text("Don't follow") }
                },
            )
        }

        // Waypoint details when one is tapped.
        selectedWpt?.let { w ->
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = top + 128.dp)
                    .fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(w.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (w.desc.isNotBlank()) Text(w.desc, style = MaterialTheme.typography.bodyLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        selectedWptLatLng?.let { ll ->
                            TextButton(onClick = { selectedWpt = null; routeDest = ll }) { Text("Route here") }
                        }
                        TextButton(onClick = { selectedWpt = null }) { Text("Close") }
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun MapLibreMap.enableLocation(context: Context, style: Style, useGps: Boolean) {
    val lc = locationComponent
    lc.activateLocationComponent(
        LocationComponentActivationOptions.builder(context, style)
            .useDefaultLocationEngine(useGps)
            .build()
    )
    lc.isLocationComponentEnabled = true
    lc.renderMode = RenderMode.GPS
    lc.cameraMode = CameraMode.TRACKING
}

private fun Context.hasLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

@Composable
private fun rememberMapViewWithLifecycle(): MapView {
    val context = LocalContext.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return mapView
}

private const val OFF_TRACK_M = 100.0

private fun compass(bearing: Float): String =
    listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((bearing % 360) + 360) % 360 / 45f + 0.5f).toInt() % 8]

private fun Context.buzz() {
    @Suppress("DEPRECATION")
    val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
    if (Build.VERSION.SDK_INT >= 26) {
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
    }
}

private fun Modifier.clickableIf(enabled: Boolean, onClick: () -> Unit): Modifier =
    if (enabled) this.clickable(onClick = onClick) else this

private fun formatDistance(m: Double): String =
    if (m >= 1000) "%.1f km".format(m / 1000) else "%d m".format(((m / 10).toInt() * 10).coerceAtLeast(10))
