package au.motonav.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PointF
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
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
import org.maplibre.android.geometry.LatLng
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
    var layer by remember { mutableStateOf(BaseLayer.NSW_TOPO) }
    var gpx by remember { mutableStateOf(GpxStore.load(context)) }
    var selectedWpt by remember { mutableStateOf<WaypointInfo?>(null) }
    var zoomToGpx by remember { mutableStateOf(false) }

    // Simulator: ride along a GPX track instead of using the real GPS.
    var simMode by remember { mutableStateOf(false) }
    var simRunning by remember { mutableStateOf(false) }
    var simTrackIndex by remember { mutableStateOf(0) }
    var simSpeedKmh by remember { mutableStateOf(60) }
    var simDistanceM by remember { mutableStateOf(0.0) }
    var showTrackPicker by remember { mutableStateOf(false) }
    val simulator = remember(gpx, simTrackIndex) {
        gpx?.tracks?.getOrNull(simTrackIndex)?.let { TrackSimulator(it) }
    }

    fun importGpx(uri: Uri) {
        runCatching { GpxStore.import(context, uri) }
            .onSuccess {
                gpx = it
                simTrackIndex = 0
                simRunning = false
                selectedWpt = null
                zoomToGpx = true
                Toast.makeText(
                    context,
                    "Loaded ${it.tracks.size} tracks, ${it.waypoints.size} waypoints",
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
        gpx?.let { s.showGpx(it) }
    }
    LaunchedEffect(map, style, zoomToGpx) {
        val m = map ?: return@LaunchedEffect
        if (zoomToGpx && style != null) {
            gpx?.let {
                // Stop following the GPS so the camera stays on the trip.
                if (m.locationComponent.isLocationComponentActivated) m.locationComponent.cameraMode = CameraMode.NONE
                m.zoomTo(it)
            }
            zoomToGpx = false
        }
    }

    // Show the rider's position: real GPS in live mode, simulated fixes in sim mode.
    LaunchedEffect(style, hasLocation, simMode) {
        val m = map
        val s = style
        if (m == null || s == null) return@LaunchedEffect
        if (simMode) {
            m.enableLocation(context, s, useGps = false)
            simulator?.let { m.locationComponent.forceLocationUpdate(it.locationAt(it.distanceM, 0.0)) }
            m.locationComponent.cameraMode = CameraMode.TRACKING_GPS
        } else if (hasLocation) {
            m.enableLocation(context, s, useGps = true)
        }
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
            lc.forceLocationUpdate(sim.step(0.25, simSpeedKmh.toDouble()))
            simDistanceM = sim.distanceM
        }
        simRunning = false
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Scale touch targets for wider screens; the Note 10 (412 dp wide) uses the base size.
        val fabSize = if (maxWidth > 600.dp) 72.dp else 64.dp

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
                            selectedWpt = hit?.let {
                                WaypointInfo(
                                    it.getStringProperty("name") ?: "",
                                    it.getStringProperty("desc") ?: "",
                                )
                            }
                            hit != null
                        }
                        map = m
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Layer switcher across the top, clear of the status bar / camera hole.
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp),
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 3.dp,
            shadowElevation = 3.dp,
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BaseLayer.entries.forEach { l ->
                    FilterChip(
                        selected = l == layer,
                        onClick = { layer = l },
                        label = { Text(l.label, style = MaterialTheme.typography.titleMedium) },
                    )
                }
            }
        }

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
            onClick = { openGpx.launch(arrayOf("*/*")) },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(20.dp),
            text = { Text(if (gpx == null) "Open GPX" else "GPX", style = MaterialTheme.typography.titleMedium) },
            icon = {},
        )

        // SIM / LIVE switch, top right under the layer chips.
        Surface(
            onClick = {
                if (!simMode && simulator == null) {
                    Toast.makeText(context, "Open a GPX with a track to use the simulator", Toast.LENGTH_SHORT).show()
                } else {
                    simMode = !simMode
                    simRunning = false
                    if (simMode && (gpx?.tracks?.size ?: 0) > 1) showTrackPicker = true
                }
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 72.dp, end = 12.dp),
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

        // Simulator controls.
        if (simMode && simulator != null) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = fabSize + 36.dp)
                    .fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        simulator.track.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        "%.1f of %.1f km at %d km/h".format(simDistanceM / 1000, simulator.totalM / 1000, simSpeedKmh),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(40, 60, 80, 110, 300).forEach { v ->
                            FilterChip(
                                selected = simSpeedKmh == v,
                                onClick = { simSpeedKmh = v },
                                label = { Text(if (v == 300) "Fast" else "$v") },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (simulator.finished) simulator.reset()
                            simRunning = !simRunning
                        }) { Text(if (simRunning) "Pause" else if (simulator.finished) "Restart" else "Play") }
                        OutlinedButton(onClick = {
                            simRunning = false
                            simulator.reset()
                            simDistanceM = 0.0
                            map?.locationComponent?.let {
                                if (it.isLocationComponentActivated) {
                                    it.forceLocationUpdate(simulator.locationAt(0.0, 0.0))
                                    it.cameraMode = CameraMode.TRACKING_GPS
                                }
                            }
                        }) { Text("Start") }
                        if ((gpx?.tracks?.size ?: 0) > 1) {
                            OutlinedButton(onClick = { showTrackPicker = true }) { Text("Track") }
                        }
                    }
                }
            }
        }

        if (showTrackPicker) {
            AlertDialog(
                onDismissRequest = { showTrackPicker = false },
                title = { Text("Simulate which track?") },
                text = {
                    Column {
                        gpx?.tracks?.forEachIndexed { i, t ->
                            TextButton(onClick = {
                                simRunning = false
                                simTrackIndex = i
                                showTrackPicker = false
                            }) { Text(t.name, style = MaterialTheme.typography.bodyLarge) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showTrackPicker = false }) { Text("Cancel") } },
            )
        }

        // Waypoint details when one is tapped.
        selectedWpt?.let { w ->
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 124.dp)
                    .fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(w.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (w.desc.isNotBlank()) Text(w.desc, style = MaterialTheme.typography.bodyLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
