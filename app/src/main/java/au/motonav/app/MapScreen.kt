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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import org.maplibre.android.geometry.LatLng
import org.maplibre.geojson.Point
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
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

    val tts = remember { TextToSpeech(context) { } }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    // Background offline maps.
    val offline = remember { OfflineMaps(context) }
    val offlineStatus by offline.status.collectAsState()
    var showOffline by remember { mutableStateOf(false) }
    var offlineWifiOnly by remember { mutableStateOf(offline.wifiOnly) }

    // Map mode (free look, north up) or Nav mode (follows you, heading up, turn-by-turn).
    var navMode by remember { mutableStateOf(false) }
    var headingUp by remember { mutableStateOf(false) }
    var bearing by remember { mutableStateOf(0.0) }
    var audioOn by remember { mutableStateOf(prefs.getBoolean("audio", true)) }
    fun setAudio(on: Boolean) { audioOn = on; prefs.edit().putBoolean("audio", on).apply(); if (!on) tts.stop() }
    var showSimSettings by remember { mutableStateOf(false) }
    var simBarVisible by remember { mutableStateOf(true) }

    // Voice prompts.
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

    fun say(text: String, id: String) {
        if (audioOn && navMode) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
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
                    if (reroute) say("Rerouting", "reroute") else navMode = true
                }
                .onFailure { Toast.makeText(context, "Couldn't find a route: ${it.message}", Toast.LENGTH_LONG).show() }
            routing = false
        }
    }

    val mapView = rememberMapViewWithLifecycle()
    val currentLayer = rememberUpdatedState(layer)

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
            CameraUpdateFactory.paddingTo(0.0, 160.0 * density, 0.0, (if (simMode) 160.0 else 120.0) * density)
        )
        if (simMode) {
            m.enableLocation(context, s, useGps = false)
            simulator?.let {
                val loc = it.locationAt(it.distanceM, 0.0)
                m.locationComponent.forceLocationUpdate(loc)
                fix = loc
            }
            m.locationComponent.cameraMode = followMode(navMode, headingUp)
        } else if (hasLocation) {
            m.enableLocation(context, s, useGps = true)
            m.locationComponent.cameraMode = followMode(navMode, headingUp)
            if (!navMode && !headingUp) m.animateCamera(CameraUpdateFactory.bearingTo(0.0))
        }
    }

    // Map mode vs Nav mode, and north-up vs heading-up.
    LaunchedEffect(navMode, headingUp, style) {
        val m = map ?: return@LaunchedEffect
        val lc = m.locationComponent
        if (!lc.isLocationComponentActivated) {
            if (!headingUp && !navMode) m.animateCamera(CameraUpdateFactory.bearingTo(0.0))
            return@LaunchedEffect
        }
        val cam = m.cameraPosition
        if (navMode) {
            lc.cameraMode = followMode(true, headingUp, moving = isMoving(fix, simMode))
            m.animateCamera(CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(cam).zoom(16.0).tilt(45.0).build()), 600)
        } else {
            // Leaving Nav: flat map, back out to a readable topo zoom.
            m.animateCamera(CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(cam).tilt(0.0).zoom(minOf(cam.zoom, 14.0))
                    .apply { if (!headingUp) bearing(0.0) }.build()), 500)
            lc.cameraMode = if (headingUp) followMode(false, true, moving = isMoving(fix, simMode))
            else if (lc.cameraMode != CameraMode.NONE) CameraMode.TRACKING else CameraMode.NONE
        }
    }

    // Heading-up while standing still uses the phone's compass; once moving, the GPS course.
    val moving = isMoving(fix, simMode)
    LaunchedEffect(moving, navMode, headingUp) {
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (!lc.isLocationComponentActivated || !(navMode || headingUp)) return@LaunchedEffect
        if (lc.cameraMode != CameraMode.NONE) lc.cameraMode = followMode(navMode, headingUp, moving)
    }

    // Background topo download: a corridor along the visible tracks and the active route.
    LaunchedEffect(gpx, activeRoute, layer) {
        if (layer != BaseLayer.NSW_TOPO) return@LaunchedEffect
        gpx?.tracks?.forEach { offline.enqueueTrack(it.points, it.name) }
        activeRoute?.let { offline.enqueueTrack(it.points, "Route") }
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
            say("In %d metres, %s".format(((d / 100).toInt() * 100).coerceAtLeast(100), m.verbal), "far$i")
        } else if (d <= 90 && announced.add("now$i")) {
            say(m.verbal, "now$i")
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
        lc.cameraMode = followMode(navMode, headingUp)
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
        val top = if (activeRoute != null && navMode) 104.dp else 12.dp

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
                            if (hit == null) simBarVisible = true
                            hit != null
                        }
                        m.addOnMapLongClickListener { latLng -> routeDest = latLng; true }
                        m.addOnCameraMoveListener { bearing = m.cameraPosition.bearing }
                        m.addOnCameraIdleListener {
                            bearing = m.cameraPosition.bearing
                            if (currentLayer.value == BaseLayer.NSW_TOPO && m.cameraPosition.zoom >= 9) {
                                offline.enqueueView(m.projection.visibleRegion.latLngBounds)
                            }
                        }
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
                            it.cameraMode = followMode(navMode, headingUp)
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
        activeRoute?.takeIf { navMode }?.let { r ->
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
                    TextButton(onClick = { activeRoute = null; simRunning = false; navMode = false; simMode = false; fix = null }) {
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

        // Right-hand controls: compass, mode, SIM/LIVE, settings, background download indicator.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = top, end = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live compass: the needle points north. Tap to switch north-up / heading-up.
            Surface(
                onClick = { headingUp = !headingUp },
                shape = androidx.compose.foundation.shape.CircleShape,
                shadowElevation = 3.dp,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.graphicsLayer { rotationZ = -bearing.toFloat() },
                    ) {
                        Text("N", color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Text("▲", color = Color(0xFFD32F2F), style = MaterialTheme.typography.labelSmall)
                        Text("▼", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Map / Nav mode.
            Surface(
                onClick = { navMode = !navMode },
                shape = RoundedCornerShape(20.dp),
                color = if (navMode) Color(0xFF1565C0) else MaterialTheme.colorScheme.surface,
                contentColor = if (navMode) Color.White else MaterialTheme.colorScheme.onSurface,
                shadowElevation = 3.dp,
            ) {
                Text(
                    if (navMode) "NAV" else "MAP",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            // SIM / LIVE.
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
                shape = RoundedCornerShape(20.dp),
                color = if (simMode) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp,
            ) {
                Text(
                    if (simMode) "SIM" else "LIVE",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Settings.
            Surface(onClick = { showSettings = true }, shape = RoundedCornerShape(20.dp), shadowElevation = 3.dp) {
                Text("⚙", modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.headlineSmall)
            }

            // Background map download: only shown while there is something to download.
            if (offlineStatus.queued > 0) {
                Surface(
                    onClick = { showOffline = true },
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 3.dp,
                    color = if (offlineStatus.active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                ) {
                    Text(
                        when {
                            offlineStatus.paused -> "⏸ maps"
                            offlineStatus.waitingForWifi -> "⬇ Wi-Fi"
                            else -> "⬇ %,d".format(offlineStatus.queued)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Zoom buttons, right side, above REC.
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = fabSize + 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            listOf("+" to 1.0, "−" to -1.0).forEach { (label, dz) ->
                Surface(
                    onClick = { map?.animateCamera(CameraUpdateFactory.zoomBy(dz), 250) },
                    shape = androidx.compose.foundation.shape.CircleShape,
                    shadowElevation = 3.dp,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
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
                        Row(
                            Modifier.fillMaxWidth().clickable { setAudio(!audioOn) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = audioOn, onCheckedChange = { setAudio(it) })
                            Text("Voice prompts", style = MaterialTheme.typography.bodyLarge)
                        }
                        HorizontalDivider()
                        TextButton(onClick = { showSettings = false; showOffline = true }) {
                            Text("Offline maps…")
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } },
            )
        }

        if (showOffline) {
            val st = offlineStatus
            AlertDialog(
                onDismissRequest = { showOffline = false },
                title = { Text("Offline maps") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "NSW Topo downloads by itself in the background: the area you look at, " +
                                "and a corridor along your visible tracks and route.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            when {
                                st.paused -> "Paused. %,d tiles waiting.".format(st.queued)
                                st.waitingForWifi -> "Waiting for Wi-Fi. %,d tiles waiting.".format(st.queued)
                                st.queued > 0 -> "Downloading: %,d tiles to go%s.".format(st.queued, if (st.current.isNotBlank()) " (${st.current})" else "")
                                else -> "Up to date."
                            },
                            fontWeight = FontWeight.Bold,
                        )
                        Text("Saved on this phone: %,d tiles, %.0f MB".format(st.savedTiles, st.savedBytes / 1e6))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = offlineWifiOnly, onCheckedChange = { offlineWifiOnly = it; offline.wifiOnly = it })
                            Text("Only download on Wi-Fi")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { offline.paused = !st.paused }) { Text(if (st.paused) "Resume" else "Pause") }
                            OutlinedButton(onClick = { offline.clearSaved() }) { Text("Clear saved") }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showOffline = false }) { Text("Close") } },
            )
        }

        // Simulator: a small play bar that hides itself while playing (tap the map to bring it back).
        // Track, speed and restart live in an optional popup.
        LaunchedEffect(simRunning, simBarVisible) {
            if (simRunning && simBarVisible) { delay(4000); simBarVisible = false }
        }
        if (simMode && simulator != null) {
            val sim = simulator
            fun restart() {
                simRunning = false
                sim.reset()
                simDistanceM = 0.0
                map?.locationComponent?.let {
                    if (it.isLocationComponentActivated) {
                        it.forceLocationUpdate(sim.locationAt(0.0, 0.0))
                        it.cameraMode = followMode(navMode, headingUp)
                    }
                }
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = fabSize + 104.dp),
                shape = RoundedCornerShape(28.dp),
                shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                    Surface(
                        onClick = {
                            if (sim.finished) sim.reset()
                            simRunning = !simRunning
                            simBarVisible = true
                        },
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(if (simRunning) "❚❚" else if (sim.finished) "↻" else "▶", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    if (simBarVisible || !simRunning) {
                        Text(
                            "%.1f / %.1f km".format(simDistanceM / 1000, sim.totalM / 1000),
                            modifier = Modifier.padding(horizontal = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                        )
                        Surface(
                            onClick = { showSimSettings = true },
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = Color.Transparent,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) { Text("⋯", style = MaterialTheme.typography.headlineSmall) }
                        }
                    }
                }
            }
            if (showSimSettings) {
                AlertDialog(
                    onDismissRequest = { showSimSettings = false },
                    title = { Text("Simulator") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Riding", style = MaterialTheme.typography.titleSmall)
                            Text(
                                sim.track.name + if ((gpx?.tracks?.size ?: 0) > 1 && activeRoute == null) "  ▾ change" else "",
                                modifier = Modifier.clickableIf((gpx?.tracks?.size ?: 0) > 1 && activeRoute == null) {
                                    showSimSettings = false; showTrackPicker = true
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text("Speed", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(60, 100, 300).forEach { v ->
                                    FilterChip(
                                        selected = simSpeedKmh == v,
                                        onClick = { simSpeedKmh = v },
                                        label = { Text(if (v == 300) "Fast" else "$v km/h", maxLines = 1) },
                                    )
                                }
                            }
                            OutlinedButton(onClick = { restart(); showSimSettings = false }) { Text("Back to start") }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showSimSettings = false }) { Text("Close") } },
                )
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

/** Nav mode and heading-up both turn the map with the direction of travel. */
private fun followMode(navMode: Boolean, headingUp: Boolean, moving: Boolean = true): Int = when {
    !(navMode || headingUp) -> CameraMode.TRACKING
    moving -> CameraMode.TRACKING_GPS
    else -> CameraMode.TRACKING_COMPASS
}

/** Simulated fixes always count as moving; real GPS needs a course and some speed. */
private fun isMoving(fix: Location?, simMode: Boolean): Boolean =
    simMode || (fix != null && fix.hasBearing() && fix.speed > 2f)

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
