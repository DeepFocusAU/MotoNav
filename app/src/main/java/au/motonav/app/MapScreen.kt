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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import org.maplibre.android.geometry.LatLng
import org.maplibre.geojson.Point
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** A tapped waypoint or a long-press dropped pin. */
data class PlaceInfo(val name: String, val desc: String, val lat: Double, val lon: Double, val isPin: Boolean, val kind: PlaceKind = PlaceKind.PLACE)

@Composable
fun MapScreen(
    incomingGpx: Uri? = null,
    onIncomingHandled: () -> Unit = {},
    incomingGeoPdf: Uri? = null,
    onIncomingGeoPdfHandled: () -> Unit = {},
    /** Under the MotoDash strip: false = strip showing, true = hidden by the rider, null = no hideable strip. */
    dashStrip: Boolean? = null,
    onDashStrip: (visible: Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("motonav", Context.MODE_PRIVATE) }
    var layer by remember {
        mutableStateOf(runCatching { BaseLayer.valueOf(prefs.getString("layer", null) ?: "") }.getOrDefault(BaseLayer.OPEN_TOPO))
    }
    var showSettings by remember { mutableStateOf(false) }
    val library = remember { Library(context) }
    var items by remember { mutableStateOf(library.load()) }
    val gpx = remember(items) { items.visibleGpx() }
    var showLibrary by remember { mutableStateOf(false) }
    var geoPdfs by remember { mutableStateOf(GeoPdfStore.load(context)) }
    var geoPdfZoom by remember { mutableStateOf<org.maplibre.android.geometry.LatLngBounds?>(null) }
    var zoomTarget by remember { mutableStateOf<GpxData?>(null) }
    var lastZoomToMs by remember { mutableStateOf(0L) }  // when the map last flew to a track or route
    var lastZoomData by remember { mutableStateOf<GpxData?>(null) }
    var place by remember { mutableStateOf<PlaceInfo?>(null) }
    var placeRouteStep by remember { mutableStateOf(false) }
    var metersPerPixel by remember { mutableStateOf(0.0) }
    // Short messages, shown at the top of the map (a toast would sit behind the dash strip).
    var notice by remember { mutableStateOf<String?>(null) }
    var confirmEnd by remember { mutableStateOf(false) }
    fun notify(m: String) { notice = m }
    var lastGestureMs by remember { mutableStateOf(0L) }
    // Save-a-waypoint popup (long-press your location, or Save on a dropped pin).
    var saveWptAt by remember { mutableStateOf<GpxPoint?>(null) }
    var saveRouteOpen by remember { mutableStateOf(false) }
    // Measure tool: tap a start and an end; both can be dragged.
    var measuring by remember { mutableStateOf(false) }
    var measureA by remember { mutableStateOf<LatLng?>(null) }
    var measureB by remember { mutableStateOf<LatLng?>(null) }
    var camTick by remember { mutableStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    // Go-to: recents and favourites, the trip being planned (route options), and search results shown on the map.
    val savedPlaces = remember { SavedPlaces(context) }
    var favTick by remember { mutableStateOf(0) }
    var plan by remember { mutableStateOf<RoutePlan?>(null) }
    val planToken = remember { intArrayOf(0) }
    var addingStop by remember { mutableStateOf(false) }
    var fuelRangeKm by remember { mutableStateOf(prefs.getInt("fuel_range_km", 250)) }
    var editFuelRange by remember { mutableStateOf(false) }
    var searchPins by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var trackerFix by remember { mutableStateOf<Tracker.Fix?>(null) }
    var trackerOn by remember { mutableStateOf(Tracker.enabled(context)) }
    var trackerUrl by remember { mutableStateOf(Tracker.url(context)) }
    var searchPinsLabel by remember { mutableStateOf("") }
    // Stops still ahead on the route being ridden (for rerouting), and its destination.
    var tripStops by remember { mutableStateOf<List<GpxPoint>>(emptyList()) }
    var tripDest by remember { mutableStateOf<GpxPoint?>(null) }
    var tripDestName by remember { mutableStateOf("") }
    // Download maps: pick an area inside a frame on the map.
    var pickingArea by remember { mutableStateOf(false) }
    var areaFrame by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    // Simulator: ride along a GPX track instead of using the real GPS.
    var simMode by remember { mutableStateOf(false) }
    // The SIM/LIVE button only shows when the simulator is switched on in Settings. Off = always LIVE.
    var simEnabled by remember { mutableStateOf(prefs.getBoolean("sim_enabled", false)) }
    var simRunning by remember { mutableStateOf(false) }
    var simTrackIndex by remember { mutableStateOf(0) }
    var simSpeedKmh by remember { mutableStateOf(SIM_MAX_KMH) }
    var simDistanceM by remember { mutableStateOf(0.0) }
    var corridorTiles by remember { mutableStateOf(0) }  // tiles queued for the route's 5 km corridor
    var showTrackPicker by remember { mutableStateOf(false) }
    // Turn-by-turn route, when one is active. It takes over from the GPX track for following and SIM.
    var activeRoute by remember { mutableStateOf<RouteResult?>(null) }
    // Bumped by Go: restarts following (a route fit had stopped it) even when already in Nav.
    var followKick by remember { mutableIntStateOf(0) }
    // The MotoDash follows the same route for its turn-by-turn row (see DashNav).
    LaunchedEffect(activeRoute) { DashNav.send(context, activeRoute) }
    DisposableEffect(Unit) { onDispose { DashNav.send(context, null) } }
    var routeProfile by remember { mutableStateOf(RouteProfile.GRAVEL) }
    var routing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val activeTrack = remember(gpx, simTrackIndex, activeRoute) {
        activeRoute?.track ?: gpx?.tracks?.getOrNull(simTrackIndex)
    }
    val simulator = remember(activeTrack) { activeTrack?.let { TrackSimulator(it) } }
    // The track being followed (the same one the simulator rides).
    val follower = remember(activeTrack) { activeTrack?.let { TrackFollower(it) } }
    // Following a track (distance to go, off-track alert) is something you choose: My tracks > Follow,
    // or starting a route. Nothing is followed just because it is shown on the map.
    var followTrack by remember { mutableStateOf(false) }
    var routeSaved by remember { mutableStateOf(false) }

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
    var audioOn by remember { mutableStateOf(prefs.getBoolean("audio_tbt", false)) }
    fun setAudio(on: Boolean) { audioOn = on; prefs.edit().putBoolean("audio_tbt", on).apply(); if (!on) tts.stop() }
    var showSimSettings by remember { mutableStateOf(false) }
    var simBarVisible by remember { mutableStateOf(true) }

    // The phone's own mobile-coverage level (0..4 bars, -1 no service), shown at the top of the map.
    val cellLevel by rememberCellLevel()

    // Handlebar remote: route overview toggle (Back button) and the "learn buttons" step (Settings).
    var routeOverview by remember { mutableStateOf(false) }
    var remoteOn by remember { mutableStateOf(RemoteConfig.enabled(context)) }
    var remoteLearnStep by remember { mutableStateOf<Int?>(null) }

    // Voice prompts.
    val announced = remember(activeRoute) { mutableSetOf<String>() }

    fun importGpx(uris: List<Uri>) {
        if (uris.isEmpty()) return
        var tracks = 0
        var wpts = 0
        var overlaysAdded = 0
        val failed = mutableListOf<String>()
        val already = mutableListOf<LibraryItem>()
        var added = 0
        var last: GpxData? = null
        var lastOverlay: GeoPdfMap? = null
        uris.forEach { uri ->
            val file = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Can't open that file")
                if (Kml.looksLikeKml(bytes, file)) {
                    // KML/KMZ: vector features join My tracks like a GPX; GroundOverlay images become map overlays.
                    val res = Kml.parse(bytes)
                    res.overlays.forEach { ov ->
                        val (next, map) = GeoPdfStore.addImageOverlay(context, ov.name, ov.bitmap, ov.corners, geoPdfs)
                        geoPdfs = next; overlaysAdded++; lastOverlay = map
                    }
                    if (res.data.tracks.isEmpty() && res.data.waypoints.isEmpty()) {
                        if (res.overlays.isEmpty()) error("No tracks, waypoints or overlays in it")
                    } else {
                        items = library.addBytes(Kml.toGpx(res.data), file.removeSuffix(".kml").removeSuffix(".kmz"), items)
                        added++; val d = items.first().data; tracks += d.tracks.size; wpts += d.waypoints.size; last = d
                    }
                } else {
                    items = library.addBytes(bytes, file.removeSuffix(".gpx"), items)
                    added++; val d = items.first().data; tracks += d.tracks.size; wpts += d.waypoints.size; last = d
                }
            }.onFailure { e ->
                if (e is AlreadyImported) { already += e.item; last = e.item.data }
                else failed += "$file (${e.message ?: "unreadable"})"
            }
        }
        // Anything already saved is shown again, in case it was hidden.
        already.forEach { if (!it.visible) items = library.setVisible(items, it.id, true) }
        simTrackIndex = 0
        simRunning = false
        place = null
        showLibrary = false  // back to the map, where the result and the message show
        showSettings = false
        // One file: zoom to it. Several: zoom to everything that was added.
        zoomTarget = if (uris.size == 1) last else (items.take(added) + already).let { l ->
            GpxData("", l.flatMap { it.data.tracks }, l.flatMap { it.data.waypoints })
        }.takeIf { it.tracks.isNotEmpty() || it.waypoints.isNotEmpty() }
        if (zoomTarget == null && lastOverlay != null) geoPdfZoom = geoPdfBounds(listOfNotNull(lastOverlay))
        fun n(c: Int, w: String) = "$c $w${if (c == 1) "" else "s"}"
        val msg = listOfNotNull(
            if (added > 0) "Added ${n(tracks, "track")} and ${n(wpts, "waypoint")} to My tracks" else null,
            if (overlaysAdded > 0) "Added ${n(overlaysAdded, "map overlay")}" else null,
            if (already.isNotEmpty()) "Already in My tracks: ${already.joinToString { it.name }}" else null,
            if (failed.isNotEmpty()) "Couldn't import ${failed.joinToString()}" else null,
        ).joinToString(". ")
        if (msg.isNotEmpty()) notify(msg)
    }

    fun importGpx(uri: Uri) = importGpx(listOf(uri))


    // Pick one or more GPX files from anywhere on the phone (Downloads, Drive, SD card...).
    val openGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        importGpx(uris)
    }
    val gpxTypes = arrayOf("application/gpx+xml", "application/gpx", "application/vnd.google-earth.kml+xml", "application/vnd.google-earth.kmz", "application/octet-stream", "text/xml", "application/xml", "*/*")

    fun importGeoPdf(uris: List<Uri>) {
        if (uris.isEmpty()) return
        notify(if (uris.size == 1) "Reading GeoPDF…" else "Reading ${uris.size} GeoPDFs…")
        scope.launch {
            var added = 0
            val failed = mutableListOf<String>()
            var last: GeoPdfMap? = null
            var current = geoPdfs
            // Parsing and rendering a map sheet is heavy: do it off the main thread.
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                uris.forEach { uri ->
                    val file = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
                    runCatching { GeoPdfStore.import(context, uri, current) }
                        .onSuccess { (next, map) -> current = next; added++; last = map }
                        .onFailure { e ->
                            failed += if (e is NotGeoreferenced) "$file (not a georeferenced PDF)"
                            else "$file (${e.message ?: "unreadable"})"
                        }
                }
            }
            geoPdfs = current
            if (added > 0) {
                showSettings = false  // back to the map to see the overlay
                geoPdfZoom = geoPdfBounds(listOfNotNull(last))
            }
            val msg = listOfNotNull(
                if (added > 0) "Added $added map${if (added == 1) "" else "s"} to the map" else null,
                if (failed.isNotEmpty()) "Couldn't import ${failed.joinToString()}" else null,
            ).joinToString(". ")
            if (msg.isNotEmpty()) notify(msg)
        }
    }
    fun importGeoPdf(uri: Uri) = importGeoPdf(listOf(uri))

    val openGeoPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        importGeoPdf(uris)
    }
    val geoPdfTypes = arrayOf("application/pdf")

    fun say(text: String, id: String) {
        if (audioOn && navMode) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    LaunchedEffect(incomingGpx) {
        incomingGpx?.let { importGpx(it); onIncomingHandled() }
    }
    LaunchedEffect(incomingGeoPdf) {
        incomingGeoPdf?.let { importGeoPdf(it); onIncomingGeoPdfHandled() }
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

    // Track recording, switched on and off in Settings.
    fun setRecording(on: Boolean) {
        prefs.edit().putBoolean("track_history", on).apply()
        if (on == rec.recording) return
        if (!on) {
            RecordingService.stop(context)
            val saved = Recorder.stop(context)
            saved?.let { r -> runCatching { items = library.addBytes(r.gpx.toByteArray(), r.name, items, ItemKind.RECORDED) } }
            Recorder.clear()
            notify(saved?.let { "Ride saved to ${it.location} and My tracks" } ?: "Nothing recorded")
        } else {
            Recorder.start()
            if (!simMode) {
                if (Build.VERSION.SDK_INT >= 33) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
                if (hasLocation) RecordingService.start(context)
            }
        }
    }

    // Track history stays on across app restarts.
    LaunchedEffect(hasLocation) {
        if (hasLocation && prefs.getBoolean("track_history", false) && !Recorder.state.value.recording) setRecording(true)
    }

    fun startRoute(dest: LatLng, profile: RouteProfile, reroute: Boolean = false, fromSaved: Boolean = false, via: List<GpxPoint> = emptyList()) {
        if (!Router.available(context)) {
            notify("No offline routing data on this phone yet")
            return
        }
        val from = fix?.let { GpxPoint(it.latitude, it.longitude) }
            ?: map?.cameraPosition?.target?.let { GpxPoint(it.latitude, it.longitude) }
            ?: return
        routing = true
        scope.launch {
            runCatching { Router.routeVia(context, listOf(from) + via + GpxPoint(dest.latitude, dest.longitude), profile) }
                .onSuccess { r ->
                    activeRoute = r
                    followTrack = true
                    if (!reroute) routeSaved = fromSaved
                    simRunning = false
                    if (!reroute) zoomTarget = GpxData("", listOf(r.track), emptyList())
                    if (reroute) say("Rerouting", "reroute")
                }
                .onFailure { notify(Router.friendlyError(it)) }
            routing = false
        }
    }

    // Plan a trip: work out route options from here (or the map centre) through any stops to the destination.
    fun planRoute(destName: String, dest: GpxPoint, stops: List<SearchResult> = emptyList(), profile: RouteProfile = routeProfile, fromSaved: Boolean = false) {
        place = null
        searchPins = emptyList()
        val from = fix?.let { GpxPoint(it.latitude, it.longitude) }
            ?: map?.cameraPosition?.target?.let { GpxPoint(it.latitude, it.longitude) }
        val start = RoutePlan(destName, dest, stops, busy = true, fromSaved = fromSaved)
        plan = start
        if (!Router.available(context)) {
            plan = start.copy(busy = false, error = "No offline routing data on this phone yet. Add it under Settings to get directions.")
            return
        }
        if (from == null) { plan = start.copy(busy = false, error = "Waiting for your position."); return }
        routeProfile = profile
        val token = ++planToken[0]
        scope.launch {
            val result = runCatching { Router.options(context, listOf(from) + stops.map { it.point } + dest, profile) }
            // Ignore an answer for a plan that was closed or changed while we were working.
            if (plan == null || token != planToken[0]) return@launch
            plan = result.fold(
                onSuccess = { start.copy(options = it, busy = false, error = if (it.isEmpty()) "Couldn't find a route." else null) },
                onFailure = { start.copy(busy = false, error = Router.friendlyError(it)) },
            )
        }
    }

    // Ride a saved route or track: its own path first (option 1), plus fresh routes to its end as alternatives.
    fun planSaved(name: String, path: List<GpxPoint>, profile: RouteProfile) {
        if (path.size < 2) return
        place = null
        searchPins = emptyList()
        val from = fix?.let { GpxPoint(it.latitude, it.longitude) }
            ?: map?.cameraPosition?.target?.let { GpxPoint(it.latitude, it.longitude) }
        val start = RoutePlan(name, path.last(), busy = true, fromSaved = true, savedPath = path)
        plan = start
        if (!Router.available(context)) {
            plan = start.copy(busy = false, error = "No offline routing data on this phone yet. Add it under Settings to get directions.")
            return
        }
        routeProfile = profile
        val token = ++planToken[0]
        scope.launch {
            val saved = runCatching { Router.followPath(context, from, path, profile) }
            val others = if (from != null) runCatching { Router.options(context, listOf(from, path.last()), profile) }.getOrDefault(emptyList()) else emptyList()
            if (plan == null || token != planToken[0]) return@launch
            val opts = listOfNotNull(saved.getOrNull()) + others.map { if (it.tag == "Best") it.copy(tag = "Fresh route") else it }
            plan = start.copy(
                options = opts, busy = false,
                error = if (opts.isEmpty()) (saved.exceptionOrNull()?.let { Router.friendlyError(it) } ?: "Couldn't find a route.") else null,
            )
        }
    }

    fun goWithPlan() {
        val p = plan ?: return
        val r = p.chosen ?: return
        activeRoute = r
        tripStops = p.stops.map { it.point }
        tripDest = p.dest
        tripDestName = p.destName
        followTrack = true
        routeSaved = p.fromSaved
        simRunning = false
        plan = null
        navMode = true
        followKick++
    }

    val mapView = rememberMapViewWithLifecycle()
    val currentLayer = rememberUpdatedState(layer)
    val currentFix = rememberUpdatedState(fix)
    val measuringState = rememberUpdatedState(measuring)
    val searchPinsState = rememberUpdatedState(searchPins)
    val planState = rememberUpdatedState(plan)

    // (Re)load the style whenever the chosen base layer changes. A vector style (MotoNav Topo) is
    // also reloaded as a dark copy when L/Power turns on or off; raster ones go dark in place below.
    val lowPowerNow by LowPower.on
    val vectorStyle = remember(layer) { LowPower.hasVectorLayers(layer.styleJson()) }
    val darkStyle = lowPowerNow && vectorStyle
    LaunchedEffect(map, layer, darkStyle) {
        val m = map ?: return@LaunchedEffect
        style = null
        val json = layer.styleJson()
        m.setStyle(Style.Builder().fromJson(if (darkStyle) LowPower.darkStyleJson(json) else json)) { loaded -> style = loaded }
    }

    // L/Power (from the MotoDash, or the phone battery below 25 %): dark map, fewer frames.
    val lowPower = lowPowerNow
    LaunchedEffect(style, lowPower) {
        val s = style ?: return@LaunchedEffect
        LowPower.applyToStyle(s, lowPower, vectorStyle)
        LowPower.applyToMap(mapView, map, lowPower)
    }

    // Draw the GPX on top of whichever base layer is showing.
    LaunchedEffect(style, gpx) {
        val s = style ?: return@LaunchedEffect
        s.showGpx(gpx ?: GpxData("", emptyList(), emptyList()))
    }

    // Draw imported GeoPDFs, under the GPX/route/puck, re-applied on every style load.
    LaunchedEffect(style, geoPdfs) {
        val s = style ?: return@LaunchedEffect
        s.showGeoPdfs(geoPdfs.filter { it.visible })
    }
    // Fly to a freshly imported GeoPDF.
    LaunchedEffect(map, style, geoPdfZoom) {
        val m = map ?: return@LaunchedEffect
        val b = geoPdfZoom ?: return@LaunchedEffect
        if (style != null) {
            if (m.locationComponent.isLocationComponentActivated) m.locationComponent.cameraMode = CameraMode.NONE
            runCatching { m.animateCamera(CameraUpdateFactory.newLatLngBounds(b, 80)) }
            geoPdfZoom = null
        }
    }
    LaunchedEffect(map, style, zoomTarget) {
        val m = map ?: return@LaunchedEffect
        val target = zoomTarget ?: return@LaunchedEffect
        if (style != null) {
            // Stop following the GPS so the camera stays on the trip.
            if (m.locationComponent.isLocationComponentActivated) m.locationComponent.cameraMode = CameraMode.NONE
            m.zoomTo(target)
            lastZoomToMs = System.currentTimeMillis()
            lastZoomData = target
            zoomTarget = null
        }
    }

    // Height of the map view in px (it shrinks while the dash strip is showing).
    var mapH by remember { mutableIntStateOf(0) }
    var lastBlankNoteMs by remember { mutableStateOf(0L) }
    // The part of the phone's navigation bar the map runs under (0 above the dash strip).
    var navInsetPx by remember { mutableIntStateOf(0) }
    // Where "me" sits when the camera follows: centred left to right and 20% up from the bottom of
    // the map, moving or stopped (Damien, 2026-12-13), but never behind the bottom row of buttons.
    // Above the dash strip the nav bar is under the strip, so it takes nothing off the map.
    @Suppress("UNUSED_PARAMETER")
    fun followPadding(moving: Boolean): DoubleArray {
        val d = context.resources.displayMetrics.density.toDouble()
        val inset = if (dashStrip == false) 0 else navInsetPx
        val vis = (mapH - inset).toDouble()
        if (vis <= 0) return doubleArrayOf(0.0, 160.0 * d, 0.0, 120.0 * d)
        // In SIM the ride card sits where 20% would be, so the test arrow rides just above it.
        val clear = if (simMode) BUTTON_SIZE.value + 20 + 56 + 24 else BUTTON_SIZE.value + 16 + 24
        val up = maxOf(0.2 * vis, clear * d)
        return doubleArrayOf(0.0, maxOf(0.0, vis - 2 * up), 0.0, inset.toDouble())
    }

    // Show the rider's position: real GPS in live mode, simulated fixes in sim mode.
    LaunchedEffect(style, hasLocation, simMode) {
        val m = map
        val s = style
        if (m == null || s == null) return@LaunchedEffect
        // Sit the rider in the lower-middle of the clear map area, above the bottom controls.
        val pad = followPadding(isMoving(fix, simMode, simRunning))
        m.moveCamera(CameraUpdateFactory.paddingTo(pad[0], pad[1], pad[2], pad[3]))
        // moveCamera cancels a fly-to that's under way (e.g. a GPX opened at start-up): fly again.
        if (System.currentTimeMillis() - lastZoomToMs < 5000) lastZoomData?.let { m.zoomTo(it) }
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
            // Don't snap back to the GPS if we've just flown to a track (e.g. a GPX opened at start-up).
            val justZoomed = zoomTarget != null || System.currentTimeMillis() - lastZoomToMs < 5000
            m.locationComponent.cameraMode = if (justZoomed) CameraMode.NONE else followMode(navMode, headingUp)
            if (!navMode && !headingUp) m.animateCamera(CameraUpdateFactory.bearingTo(0.0))
        }
    }

    // Nav zoom: 16, but a raster topo isn't zoomed past its own detail, where it blurs (#34).
    fun navZoom(): Double = if (layer == BaseLayer.VECTOR_TOPO) 16.0 else minOf(16.0, layer.maxZoom + 0.5)
    // Raster topo turns with the map in Nav, so its labels read upside down heading south (#34).
    var navTipShown by remember { mutableStateOf(false) }
    LaunchedEffect(navMode, layer) {
        if (navMode && layer != BaseLayer.VECTOR_TOPO && !navTipShown) {
            navTipShown = true
            notify("Tip: MotoNav Topo keeps its labels upright and sharp in Nav (Settings > Map)")
        }
    }

    // Map mode vs Nav mode, and north-up vs heading-up.
    LaunchedEffect(navMode, headingUp, style, hasLocation, simMode, followKick) {
        val m = map ?: return@LaunchedEffect
        val lc = m.locationComponent
        if (!lc.isLocationComponentActivated) {
            if (!headingUp && !navMode) m.animateCamera(CameraUpdateFactory.bearingTo(0.0))
            return@LaunchedEffect
        }
        // Leave a fly-to-track alone (an opened GPX), or this would cut its animation short.
        if (!navMode && System.currentTimeMillis() - lastZoomToMs < 5000) return@LaunchedEffect
        val cam = m.cameraPosition
        val mv = isMoving(fix, simMode, simRunning)
        // Nav stays flat 2D: a stray two-finger drag can't tilt it.
        m.uiSettings.isTiltGesturesEnabled = !navMode
        if (navMode) {
            // One transition: follow me, heading-up (compass when still, GPS course when moving), zoom 16,
            // flat 2D (no tilt) so the road ahead and the turn arrows read at a glance.
            // MapLibre only animates zoom/tilt when entering tracking from NONE, so drop to NONE first.
            lc.cameraMode = CameraMode.NONE
            // Our padding first: a route fit leaves its own on the camera, which put me near the top.
            followPadding(mv).let { m.moveCamera(CameraUpdateFactory.paddingTo(it[0], it[1], it[2], it[3])) }
            lc.setCameraMode(followMode(true, headingUp, mv), 750, navZoom(), null, 0.0, null)
        } else {
            // Leaving Nav: flat map, back out to a readable topo zoom.
            val z = minOf(cam.zoom, 14.0)
            if (lc.cameraMode == CameraMode.NONE && !headingUp) {
                m.animateCamera(CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(cam).tilt(0.0).zoom(z).bearing(0.0).build()), 500)
            } else {
                lc.cameraMode = CameraMode.NONE
                followPadding(mv).let { m.moveCamera(CameraUpdateFactory.paddingTo(it[0], it[1], it[2], it[3])) }
                lc.setCameraMode(followMode(false, headingUp, mv), 500, z, if (headingUp) null else 0.0, 0.0, null)
            }
        }
    }

    // Heading-up while standing still uses the phone's compass; once moving, the GPS course.
    val moving = isMoving(fix, simMode, simRunning)
    LaunchedEffect(moving, navMode, headingUp) {
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (!lc.isLocationComponentActivated || !(navMode || headingUp)) return@LaunchedEffect
        if (lc.cameraMode != CameraMode.NONE) lc.cameraMode = followMode(navMode, headingUp, moving)
    }
    // Moving: lock me centred, 20% up from the bottom. Map, Nav, north-up and heading-up alike.
    // Fitting a route or track to the screen (newLatLngBounds) leaves its own padding on the camera,
    // which put me near the top once Nav started following: put ours back whenever following starts.
    val padNow = rememberUpdatedState { mv: Boolean -> followPadding(mv) }
    val movingNow = rememberUpdatedState(isMoving(fix, simMode, simRunning))
    LaunchedEffect(map, style, hasLocation, simMode) {
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (!lc.isLocationComponentActivated) return@LaunchedEffect
        lc.addOnCameraTrackingChangedListener(object : org.maplibre.android.location.OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() {}
            override fun onCameraTrackingChanged(currentMode: Int) {
                if (currentMode == CameraMode.NONE || System.currentTimeMillis() - lastZoomToMs < 5000) return
                mapView.postDelayed({
                    if (lc.isLocationComponentActivated && lc.cameraMode != CameraMode.NONE)
                        lc.paddingWhileTracking(padNow.value(movingNow.value), 300)
                }, 900)
            }
        })
    }
    LaunchedEffect(moving, mapH, navInsetPx, dashStrip, navMode, activeRoute, style, hasLocation, simMode) {
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (!lc.isLocationComponentActivated || lc.cameraMode == CameraMode.NONE) return@LaunchedEffect
        if (System.currentTimeMillis() - lastZoomToMs < 5000) return@LaunchedEffect
        lc.paddingWhileTracking(followPadding(moving), 600)
    }

    // Background topo download: a corridor along the visible tracks and the active route.
    // The route, or the track being followed or ridden in SIM: every topo tile within 5 km, at full
    // resolution. Only one at a time: switching route or track drops what the last one still had
    // waiting (tiles already saved stay saved). Imported tracks on their own download nothing.
    val corridorFor = activeRoute?.track ?: (if (simMode || followTrack) activeTrack else null)
    LaunchedEffect(corridorFor, layer) {
        offline.cancel(CORRIDOR_LABEL)
        corridorTiles = 0
        val t = corridorFor ?: return@LaunchedEffect
        // MotoNav Topo: its own tiles 2 km either side (OpenFreeMap allows 3,000 per download).
        if (layer == BaseLayer.VECTOR_TOPO) VectorTopo.download(VectorTopo.tilesForCorridor(t.points)) { saved ->
            if (saved > 0) notify("MotoNav Topo saved for offline along the route (%,d tiles)".format(saved))
        }
        val n = offline.enqueueCorridor(t.points, CORRIDOR_LABEL, layer)
        corridorTiles = n
        if (n > 0) notify("Saving topo maps for 5 km either side for offline use (%,d tiles)".format(n))
    }

    // Remember where you parked: while the bike is powered (dash connected) and not simulating,
    // note the position for "Find my bike". Only the phone's own fix; nothing is broadcast.
    LaunchedEffect(fix, dashStrip, simMode) {
        val f = fix
        if (dashStrip == true && !simMode && f != null) BikeFinder.note(context, f.latitude, f.longitude)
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

    // Measure line.
    LaunchedEffect(style, measureA, measureB, measuring) {
        val a = measureA
        val b = measureB
        style?.showMeasure(if (measuring && a != null && b != null) listOf(GpxPoint(a.latitude, a.longitude), GpxPoint(b.latitude, b.longitude)) else null)
    }

    // Dropped pin.
    LaunchedEffect(style, place) {
        val p = place?.takeIf { it.isPin }
        style?.showPin(p?.lat, p?.lon)
    }

    // Poll the external tracker (find-my-bike beacon) while it's switched on.
    LaunchedEffect(trackerOn, trackerUrl) {
        if (!trackerOn) { trackerFix = null; return@LaunchedEffect }
        while (true) {
            trackerFix = Tracker.fetch(context)
            kotlinx.coroutines.delay(45_000)
        }
    }
    LaunchedEffect(style, trackerFix) {
        val t = trackerFix
        style?.showTracker(t?.lat, t?.lon, t?.let { "${it.name} · ${Tracker.ago(it.timeMs)}" })
    }

    // Draw the active route, or the option picked while planning; other options in grey; dirt dashed brown.
    LaunchedEffect(style, activeRoute, plan) {
        val s = style ?: return@LaunchedEffect
        val shown = activeRoute ?: plan?.chosen
        s.showRoute(shown?.points)
        s.showRouteOptions(if (activeRoute == null) plan?.options.orEmpty() else emptyList(), plan?.selected ?: 0, shown)
        s.showTripMarkers(plan?.dest ?: tripDest?.takeIf { activeRoute != null },
            plan?.stops?.map { it.point } ?: if (activeRoute != null) tripStops else emptyList())
    }
    // Fit the route options above the card.
    LaunchedEffect(map, style, plan?.options) {
        val m = map ?: return@LaunchedEffect
        val opts = plan?.options.orEmpty()
        if (style == null || opts.isEmpty()) return@LaunchedEffect
        if (m.locationComponent.isLocationComponentActivated) m.locationComponent.cameraMode = CameraMode.NONE
        val b = org.maplibre.android.geometry.LatLngBounds.Builder()
        opts.forEach { r -> r.points.forEach { b.include(LatLng(it.lat, it.lon)) } }
        val d = context.resources.displayMetrics.density
        runCatching {
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), (36 * d).toInt(), (90 * d).toInt(), (36 * d).toInt(), (340 * d).toInt()), 600)
        }
    }
    // Fuel check for the picked route option (online only): the longest stretch without a servo.
    LaunchedEffect(plan?.options, plan?.selected) {
        val p = plan ?: return@LaunchedEffect
        val i = p.selected
        val r = p.chosen ?: return@LaunchedEffect
        if (i in p.fuelGapKm || !PlaceSearch.online(context)) return@LaunchedEffect
        val gap = PlaceSearch.longestFuelGapKm(r.points) ?: return@LaunchedEffect
        plan = plan?.takeIf { it.options == p.options }?.let { it.copy(fuelGapKm = it.fuelGapKm + (i to gap)) } ?: plan
    }
    LaunchedEffect(style, searchPins) {
        style?.showSearchPins(searchPins)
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
        if (m.verbal.isBlank()) return@LaunchedEffect  // silent markers ("Follow the track")
        if (d < 600 && d > 150 && announced.add("far$i")) {
            say("In %d metres, %s".format(((d / 100).toInt() * 100).coerceAtLeast(100), m.verbal), "far$i")
        } else if (d <= 90 && announced.add("now$i")) {
            say(m.verbal, "now$i")
        }
    }
    LaunchedEffect(offTrack, route) {
        if (route == null || !offTrack || routing) return@LaunchedEffect
        delay(8000)  // still off the route after 8 s: work out a new one
        val f = fix
        val ahead = if (f == null) tripStops else tripStops.filter { TrackSimulator.distanceM(GpxPoint(f.latitude, f.longitude), it) > 150 }
        tripStops = ahead
        // A saved route or track: rejoin its own path a little ahead of where you left it, rather than
        // routing straight to its end point (#35).
        if (route.tag == "Saved path" && f != null && ahead.isEmpty()) {
            val here = GpxPoint(f.latitude, f.longitude)
            val pts = route.points
            val near = pts.indices.minByOrNull { TrackSimulator.distanceM(here, pts[it]) } ?: return@LaunchedEffect
            var j = near
            var acc = 0.0
            while (j < pts.size - 1 && acc < 300) { acc += TrackSimulator.distanceM(pts[j], pts[j + 1]); j++ }
            val rest = pts.drop(j)
            if (rest.size >= 2 && Router.available(context)) {
                routing = true
                runCatching { Router.followPath(context, here, rest, route.profile) }
                    .onSuccess { activeRoute = it; say("Rejoining your route", "reroute") }
                    .onFailure { notify(Router.friendlyError(it)) }
                routing = false
                return@LaunchedEffect
            }
        }
        route.points.lastOrNull()?.let { startRoute(LatLng(it.lat, it.lon), route.profile, reroute = true, via = ahead) }
    }

    // Wrong way: still near the route line but driving the opposite way along it (e.g. a missed turn
    // followed by carrying on, or setting off backwards). offTrackM stays small here, so the off-route
    // check above won't catch it. Only for routes to a destination, not followed/out-and-back tracks.
    val wrongWay = run {
        val r = route; val p = progress; val f = fix
        when {
            r == null || p == null || f == null || routing -> false
            r.tag == "Saved path" -> false                       // out-and-back tracks go "backwards" by design
            !f.hasBearing() || f.speed < 2.5f -> false            // need a real GPS course and real movement (>9 km/h)
            p.remainingM < 150 || p.offTrackM > OFF_TRACK_M -> false  // near the end, or already handled as off-route
            else -> {
                val seg = p.segment.coerceIn(1, r.points.size - 1)
                val routeBrg = TrackSimulator.bearingDeg(r.points[seg - 1], r.points[seg])
                val delta = ((f.bearing.toDouble() - routeBrg + 540.0) % 360.0) - 180.0
                Math.abs(delta) > 110.0
            }
        }
    }
    LaunchedEffect(wrongWay, route) {
        if (route == null || !wrongWay || routing) return@LaunchedEffect
        delay(9000)  // still heading the wrong way after 9 s: route afresh to the destination
        say("Rerouting", "wrongway")
        val f = fix
        val ahead = if (f == null) tripStops
            else tripStops.filter { TrackSimulator.distanceM(GpxPoint(f.latitude, f.longitude), it) > 150 }
        tripStops = ahead
        route.points.lastOrNull()?.let { startRoute(LatLng(it.lat, it.lon), route.profile, reroute = true, via = ahead) }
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
            // Keep the map with the rider: if following dropped out (a zoom-to-track, a mode change),
            // pick it up again, but leave the map alone for 8 s after the rider pans it by hand.
            if (lc.cameraMode == CameraMode.NONE && System.currentTimeMillis() - lastGestureMs > 8000) {
                lc.cameraMode = followMode(navMode, headingUp)
            }
            fix = loc
            Recorder.add(loc)
            simDistanceM = sim.distanceM
        }
        simRunning = false
    }

    // Handlebar remote actions (shared by the on-screen buttons and the remote).
    // The wheel passes a short duration so rapid detents feel snappy, not queued; buttons use the default.
    fun remoteZoom(dz: Double, ms: Int = 250) {
        val lc = map?.locationComponent
        if (lc != null && lc.isLocationComponentActivated && lc.cameraMode != CameraMode.NONE) {
            lc.zoomWhileTracking((map!!.cameraPosition.zoom + dz).coerceIn(3.0, 18.0), ms.toLong())
        } else {
            map?.animateCamera(CameraUpdateFactory.zoomBy(dz), ms)
        }
    }
    fun recenterFollow() {
        routeOverview = false
        map?.locationComponent?.let {
            if (it.isLocationComponentActivated) {
                it.cameraMode = CameraMode.NONE
                followPadding(moving).let { p -> map?.moveCamera(CameraUpdateFactory.paddingTo(p[0], p[1], p[2], p[3])) }
                it.setCameraMode(followMode(navMode, headingUp, moving), 600,
                    if (navMode) navZoom() else null, null, if (navMode) 0.0 else null, null)
            }
        }
    }
    // Back on the remote: fit the whole active route on screen, then resume following on the next press.
    fun routeOverviewToggle() {
        val r = activeRoute
        if (r == null) { recenterFollow(); return }
        routeOverview = !routeOverview
        if (routeOverview) {
            map?.locationComponent?.let { if (it.isLocationComponentActivated) it.cameraMode = CameraMode.NONE }
            zoomTarget = GpxData("", listOf(r.track), emptyList())
        } else recenterFollow()
    }
    // Next on the remote: drop a waypoint at the current position (no dialog, for use while riding).
    fun markWaypoint() {
        val f = fix ?: map?.cameraPosition?.target?.let { Location("remote").apply { latitude = it.latitude; longitude = it.longitude } }
        if (f == null) { notify("No position yet"); return }
        val n = (items.firstOrNull { it.id == Library.PLACES_ID }?.data?.waypoints?.size ?: 0) + 1
        val name = "Waypoint $n"
        items = library.addWaypoint(items, GpxWaypoint(GpxPoint(f.latitude, f.longitude), name, ""))
        notify("$name saved to My tracks")
    }
    LaunchedEffect(Unit) {
        RemoteBus.events.collect { input ->
            when (input) {
                RemoteInput.SCROLL_UP -> remoteZoom(1.0, 120)
                RemoteInput.SCROLL_DOWN -> remoteZoom(-1.0, 120)
                RemoteInput.PUSH -> recenterFollow()
                RemoteInput.BACK -> routeOverviewToggle()
                RemoteInput.NEXT -> markWaypoint()
            }
        }
    }
    // Learn flow: capture a key for each control in turn (SCROLL_UP, SCROLL_DOWN, PUSH, BACK, NEXT).
    LaunchedEffect(remoteLearnStep != null) {
        if (remoteLearnStep == null) { RemoteBus.learning = false; return@LaunchedEffect }
        RemoteBus.learning = true
        RemoteBus.learnCode.collect { code ->
            val step = remoteLearnStep ?: return@collect
            val input = RemoteInput.entries[step]
            RemoteConfig.setCode(context, input, code)
            if (step + 1 < RemoteInput.entries.size) {
                remoteLearnStep = step + 1
            } else {
                remoteLearnStep = null
                RemoteBus.learning = false
                if (!remoteOn) { remoteOn = true; RemoteConfig.setEnabled(context, true) }
                notify("Handlebar remote buttons set")
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Scale touch targets for wider screens; the Note 10 (412 dp wide) uses the base size.
        val fabSize = if (maxWidth > 600.dp) 72.dp else 64.dp
        // Short window, e.g. MotoNav in a pop-up above the dash's tacho strip (about 320 x 515 dp).
        val compactHeight = maxHeight < 600.dp
        val screenWidth = maxWidth  // read here: nested scopes can't see BoxWithConstraints' maxWidth
        // Dash strip hidden: a round DASH button left of the locator. On a narrow screen with SIM on,
        // the bottom row is full, so it sits left of Map/Nav instead.
        val showDash = dashStrip == true
        val leftRowDp = 12 + (BUTTON_SIZE.value + 8) * (if (simEnabled) 3 else 2) - 8
        val dashFits = screenWidth.value - leftRowDp - 8 >= 12 + BUTTON_SIZE.value * 2 + 8
        // SIM ride card and play bar: clear of the right-hand buttons; in Nav they keep to the left half,
        // so the arrow (centred, low on the map) is never behind them.
        val simCardEnd = maxOf(12.dp + (BUTTON_SIZE + 8.dp) * (if (showDash && !dashFits) 2 else 1),
            if (navMode) screenWidth / 2 + 24.dp else 0.dp)
        // Height of the bottom-left column (My tracks, plus Settings under it unless the screen is short).
        // Controls under the top bar move down while the turn-by-turn banner is showing.
        val top = 12.dp  // the Nav panel sits beside the compass, so nothing needs to move down

        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { m ->
                        // Open where the map was last left (its tiles are cached), not at a fixed spot.
                        m.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(
                                prefs.getFloat("cam_lat", START.latitude.toFloat()).toDouble(),
                                prefs.getFloat("cam_lon", START.longitude.toFloat()).toDouble(),
                            ))
                            .zoom(prefs.getFloat("cam_zoom", 10f).toDouble())
                            .build()
                        // The MapLibre (i) floated mid-map: hide it; a small credit line sits at the very bottom instead.
                        m.uiSettings.isAttributionEnabled = false
                        m.uiSettings.isLogoEnabled = false
                        m.uiSettings.isCompassEnabled = false  // we draw our own compass, top right
                        m.addOnMapClickListener { latLng ->
                            if (measuringState.value) {
                                if (measureA == null) measureA = latLng else if (measureB == null) measureB = latLng
                                return@addOnMapClickListener true
                            }
                            val pt: PointF = m.projection.toScreenLocation(latLng)
                            val near = android.graphics.RectF(pt.x - 40, pt.y - 40, pt.x + 40, pt.y + 40)
                            // A search result dot: its card.
                            m.queryRenderedFeatures(near, TRACKER_LAYER).firstOrNull()?.let {
                                trackerFix?.let { t ->
                                    place = PlaceInfo(t.name, "Tracker, last seen ${Tracker.ago(t.timeMs)}",
                                        t.lat, t.lon, isPin = false, kind = PlaceKind.WAYPOINT)
                                    return@addOnMapClickListener true
                                }
                            }
                            m.queryRenderedFeatures(near, SEARCH_PIN_LAYER).firstOrNull()?.let { f ->
                                val r = searchPinsState.value.getOrNull(f.getNumberProperty("idx")?.toInt() ?: -1)
                                if (r != null) {
                                    place = PlaceInfo(r.name, r.detail, r.lat, r.lon, isPin = false, kind = r.kind)
                                    return@addOnMapClickListener true
                                }
                            }
                            // A grey alternative route: pick it.
                            if (planState.value != null) {
                                m.queryRenderedFeatures(near, ROUTE_ALT_LAYER).firstOrNull()?.getNumberProperty("idx")?.toInt()?.let { i ->
                                    plan = planState.value?.copy(selected = i)
                                    return@addOnMapClickListener true
                                }
                                return@addOnMapClickListener false
                            }
                            val hit = m.queryRenderedFeatures(pt, GPX_WAYPOINT_LAYER).firstOrNull()
                                ?: m.queryRenderedFeatures(
                                    android.graphics.RectF(pt.x - 40, pt.y - 40, pt.x + 40, pt.y + 40),
                                    GPX_WAYPOINT_LAYER,
                                ).firstOrNull()
                            val gp = hit?.geometry() as? Point
                            place = if (hit != null && gp != null) PlaceInfo(
                                hit.getStringProperty("name") ?: "Waypoint",
                                hit.getStringProperty("desc") ?: "",
                                gp.latitude(), gp.longitude(), isPin = false, kind = PlaceKind.WAYPOINT,
                            ) else null
                            placeRouteStep = false
                            if (hit == null) simBarVisible = true
                            hit != null
                        }
                        m.addOnMapLongClickListener { latLng ->
                            if (measuringState.value || planState.value != null) return@addOnMapLongClickListener true
                            // Long-press on (or near) your own location arrow: save it as a named waypoint.
                            val me = currentFix.value
                            if (me != null) {
                                val a = m.projection.toScreenLocation(latLng)
                                val b = m.projection.toScreenLocation(LatLng(me.latitude, me.longitude))
                                if (kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) < 60 * context.resources.displayMetrics.density) {
                                    saveWptAt = GpxPoint(me.latitude, me.longitude)
                                    return@addOnMapLongClickListener true
                                }
                            }
                            place = PlaceInfo("Dropped pin", "", latLng.latitude, latLng.longitude, isPin = true)
                            placeRouteStep = false
                            true
                        }
                        m.addOnMoveListener(object : MapLibreMap.OnMoveListener {
                            override fun onMoveBegin(detector: org.maplibre.android.gestures.MoveGestureDetector) { lastGestureMs = System.currentTimeMillis() }
                            override fun onMove(detector: org.maplibre.android.gestures.MoveGestureDetector) { lastGestureMs = System.currentTimeMillis() }
                            override fun onMoveEnd(detector: org.maplibre.android.gestures.MoveGestureDetector) { lastGestureMs = System.currentTimeMillis() }
                        })
                        m.addOnCameraMoveListener {
                            camTick++
                            bearing = m.cameraPosition.bearing
                            metersPerPixel = m.projection.getMetersPerPixelAtLatitude(m.cameraPosition.target?.latitude ?: 0.0)
                        }
                        m.addOnCameraIdleListener {
                            bearing = m.cameraPosition.bearing
                            m.cameraPosition.target?.let { t ->
                                prefs.edit().putFloat("cam_lat", t.latitude.toFloat()).putFloat("cam_lon", t.longitude.toFloat())
                                    .putFloat("cam_zoom", m.cameraPosition.zoom.toFloat()).apply()
                            }
                            metersPerPixel = m.projection.getMetersPerPixelAtLatitude(m.cameraPosition.target?.latitude ?: 0.0)
                            // No signal and nothing saved here: say so, rather than a blank map (#34).
                            val lyr = currentLayer.value
                            if (lyr != BaseLayer.VECTOR_TOPO && System.currentTimeMillis() - lastBlankNoteMs > 60_000 &&
                                !PlaceSearch.online(context)) {
                                m.cameraPosition.target?.let { t ->
                                    val z = minOf(m.cameraPosition.zoom.toInt(), lyr.maxZoom)
                                    val n = 1 shl z
                                    val x = ((t.longitude + 180) / 360 * n).toInt().coerceIn(0, n - 1)
                                    val lr = Math.toRadians(t.latitude)
                                    val y = ((1 - Math.log(Math.tan(lr) + 1 / Math.cos(lr)) / Math.PI) / 2 * n).toInt().coerceIn(0, n - 1)
                                    if (!TileStore.has(lyr, z, x, y)) {
                                        lastBlankNoteMs = System.currentTimeMillis()
                                        notify("No saved map here at this zoom. It loads when you're back online.")
                                    }
                                }
                            }
                            if (currentLayer.value.bulkOk && m.cameraPosition.zoom >= 9) {
                                offline.enqueueView(m.projection.visibleRegion.latLngBounds, currentLayer.value, m.cameraPosition.zoom.toInt())
                            }
                        }
                        map = m
                    }
                }
            },
            modifier = Modifier.fillMaxSize().onSizeChanged { mapH = it.height },
        )
        Spacer(Modifier.align(Alignment.BottomStart).windowInsetsBottomHeight(WindowInsets.navigationBars)
            .onSizeChanged { navInsetPx = it.height })
        // Status bar scrim: a soft dark fade behind the phone's time, battery and signal so the
        // white icons read on any map, while the map still runs to the top edge.
        Box(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = 10.dp)))
                .background(Brush.verticalGradient(listOf(Color(0x8C000000), Color(0x00000000)))),
        )

        // My tracks, bottom left. Hidden while a bottom card is up.
        val cardShowing = place != null || plan != null || (activeRoute != null && !navMode) || measuring || pickingArea
        if (!cardShowing) Surface(
            onClick = { showLibrary = true },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 12.dp, bottom = 16.dp)
                .size(BUTTON_SIZE),
            shape = androidx.compose.foundation.shape.CircleShape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 1.dp,
            border = FLAT_BORDER,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Route, contentDescription = "My tracks", modifier = Modifier.size(ICON_SIZE)) }
        }
        // Measure, bottom left after My tracks (and SIM when shown).
        if (!cardShowing && !measuring) Surface(
            onClick = { place = null; measuring = true; measureA = null; measureB = null },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 12.dp + (BUTTON_SIZE + 8.dp) * (if (simEnabled) 2 else 1), bottom = 16.dp)
                .size(BUTTON_SIZE),
            shape = androidx.compose.foundation.shape.CircleShape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 1.dp,
            border = FLAT_BORDER,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Straighten, contentDescription = "Measure distance", modifier = Modifier.size(ICON_SIZE)) }
        }
        // Search, after Measure.
        if (!cardShowing) Surface(
            onClick = { showSearch = true },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 12.dp + (BUTTON_SIZE + 8.dp) * (if (simEnabled) 2 else 1), bottom = 16.dp)
                .size(BUTTON_SIZE),
            shape = androidx.compose.foundation.shape.CircleShape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 1.dp,
            border = FLAT_BORDER,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Search, contentDescription = "Search", modifier = Modifier.size(ICON_SIZE)) }
        }
        // SIM / LIVE, beside My tracks. Only when the simulator is switched on in Settings.
        if (!cardShowing && simEnabled) Surface(
            onClick = {
                if (!simMode && simulator == null) {
                    notify("Open a GPX with a track to use the simulator")
                } else {
                    simMode = !simMode
                    simRunning = false
                    fix = null  // don't show stale numbers from the other mode
                }
            },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 12.dp + BUTTON_SIZE + 8.dp, bottom = 16.dp)
                .size(BUTTON_SIZE),
            shape = androidx.compose.foundation.shape.CircleShape,
            color = if (simMode) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 1.dp,
            border = FLAT_BORDER,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(if (simMode) "SIM" else "LIVE", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Turn-by-turn: a compact, see-through panel top left, beside the compass (never under it).
        activeRoute?.takeIf { navMode }?.let { r ->
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 8.dp, top = 8.dp, end = 12.dp + BUTTON_SIZE + 8.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0D47A1).copy(alpha = 0.72f),
                contentColor = Color.White,
            ) {
                Row(Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val arrived = progress?.let { it.remainingM < 60 } == true || (simMode && simulator?.finished == true)
                    val nm = nextManeuver.takeIf { !arrived }
                    nm?.let { TurnArrow(it.second.type, Color.White, size = 44.dp); Spacer(Modifier.width(8.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (arrived) "Arrived" else nm?.let { if (it.second.verbal.isBlank()) formatDistance(progress?.remainingM ?: it.third) else formatDistance(it.third) } ?: "%.1f km".format(r.lengthKm),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 30.sp,
                        )
                        Text(
                            if (arrived) "You've reached your destination" else nm?.second?.instruction ?: "Head to the route",
                            style = MaterialTheme.typography.titleMedium,
                            lineHeight = 21.sp,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        progress?.takeIf { !arrived }?.let { p ->
                            val remainingSec = if (r.lengthKm > 0) r.timeSec * (p.remainingM / 1000) / r.lengthKm else 0.0
                            val arrive = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                                .format(java.util.Date(System.currentTimeMillis() + (remainingSec * 1000).toLong()))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    // Compact ("1h15m", "53m") so an over-an-hour trip still fits beside the arrival time.
                                    "%.0f km · %s".format(p.remainingM / 1000, formatDuration(remainingSec).replace(" min", "m").replace(" h ", "h")),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(arrive, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                    // Coverage bars and the end-route X share one narrow lane on the right (bars above the X),
                    // so they don't eat into the text column and hide the distance/time (regression in 0.18.0).
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SignalBars(
                            cellLevel,
                            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp).size(width = 22.dp, height = 15.dp),
                            on = Color.White,
                            off = Color.White.copy(alpha = 0.35f),
                        )
                        androidx.compose.material3.IconButton(
                            onClick = { confirmEnd = true },
                            modifier = Modifier.size(36.dp),
                        ) { Icon(Icons.Rounded.Close, contentDescription = "End route", tint = Color.White) }
                    }
                }
            }
        }

        // Mobile coverage bars, top centre, on a translucent dark pill. During navigation the bars sit
        // in the turn-by-turn banner instead, so this is shown only when that banner is hidden.
        if (!(navMode && activeRoute != null)) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = top),
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.35f),
            ) {
                SignalBars(
                    cellLevel,
                    modifier = Modifier
                        .padding(horizontal = 9.dp, vertical = 7.dp)
                        .size(width = 24.dp, height = 16.dp),
                    on = Color.White,
                    off = Color.White.copy(alpha = 0.4f),
                )
            }
        }

        // Distance to go, top left, on translucent white. Tap it to pick the track to follow.
        val prog = progress
        if (prog != null && !(navMode && activeRoute != null)) {
            Surface(
                onClick = { if ((gpx?.tracks?.size ?: 0) > 0) showTrackPicker = true },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = top, start = 12.dp),
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 1.dp,
            border = FLAT_BORDER,
                color = Color.White.copy(alpha = 0.75f),
            ) {
                val off = prog.offTrackM > OFF_TRACK_M
                Text(
                    if (off) "Off track · " + formatDistance(prog.offTrackM) else "%.1f km to go".format(prog.remainingM / 1000),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (off) Color(0xFFD32F2F) else Color.Black,
                )
            }
        }

        @Composable
        fun RoundButton(
            onClick: () -> Unit,
            color: Color = MaterialTheme.colorScheme.surface,
            contentColor: Color = MaterialTheme.colorScheme.onSurface,
            size: androidx.compose.ui.unit.Dp = BUTTON_SIZE,
            label: String? = null,
            content: @Composable () -> Unit,
        ) = Surface(
            onClick = onClick,
            shape = androidx.compose.foundation.shape.CircleShape,
            color = color,
            contentColor = contentColor,
            shadowElevation = 1.dp,
            border = FLAT_BORDER,
            modifier = Modifier.size(size).then(
                if (label != null) Modifier.semantics { contentDescription = label } else Modifier
            ),
        ) { Box(contentAlignment = Alignment.Center) { content() } }

        // Top right: the live compass, and the background download indicator under it.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = top, end = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // The needle points north. Tap to switch north-up / heading-up.
            RoundButton(onClick = { headingUp = !headingUp }, label = if (headingUp) "Compass, heading up. Tap for north up" else "Compass, north up. Tap for heading up") {
                CompassNeedle(bearing.toFloat(), size = 41.dp)
            }
            // Heading under the compass: your course when moving, otherwise which way the map faces.
            val f = fix
            val heading = if (f != null && f.hasBearing() && f.speed > 1) f.bearing.toDouble() else bearing
            val hd = ((heading % 360 + 360) % 360).toFloat()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.8f),
                contentColor = Color.Black,
                modifier = Modifier.widthIn(min = BUTTON_SIZE),
            ) {
                Text(
                    "%s %03.0f°".format(compass(hd), hd),
                    fontSize = 16.sp,   // 13 sp + 20% (Damien, 2026-12-13)
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            RoundButton(onClick = { showSettings = true }) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings", modifier = Modifier.size(ICON_SIZE))
            }
            if (offlineStatus.queued > 0) {
                Surface(
                    onClick = { showOffline = true },
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 1.dp,
            border = FLAT_BORDER,
                    color = if (offlineStatus.active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                ) {
                    Text(
                        when {
                            offlineStatus.paused -> "⏸ maps"
                            offlineStatus.waitingForWifi -> "⬇ Wi-Fi"
                            else -> "⬇ %,d".format(offlineStatus.queued)
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Bottom right: round buttons stacked up from the corner: Measure, zoom in and out, Map/Nav,
        // and centre-on-me in the corner. Settings lives bottom left, under My tracks.
        if (!cardShowing) Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 12.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Zoom works in Nav too: it zooms while still following you. (Shared with the handlebar remote.)
            RoundButton(onClick = { remoteZoom(1.0) }, label = "Zoom in") { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(ICON_SIZE)) }
            RoundButton(onClick = { remoteZoom(-1.0) }, label = "Zoom out") { Icon(Icons.Rounded.Remove, contentDescription = null, modifier = Modifier.size(ICON_SIZE)) }
            val modeButton: @Composable () -> Unit = {
                RoundButton(
                    onClick = { navMode = !navMode },
                    color = if (navMode) Color(0xFF1565C0) else MaterialTheme.colorScheme.surface,
                    contentColor = if (navMode) Color.White else MaterialTheme.colorScheme.onSurface,
                    label = if (navMode) "Turn-by-turn view. Tap for map view" else "Map view. Tap for turn-by-turn view",
                ) { Icon(if (navMode) Icons.Rounded.Navigation else Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(ICON_SIZE)) }
            }
            val gearButton: @Composable () -> Unit = {
                RoundButton(onClick = { showSettings = true }) { Icon(Icons.Rounded.Settings, contentDescription = "Settings", modifier = Modifier.size(ICON_SIZE)) }
            }
            val locButton: @Composable () -> Unit = {
                RoundButton(
                    onClick = {
                        if (hasLocation || simMode) {
                            map?.locationComponent?.let {
                                if (it.isLocationComponentActivated) {
                                    // Our padding first (a track or route fit leaves its own), then follow;
                                    // Nav also zooms back in to riding zoom.
                                    it.cameraMode = CameraMode.NONE
                                    followPadding(moving).let { p -> map?.moveCamera(CameraUpdateFactory.paddingTo(p[0], p[1], p[2], p[3])) }
                                    it.setCameraMode(followMode(navMode, headingUp, moving), 600,
                                        if (navMode) navZoom() else null, null, if (navMode) 0.0 else null, null)
                                }
                            }
                        } else {
                            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                        }
                    },
                ) { Icon(Icons.Rounded.MyLocation, contentDescription = "Centre on my location", modifier = Modifier.size(ICON_SIZE)) }
            }
            val dashButton: @Composable () -> Unit = {
                RoundButton(
                    onClick = { onDashStrip(true) },
                    color = Color(0xFF101418),
                    contentColor = Color.White,
                    label = "Show the dash strip",
                ) { Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(ICON_SIZE)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showDash && !dashFits) dashButton()
                modeButton()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showDash && dashFits) dashButton()
                locButton()
            }
        }

        if (showOffline) {
            val st = offlineStatus
            AlertDialog(
                onDismissRequest = { showOffline = false },
                title = { Text("Offline maps") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Every map you view is kept for use with no signal, and anything not saved loads live. " +
                                "Topo layers that allow it (Australia, NSW, QLD, Tas) also download by themselves: " +
                                "the area you look at and a strip along your tracks and route.",
                            style = MaterialTheme.typography.bodySmall,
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
                        if (st.areas.isNotEmpty()) {
                            Text("Downloaded areas", style = MaterialTheme.typography.titleSmall)
                            st.areas.forEach { a ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(a.name, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Text(
                                            a.layer.label + " · " + if (a.doneTiles >= a.tiles) "ready offline"
                                            else "%d%% downloaded (%,d of %,d tiles)".format((100L * a.doneTiles / maxOf(1, a.tiles)).toInt(), a.doneTiles, a.tiles),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    TextButton(onClick = { offline.deleteArea(a) }) { Text("Remove") }
                                }
                            }
                        }
                        Button(onClick = { showOffline = false; showSettings = false; pickingArea = true }) { Text("Download an area…") }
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
        if (simMode && simulator != null && place == null && !measuring && !pickingArea && !(activeRoute != null && !navMode)) {
            val sim = simulator
            fun restart() {
                simRunning = false
                sim.reset()
                simDistanceM = 0.0
                fix = sim.locationAt(0.0, 0.0)
                map?.locationComponent?.let {
                    if (it.isLocationComponentActivated) {
                        it.forceLocationUpdate(sim.locationAt(0.0, 0.0))
                        it.cameraMode = followMode(navMode, headingUp)
                    }
                }
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = simCardEnd, bottom = BUTTON_SIZE + 80.dp),
                shape = RoundedCornerShape(28.dp),
                shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                    Surface(
                        onClick = {
                            if (sim.finished) sim.reset()
                            simRunning = !simRunning
                            lastGestureMs = 0L  // pressing play re-follows straight away
                            simBarVisible = true
                        },
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                simRunning -> Icon(Icons.Rounded.Pause, contentDescription = "Pause")
                                sim.finished -> Icon(Icons.Rounded.Replay, contentDescription = "Again")
                                else -> Icon(Icons.Rounded.PlayArrow, contentDescription = "Play")
                            }
                        }
                    }
                    if (simBarVisible || !simRunning) {
                        Text(
                            "%.0f / %.0f km".format(simDistanceM / 1000, sim.totalM / 1000),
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
                            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MoreVert, contentDescription = "Simulator settings") }
                        }
                    }
                }
            }
            // Progress strip: how far along the ride, and how much of the 5 km map corridor is saved.
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = simCardEnd, bottom = BUTTON_SIZE + 20.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.85f),
                contentColor = Color.Black,
            ) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val rideF = if (sim.totalM > 0) (simDistanceM / sim.totalM).toFloat().coerceIn(0f, 1f) else 0f
                    Text("Ride %.0f%% · %.0f of %.0f km".format(rideF * 100, simDistanceM / 1000, sim.totalM / 1000), fontSize = 11.sp, lineHeight = 12.sp, maxLines = 1)
                    LinearProgressIndicator(progress = { rideF }, modifier = Modifier.fillMaxWidth().height(4.dp))
                    if (corridorTiles > 0) {
                        val st = offlineStatus
                        val left = minOf(st.queued, corridorTiles)
                        val mapF = ((corridorTiles - left).toFloat() / corridorTiles).coerceIn(0f, 1f)
                        Text(
                            "Maps %.0f%% · %,d of %,d tiles%s".format(
                                mapF * 100, corridorTiles - left, corridorTiles,
                                when { st.paused -> " · paused"; st.waitingForWifi -> " · waiting for Wi-Fi"; else -> "" },
                            ),
                            fontSize = 11.sp, lineHeight = 12.sp, maxLines = 1,
                        )
                        LinearProgressIndicator(
                            progress = { mapF }, color = Color(0xFF2E7D32),
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                        )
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
                            Text("Speed (km/h)", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(60, 100, 300, SIM_MAX_KMH).forEach { v ->
                                    FilterChip(
                                        selected = simSpeedKmh == v,
                                        onClick = { simSpeedKmh = v },
                                        label = { Text(when (v) { 300 -> "Fast"; SIM_MAX_KMH -> "Max"; else -> "$v" }, maxLines = 1) },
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

        if (showTrackPicker) {
            AlertDialog(
                onDismissRequest = { showTrackPicker = false },
                title = { Text("Follow which track?") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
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

        // Bottom card: a tapped waypoint or dropped pin, or the route preview. Sits above the bottom row.
        val cardModifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            .fillMaxWidth()
        val pl = place
        val pln = plan
        if (pl != null) {
            val fav = remember(pl, favTick) { savedPlaces.isFavourite(pl.name, pl.lat, pl.lon) }
            PlaceCard(
                name = pl.name,
                desc = pl.desc,
                point = GpxPoint(pl.lat, pl.lon),
                kind = pl.kind,
                here = fix?.let { GpxPoint(it.latitude, it.longitude) },
                favourite = fav,
                canSaveWaypoint = pl.isPin || pl.kind != PlaceKind.WAYPOINT,
                onDirections = { planRoute(pl.name, GpxPoint(pl.lat, pl.lon)) },
                onRidePath = if (pl.kind == PlaceKind.TRACK || pl.kind == PlaceKind.ROUTE) items.firstOrNull { it.name == pl.name }
                    ?.data?.tracks?.flatMap { it.points }?.takeIf { it.size >= 2 }?.let { path ->
                        {
                            val item = items.first { it.name == pl.name }
                            planSaved(pl.name, path, RouteProfile.entries.firstOrNull { it.name == item.profile } ?: routeProfile)
                        }
                    } else null,
                onFavourite = {
                    val on = savedPlaces.toggleFavourite(SearchResult(pl.name, pl.desc, pl.lat, pl.lon, "Mine", pl.kind))
                    favTick++
                    notify(if (on) "Added to favourites (top of Search)" else "Removed from favourites")
                },
                onSaveWaypoint = { saveWptAt = GpxPoint(pl.lat, pl.lon); place = null },
                onClose = { place = null },
                onCopied = { notify(it) },
                modifier = cardModifier,
            )
        } else if (pln != null) {
            RoutePlanCard(
                plan = pln,
                profile = routeProfile,
                routingAvailable = Router.available(context),
                onProfile = { p ->
                    val sp = pln.savedPath
                    if (sp != null && pln.stops.isEmpty()) planSaved(pln.destName, sp, p) else planRoute(pln.destName, pln.dest, pln.stops, p, pln.fromSaved)
                },
                onSelect = { i -> plan = pln.copy(selected = i) },
                onGo = { goWithPlan() },
                onAddStop = { addingStop = true; showSearch = true },
                onRemoveStop = { i -> planRoute(pln.destName, pln.dest, pln.stops.filterIndexed { j, _ -> j != i }, routeProfile, pln.fromSaved) },
                onSave = { saveRouteOpen = true },
                onClose = { plan = null },
                modifier = cardModifier,
                fuelRangeKm = fuelRangeKm,
                onFuelRange = { editFuelRange = true },
            )
        } else if (activeRoute != null && !navMode) {
            // A route is set but you left Nav: summary and Resume.
            val r = activeRoute!!
            ActiveRouteCard(
                r = r,
                destName = tripDestName,
                saved = routeSaved,
                busy = routing,
                onCancel = { activeRoute = null; tripStops = emptyList(); tripDest = null; simRunning = false; followTrack = false },
                onSave = { saveRouteOpen = true },
                onResume = { navMode = true },
                modifier = cardModifier,
            )
        }

        if (confirmEnd) AlertDialog(
            onDismissRequest = { confirmEnd = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.padding(horizontal = 24.dp),
            title = { Text("End navigation?") },
            text = { Text("Turn-by-turn stops and the route closes.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEnd = false
                    activeRoute = null; tripStops = emptyList(); tripDest = null; simRunning = false; navMode = false; simMode = false; fix = null; followTrack = false
                }) { Text("End") }
            },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Keep going") } },
        )

        notice?.let { msg ->
            LaunchedEffect(msg) { delay(4500); if (notice == msg) notice = null }
            Surface(
                onClick = { notice = null },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 8.dp, end = 12.dp + BUTTON_SIZE + 8.dp, top = when { activeRoute != null && navMode -> 112.dp; progress != null -> 56.dp; else -> 8.dp })
                    .fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = Color(0xEE212121),
                contentColor = Color.White,
                shadowElevation = 4.dp,
            ) { Text(msg, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        }

        // Map credits: one small line at the very bottom, under the buttons (tap for the full text).
        if (!cardShowing) Text(
            layer.attribution,
            fontSize = 8.sp,
            lineHeight = 9.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = Color(0xAA000000),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .background(Color(0x66FFFFFF), RoundedCornerShape(4.dp))
                .clickable { notify(layer.attribution) }
                .padding(horizontal = 4.dp),
        )

        // Scale bar, bottom left above My tracks (the SIM progress strip takes its place while simulating).
        if (metersPerPixel > 0 && pl == null && plan == null && !(activeRoute != null && !navMode) && !(simMode && simulator != null)) {
            val density = LocalDensity.current.density
            val maxM = metersPerPixel * 90 * density
            val nice = listOf(10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10_000.0, 20_000.0, 50_000.0, 100_000.0, 200_000.0)
                .lastOrNull { it <= maxM } ?: 10.0
            val widthDp = (nice / metersPerPixel / density).dp
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 14.dp, bottom = BUTTON_SIZE + 26.dp),
            ) {
                Text(if (nice >= 1000) "%.0f km".format(nice / 1000) else "%.0f m".format(nice), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.width(widthDp).height(4.dp).background(Color(0xCC000000)))
            }
        }

        // Search results on the map: a pill at the top says what they are; its X clears them.
        if (searchPins.isNotEmpty() && plan == null && !navMode) {
            Surface(
                onClick = { searchPins = emptyList(); place = null },
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp),
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                border = FLAT_BORDER,
            ) {
                Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("%s · %d".format(searchPinsLabel.ifBlank { "Results" }, searchPins.size), style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search results", modifier = Modifier.size(18.dp))
                }
            }
        }

        if (editFuelRange) FuelRangeDialog(
            current = fuelRangeKm,
            onSave = { fuelRangeKm = it; prefs.edit().putInt("fuel_range_km", it).apply(); editFuelRange = false },
            onCancel = { editFuelRange = false },
        )

        // Save a waypoint with a name.
        saveWptAt?.let { at ->
            val n = (items.firstOrNull { it.id == Library.PLACES_ID }?.data?.waypoints?.size ?: 0) + 1
            NameDialog(
                title = "Save waypoint",
                initial = "Waypoint $n",
                onSave = { name ->
                    items = library.addWaypoint(items, GpxWaypoint(at, name, ""))
                    saveWptAt = null
                    notify("Saved to My tracks > Waypoints")
                },
                onCancel = { saveWptAt = null },
            )
        }

        // Handlebar remote: guided "learn the buttons" capture, one control at a time.
        remoteLearnStep?.let { step ->
            val prompts = listOf(
                "Scroll the wheel UP (zoom in)",
                "Scroll the wheel DOWN (zoom out)",
                "Press the wheel IN (recentre)",
                "Press the BACK button (route overview)",
                "Press the NEXT button (drop a waypoint)",
            )
            AlertDialog(
                onDismissRequest = { remoteLearnStep = null },
                title = { Text("Set up handlebar remote") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Step ${step + 1} of ${prompts.size}", style = MaterialTheme.typography.labelMedium)
                        Text(prompts[step], style = MaterialTheme.typography.titleMedium)
                        Text("Press that control on your remote now. Pair the remote to the phone first.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { remoteLearnStep = null }) { Text("Cancel") } },
            )
        }
        if (saveRouteOpen) (plan?.chosen ?: activeRoute)?.let { r ->
            NameDialog(
                title = "Save route",
                initial = "Route (${r.profile.label}) %.0f km".format(r.lengthKm),
                onSave = { name ->
                    items = library.saveRoute(items, r, name)
                    saveRouteOpen = false
                    if (plan?.chosen == r) plan = plan?.copy(fromSaved = true) else routeSaved = true
                    notify("Saved to My tracks > Routes")
                },
                onCancel = { saveRouteOpen = false },
            )
        }

        // System Back closes the tool or card on screen instead of leaving the app.
        androidx.activity.compose.BackHandler(enabled = pickingArea || measuring || place != null || plan != null || searchPins.isNotEmpty() || (activeRoute != null && !navMode)) {
            when {
                pickingArea -> pickingArea = false
                measuring -> { measuring = false; measureA = null; measureB = null }
                place != null -> place = null
                plan != null -> plan = null
                searchPins.isNotEmpty() -> searchPins = emptyList()
                else -> { activeRoute = null; tripStops = emptyList(); tripDest = null; simRunning = false; followTrack = false }
            }
        }

        // Download maps: a frame on the map; pan and zoom until it covers the area, pick a layer, download.
        if (pickingArea) {
            val m = map
            val tick = camTick
            check(tick >= 0)
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 250.dp)
                    .border(3.dp, Color(0xFFFF6D00), RoundedCornerShape(4.dp))
                    .onGloballyPositioned { areaFrame = it.boundsInRoot() },
            )
            val frame = areaFrame
            val bounds = if (m != null && frame != null) {
                val nw = m.projection.fromScreenLocation(PointF(frame.left, frame.top))
                val se = m.projection.fromScreenLocation(PointF(frame.right, frame.bottom))
                org.maplibre.android.geometry.LatLngBounds.from(nw.latitude, se.longitude, se.latitude, nw.longitude)
            } else null
            val centre = m?.cameraPosition?.target
            val choices = BaseLayer.entries.filter { (it.bulkOk || it == BaseLayer.VECTOR_TOPO) && (centre == null || it.covers(centre.latitude, centre.longitude)) }
            var areaLayer by remember { mutableStateOf<BaseLayer?>(null) }
            val chosen = areaLayer?.takeIf { it in choices } ?: choices.firstOrNull { it == layer } ?: choices.firstOrNull()
            Card(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).fillMaxWidth(),
                elevation = androidx.compose.material3.CardDefaults.cardElevation(6.dp),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Download maps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Move and zoom the map so the orange frame covers the area.", style = MaterialTheme.typography.bodySmall)
                    choices.forEach { l ->
                        Row(Modifier.fillMaxWidth().clickable { areaLayer = l }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = chosen == l, onClick = { areaLayer = l })
                            Text(l.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    val vector = chosen == BaseLayer.VECTOR_TOPO
                    val vTiles = if (vector && bounds != null) VectorTopo.tilesForBounds(bounds.longitudeWest, bounds.latitudeSouth, bounds.longitudeEast, bounds.latitudeNorth) else emptyList()
                    val n = if (vector) vTiles.size.toLong() else if (bounds != null && chosen != null) offline.estimateArea(bounds, chosen) else 0L
                    val tooBig = n > (if (vector) VectorTopo.OFM_MAX_TILES.toLong() else OfflineMaps.MAX_AREA_TILES)
                    Text(
                        when {
                            chosen == null -> "No downloadable topo here. The map you view is still kept for offline use."
                            tooBig && vector -> "Too big: %,d tiles. MotoNav Topo allows 3,000 per download: zoom in.".format(n)
                            tooBig -> "Too big: %,d tiles. Zoom in to a smaller area.".format(n)
                            vector -> "MotoNav Topo to zoom 14, with hillshade and contours: %,d tiles.".format(n)
                            else -> "Full detail to zoom ${chosen.maxZoom}: %,d tiles, about %,d MB.".format(n, n * OfflineMaps.AVG_TILE_BYTES / 1_000_000)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (tooBig) Color(0xFFD32F2F) else Color.Unspecified,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { pickingArea = false }) { Text("Cancel") }
                        Button(
                            enabled = bounds != null && chosen != null && !tooBig && n > 0,
                            onClick = {
                                val c = bounds!!.center
                                // Name it after the nearest named waypoint (within 40 km), else the date.
                                val centre = GpxPoint(c.latitude, c.longitude)
                                val near = items.flatMap { it.data.waypoints }.filter { it.name.isNotBlank() }
                                    .minByOrNull { TrackSimulator.distanceM(it.point, centre) }
                                    ?.takeIf { TrackSimulator.distanceM(it.point, centre) < 40_000 }
                                val day = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date())
                                val name = (near?.let { "Around ${it.name}" } ?: "Map area, $day") + " · " + chosen!!.label.substringBefore(" (")
                                pickingArea = false
                                if (vector) {
                                    notify("Downloading MotoNav Topo for this area…")
                                    val area = bounds
                                    VectorTopo.download(vTiles) { saved ->
                                        if (saved >= 0) offline.recordArea(area, BaseLayer.VECTOR_TOPO, name, vTiles.size)
                                        notify(if (saved < 0) "No connection: MotoNav Topo couldn't download" else "MotoNav Topo saved for offline: $name (%,d new tiles)".format(saved))
                                    }
                                } else {
                                    offline.downloadArea(bounds, chosen, name)
                                    notify("Downloading. Tap the ⬇ badge for progress.")
                                }
                            },
                        ) { Text("Download") }
                    }
                }
            }
        }

        // Measure: line between the two points, draggable handles, and the distance on a card.
        if (measuring) {
            val m = map
            val tick = camTick  // read so the handles move with the map
            check(tick >= 0)
            val density = LocalDensity.current.density
            listOf(measureA, measureB).forEachIndexed { i, ll ->
                if (m != null && ll != null) {
                    val pt = m.projection.toScreenLocation(ll)
                    Box(
                        Modifier
                            .offset { androidx.compose.ui.unit.IntOffset((pt.x - 22 * density).toInt(), (pt.y - 22 * density).toInt()) }
                            .size(44.dp)
                            .pointerInput(i) {
                                detectDragGestures { change, drag ->
                                    change.consume()
                                    val cur = (if (i == 0) measureA else measureB) ?: return@detectDragGestures
                                    val p = m.projection.toScreenLocation(cur)
                                    val moved = m.projection.fromScreenLocation(PointF(p.x + drag.x, p.y + drag.y))
                                    if (i == 0) measureA = moved else measureB = moved
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .background(Color.White, androidx.compose.foundation.shape.CircleShape)
                                .padding(3.dp)
                                .background(if (i == 0) Color(0xFF2E7D32) else Color(0xFFD32F2F), androidx.compose.foundation.shape.CircleShape),
                        )
                    }
                }
            }
            Card(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp)
                    .fillMaxWidth(),
                elevation = androidx.compose.material3.CardDefaults.cardElevation(6.dp),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val a = measureA
                    val b = measureB
                    Text(
                        when {
                            a == null -> "Tap the start point"
                            b == null -> "Tap the end point"
                            else -> {
                                val d = TrackSimulator.distanceM(GpxPoint(a.latitude, a.longitude), GpxPoint(b.latitude, b.longitude))
                                val brg = ((TrackSimulator.bearingDeg(GpxPoint(a.latitude, a.longitude), GpxPoint(b.latitude, b.longitude)) % 360) + 360) % 360
                                formatDistance(d) + "  ·  " + compass(brg.toFloat()) + " %03.0f°".format(brg)
                            }
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (a != null && b != null) Text("Straight line. Drag either point to adjust.", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { measureA = null; measureB = null }) { Text("Clear") }
                        Button(onClick = { measuring = false; measureA = null; measureB = null }) { Text("Done") }
                    }
                }
            }
        }

        // Full-screen pages, drawn over everything else.
        if (showSearch) {
            val stopMode = addingStop && plan != null
            fun closeSearch() { showSearch = false; addingStop = false }
            fun showPlace(r: SearchResult) {
                map?.locationComponent?.takeIf { it.isLocationComponentActivated }?.cameraMode = CameraMode.NONE
                map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(r.lat, r.lon), 13.0), 600)
                place = PlaceInfo(r.name, r.detail, r.lat, r.lon, isPin = r.kind == PlaceKind.COORDS || r.source == "Map", kind = r.kind)
                placeRouteStep = false
            }
            SearchPage(
                items = items,
                here = fix?.let { GpxPoint(it.latitude, it.longitude) },
                mapCentre = map?.cameraPosition?.target?.let { GpxPoint(it.latitude, it.longitude) },
                online = remember { PlaceSearch.online(context) },
                saved = savedPlaces,
                title = if (stopMode) "Add a stop on the way" else "Search places or coordinates",
                pickingStop = stopMode,
                route = (activeRoute ?: plan?.chosen)?.points,
                onPick = { r ->
                    val p = plan
                    if (stopMode && p != null) {
                        closeSearch()
                        planRoute(p.destName, p.dest, p.stops + r, routeProfile, p.fromSaved)
                    } else {
                        closeSearch()
                        searchPins = emptyList()
                        showPlace(r)
                    }
                },
                onDirections = { r ->
                    closeSearch()
                    val p = plan
                    val dest = tripDest
                    when {
                        // While planning or riding a route, a place picked from "along route" becomes a stop on it.
                        p != null && !stopMode -> planRoute(p.destName, p.dest, p.stops + r, routeProfile, p.fromSaved)
                        activeRoute != null && dest != null ->
                            planRoute(tripDestName, dest, listOf(r) + tripStops.map { SearchResult("Stop", "", it.lat, it.lon, "Mine") }, routeProfile)
                        else -> planRoute(r.name, r.point)
                    }
                },
                onShowOnMap = { list, label ->
                    closeSearch()
                    searchPins = list
                    searchPinsLabel = label
                    place = null
                    map?.locationComponent?.takeIf { it.isLocationComponentActivated }?.cameraMode = CameraMode.NONE
                    zoomTarget = GpxData("", emptyList(), list.map { GpxWaypoint(it.point, it.name, "") })
                },
                onClose = { closeSearch() },
            )
        }
        if (showLibrary) {
            LibraryPage(
                items = items,
                here = fix?.let { GpxPoint(it.latitude, it.longitude) },
                findBike = BikeFinder.last(context)?.let { spot ->
                    "Parked ${BikeFinder.ago(spot.timeMs)}" to {
                        showLibrary = false
                        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(spot.lat, spot.lon), 15.0), 600)
                        place = PlaceInfo("Your bike", "Where you last parked, ${BikeFinder.ago(spot.timeMs)}",
                            spot.lat, spot.lon, isPin = false, kind = PlaceKind.WAYPOINT)
                    }
                },
                onNavigate = { item ->
                    showLibrary = false
                    // Every track in the file, in order (a multi-day ride is often one track per day).
                    item.data.tracks.flatMap { it.points }.takeIf { it.size >= 2 }?.let { path ->
                        val prof = RouteProfile.entries.firstOrNull { it.name == item.profile } ?: routeProfile
                        planSaved(item.name, path, prof)
                    }
                },
                followingId = if (followTrack && activeRoute == null) items.firstOrNull { it.visible && it.data.tracks.firstOrNull()?.points == activeTrack?.points }?.id else null,
                onStopFollow = { followTrack = false; notify("Stopped following") },
                onFollow = { item ->
                    showLibrary = false
                    if (!item.visible) items = library.setVisible(items, item.id, true)
                    val vis = items.visibleGpx()
                    val idx = vis?.tracks?.indexOfFirst { t -> item.data.tracks.firstOrNull()?.let { it.points == t.points } == true } ?: -1
                    if (idx >= 0) {
                        activeRoute = null
                        simTrackIndex = idx
                        followTrack = true
                        simRunning = false
                        notify("Following ${item.name}")
                    }
                },
                onWptToggle = { ref, v -> items = library.setWaypointVisible(items, ref.item.id, ref.index, v) },
                onWptZoom = { w ->
                    showLibrary = false
                    map?.locationComponent?.takeIf { it.isLocationComponentActivated }?.cameraMode = CameraMode.NONE
                    map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(w.point.lat, w.point.lon), 14.0), 600)
                    place = PlaceInfo(w.name.ifBlank { "Waypoint" }, w.desc, w.point.lat, w.point.lon, isPin = false, kind = PlaceKind.WAYPOINT)
                },
                onWptRename = { ref, name -> items = library.renameWaypoint(items, ref.index, name) },
                onWptDelete = { ref -> items = library.deleteWaypoint(items, ref.index) },
                onClose = { showLibrary = false },
                onImport = { openGpx.launch(gpxTypes) },
                onToggle = { item, v -> items = library.setVisible(items, item.id, v); simTrackIndex = 0; simRunning = false },
                onZoom = { item -> zoomTarget = item.data; showLibrary = false },
                onRename = { item, name -> items = library.rename(items, item.id, name) },
                onDelete = { item -> items = library.delete(items, item.id); simTrackIndex = 0; simRunning = false },
                onClearAll = {
                    items = library.clearAll(items); simTrackIndex = 0; simRunning = false; followTrack = false
                    notify("Tracks, routes and waypoints cleared. Downloaded maps kept.")
                },
            )
        }
        if (showSettings) {
            SettingsPage(
                layer = layer,
                onLayer = { l -> layer = l; prefs.edit().putString("layer", l.name).apply() },
                audioOn = audioOn,
                onAudio = { setAudio(it) },
                simEnabled = simEnabled,
                onSimEnabled = { on ->
                    simEnabled = on
                    prefs.edit().putBoolean("sim_enabled", on).apply()
                    if (!on && simMode) { simMode = false; simRunning = false; fix = null }
                },
                recording = rec.recording,
                recordedKm = rec.distanceM / 1000,
                onRecording = { setRecording(it) },
                offline = offlineStatus,
                onOffline = { showOffline = true },
                onDownloadArea = { showSettings = false; pickingArea = true },
                onImport = { openGpx.launch(gpxTypes) },
                geoPdfs = geoPdfs,
                onImportGeoPdf = { openGeoPdf.launch(geoPdfTypes) },
                onGeoPdfVisible = { id, vis -> geoPdfs = GeoPdfStore.setVisible(context, geoPdfs, id, vis) },
                onGeoPdfDelete = { id -> geoPdfs = GeoPdfStore.remove(context, geoPdfs, id) },
                trackerOn = trackerOn,
                trackerUrl = trackerUrl,
                onTracker = { on, u ->
                    Tracker.setUrl(context, u); Tracker.setEnabled(context, on)
                    trackerUrl = Tracker.url(context); trackerOn = Tracker.enabled(context)
                },
                remoteOn = remoteOn,
                onRemoteEnabled = { on -> remoteOn = on; RemoteConfig.setEnabled(context, on) },
                onRemoteLearn = { showSettings = false; remoteLearnStep = 0 },
                onRemoteReset = { RemoteConfig.resetCodes(context); notify("Remote buttons reset to defaults") },
                version = BuildConfig.VERSION_NAME,
                onClose = { showSettings = false },
            )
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
    if (LowPower.on.value) runCatching { lc.setMaxAnimationFps(LowPower.MAX_FPS) }
    lc.cameraMode = CameraMode.TRACKING
}

/** Nav mode and heading-up both turn the map with the direction of travel. */
private fun followMode(navMode: Boolean, headingUp: Boolean, moving: Boolean = true): Int = when {
    !(navMode || headingUp) -> CameraMode.TRACKING
    moving -> CameraMode.TRACKING_GPS
    else -> CameraMode.TRACKING_COMPASS
}

/** Simulated fixes always count as moving; real GPS needs a course and some speed. */
private fun isMoving(fix: Location?, simMode: Boolean, simRunning: Boolean): Boolean =
    if (simMode) simRunning else (fix != null && fix.hasBearing() && fix.speed > 2f)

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
/** The simulator's "Max" speed: a long route plays back in about an hour. */
private const val SIM_MAX_KMH = 2000

/** One size for every round map button, so the left and right sides line up. */
private const val CORRIDOR_LABEL = "5 km around your route"
private val BUTTON_SIZE = 62.dp  // 52 dp + 20% (Damien, 2026-12-13)
private val ICON_SIZE = 29.dp  // icons inside the round buttons, 24 dp + 20%
/** Flat look: a hairline edge instead of a heavy shadow keeps white buttons visible on busy maps. */
private val FLAT_BORDER = androidx.compose.foundation.BorderStroke(0.5.dp, Color(0x33000000))

private fun formatDuration(sec: Double): String {
    val m = (sec / 60).toInt()
    return if (m >= 60) "%d h %02d min".format(m / 60, m % 60) else "$m min"
}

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
