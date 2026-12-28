package au.motonav.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A full-screen page drawn over the map, with a back arrow. System Back closes it too. */
@Composable
fun FullScreenPage(
    title: String,
    onClose: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // imePadding: with the keyboard up the page ends at its top edge, so lists still scroll to the end.
        Column(Modifier.navigationBarsPadding().imePadding()) {
            // Dark band behind the phone's status icons (they are white throughout the app).
            Spacer(
                Modifier.fillMaxWidth()
                    .windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars)
                    .background(Color(0xFF1E2A30)),
            )
            Surface(shadowElevation = 2.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back") }
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    actions()
                }
            }
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

private enum class LibrarySort(val label: String) { NEWEST("Newest"), NAME("Name"), LONGEST("Longest") }
private enum class LibraryTab(val label: String) { TRACKS("Tracks"), ROUTES("Routes"), WAYPOINTS("Waypoints") }

/** One waypoint in My waypoints: where it lives, and the waypoint itself. */
data class WaypointRef(val item: LibraryItem, val index: Int, val wpt: GpxWaypoint) {
    val visible get() = item.visible && index !in item.hiddenWpts
    val editable get() = item.kind == ItemKind.PLACES
}

/** My tracks: tracks, routes and waypoints, Gaia "Saved" style. */
@Composable
fun LibraryPage(
    items: List<LibraryItem>,
    here: GpxPoint?,
    onClose: () -> Unit,
    onImport: () -> Unit,
    onToggle: (LibraryItem, Boolean) -> Unit,
    onZoom: (LibraryItem) -> Unit,
    onRename: (LibraryItem, String) -> Unit,
    onDelete: (LibraryItem) -> Unit,
    onClearAll: () -> Unit,
    onNavigate: (LibraryItem) -> Unit,
    onFollow: (LibraryItem) -> Unit,
    /** "Find my bike": a caption (e.g. "Parked 2 h ago") and what to do when tapped, or null if never parked. */
    findBike: Pair<String, () -> Unit>? = null,
    followingId: String? = null,
    onStopFollow: () -> Unit = {},
    onWptToggle: (WaypointRef, Boolean) -> Unit,
    onWptZoom: (GpxWaypoint) -> Unit,
    onWptRename: (WaypointRef, String) -> Unit,
    onWptDelete: (WaypointRef) -> Unit,
) {
    var tab by remember { mutableStateOf(LibraryTab.TRACKS) }
    var sort by remember { mutableStateOf(LibrarySort.NEWEST) }
    var source by remember { mutableStateOf(0) }  // 0 all, 1 recorded in MotoNav, 2 imported
    var renaming by remember { mutableStateOf<LibraryItem?>(null) }
    var deleting by remember { mutableStateOf<LibraryItem?>(null) }
    var clearingAll by remember { mutableStateOf(false) }
    var renamingWpt by remember { mutableStateOf<WaypointRef?>(null) }
    var deletingWpt by remember { mutableStateOf<WaypointRef?>(null) }
    val date = remember { SimpleDateFormat("d MMM yy", Locale.getDefault()) }

    FullScreenPage(
        title = "My tracks",
        onClose = onClose,
        actions = {
            if (items.isNotEmpty()) TextButton(onClick = { clearingAll = true }) { Text("Clear all") }
            // Icon only, so the title fits on one line at 320 dp.
            IconButton(onClick = onImport) { Icon(Icons.Rounded.Add, contentDescription = "Import GPX or KML") }
        },
    ) {
        Column {
            findBike?.let { (caption, onFind) ->
                androidx.compose.material3.Surface(
                    onClick = onFind,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.TwoWheeler, contentDescription = null)
                        Column(Modifier.weight(1f)) {
                            Text("Find my bike", fontWeight = FontWeight.Bold)
                            Text(caption, style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
                }
            }
            TabRow(selectedTabIndex = tab.ordinal) {
                LibraryTab.entries.forEach { t ->
                    Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) })
                }
            }
            when (tab) {
                LibraryTab.TRACKS, LibraryTab.ROUTES -> {
                    val isRoutes = tab == LibraryTab.ROUTES
                    Text(
                        if (isRoutes) "Routes are paths MotoNav planned on the roads, for turn-by-turn."
                        else "Tracks are where someone actually rode: imported GPX or recorded here.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    // Filters and sort share one row that scrolls sideways, to leave room for the list.
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isRoutes) {
                            listOf("All", "Recorded", "Imported").forEachIndexed { i, label ->
                                FilterChip(selected = source == i, onClick = { source = i }, label = { Text(label) })
                            }
                            Text("|", color = MaterialTheme.colorScheme.outline)
                        }
                        LibrarySort.entries.forEach { s ->
                            FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                        }
                    }
                    val list = items.filter {
                        if (isRoutes) it.kind == ItemKind.ROUTE
                        else when (source) {
                            1 -> it.kind == ItemKind.RECORDED
                            2 -> it.kind == ItemKind.TRACK
                            else -> it.kind == ItemKind.TRACK || it.kind == ItemKind.RECORDED
                        }
                    }
                        .let { l ->
                            when (sort) {
                                LibrarySort.NEWEST -> l.sortedByDescending { it.addedMs }
                                LibrarySort.NAME -> l.sortedBy { it.name.lowercase() }
                                LibrarySort.LONGEST -> l.sortedByDescending { it.lengthKm }
                            }
                        }
                    if (list.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(if (isRoutes) "No saved routes yet" else "No tracks yet", style = MaterialTheme.typography.titleMedium)
                            if (!isRoutes) Button(onClick = onImport) { Text("Import GPX or KML") }
                        }
                    }
                    LazyColumn {
                        items(list, key = { it.id }) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onZoom(item) }.padding(start = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = { onToggle(item, !item.visible) }) {
                                    Icon(if (item.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = if (item.visible) "Shown on map. Tap to hide" else "Hidden. Tap to show on map")
                                }
                                Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (item.kind == ItemKind.RECORDED || item.kind == ItemKind.TRACK) {
                                        val rec = item.kind == ItemKind.RECORDED
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (rec) Color(0xFFD32F2F) else Color(0xFF546E7A),
                                            contentColor = Color.White,
                                        ) {
                                            Text(if (rec) "● RECORDED" else "IMPORTED", fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                                        }
                                    }
                                    Text(item.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val kind = when (item.kind) {
                                        ItemKind.RECORDED -> "Recorded"
                                        ItemKind.ROUTE -> "Route" + (item.profile?.let { p -> " · " + p.lowercase().replaceFirstChar { it.uppercase() } } ?: "")
                                        else -> "Imported"
                                    }
                                    Text(
                                        (if (isRoutes) "$kind · " else "") + "${date.format(Date(item.addedMs))} · %.0f km".format(item.lengthKm) +
                                            (remember(item.id, item.data) { item.data.ascentM }?.let { " · ↑ %,.0f m".format(it) } ?: "") +
                                            if (item.data.waypoints.isNotEmpty()) " · ${item.data.waypoints.size} wpt" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                    )
                                }
                                if (isRoutes) TextButton(onClick = { onNavigate(item) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Go") }
                                else if (item.id == followingId) TextButton(onClick = onStopFollow, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Stop") }
                                else TextButton(onClick = { onFollow(item) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Follow") }
                                // Rename and delete live in a menu, so names and stats get the width.
                                Box {
                                    var menu by remember { mutableStateOf(false) }
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More for ${item.name}") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        if (!isRoutes) DropdownMenuItem(text = { Text("Navigate along it") }, leadingIcon = { Icon(Icons.Rounded.Navigation, null) },
                                            onClick = { menu = false; onNavigate(item) })
                                        DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                            onClick = { menu = false; renaming = item })
                                        DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                            onClick = { menu = false; deleting = item })
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
                LibraryTab.WAYPOINTS -> {
                    val wpts = items.flatMap { item -> item.data.waypoints.mapIndexed { i, w -> WaypointRef(item, i, w) } }
                        .sortedWith(compareByDescending<WaypointRef> { it.editable }.thenBy { it.item.name }.thenBy { it.wpt.name.lowercase() })
                    Text(
                        "Your own waypoints first (long-press your location or the map to add one), then waypoints from imported GPX files.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    if (wpts.isEmpty()) {
                        Text("No waypoints yet", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(24.dp))
                    }
                    LazyColumn {
                        items(wpts, key = { "${it.item.id}:${it.index}" }) { ref ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onWptZoom(ref.wpt) }.padding(start = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = { onWptToggle(ref, !ref.visible) }) {
                                    Icon(if (ref.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = if (ref.visible) "Shown on map. Tap to hide" else "Hidden. Tap to show on map")
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(ref.wpt.name.ifBlank { "Waypoint" }, style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val away = here?.let { " · %s away".format(formatKm(TrackSimulator.distanceM(it, ref.wpt.point))) } ?: ""
                                    Text(
                                        (if (ref.editable) "Mine" else ref.item.name) + away,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (ref.editable) {
                                    IconButton(onClick = { renamingWpt = ref }) { Icon(Icons.Rounded.Edit, contentDescription = "Rename") }
                                    IconButton(onClick = { deletingWpt = ref }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete") }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    renaming?.let { item ->
        NameDialog("Rename", item.name, onSave = { onRename(item, it); renaming = null }, onCancel = { renaming = null })
    }
    renamingWpt?.let { ref ->
        NameDialog("Rename waypoint", ref.wpt.name, onSave = { onWptRename(ref, it); renamingWpt = null }, onCancel = { renamingWpt = null })
    }
    if (clearingAll) {
        val tracks = items.count { it.kind == ItemKind.TRACK || it.kind == ItemKind.RECORDED }
        val routes = items.count { it.kind == ItemKind.ROUTE }
        val wpts = items.sumOf { it.data.waypoints.size }
        AlertDialog(
            onDismissRequest = { clearingAll = false },
            title = { Text("Clear all?") },
            text = {
                Text(
                    "This deletes ${plural(tracks, "track")}, ${plural(routes, "route")} and ${plural(wpts, "waypoint")} from this phone. It can't be undone.\n\n" +
                        "Downloaded maps are kept, so the areas you saved still work offline.",
                )
            },
            confirmButton = { TextButton(onClick = { onClearAll(); clearingAll = false }) { Text("Delete all") } },
            dismissButton = { TextButton(onClick = { clearingAll = false }) { Text("Cancel") } },
        )
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete?") },
            text = { Text("\"${item.name}\" will be removed from MotoNav. Rides saved in Downloads/MotoNav stay there.") },
            confirmButton = { TextButton(onClick = { onDelete(item); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    deletingWpt?.let { ref ->
        AlertDialog(
            onDismissRequest = { deletingWpt = null },
            title = { Text("Delete waypoint?") },
            text = { Text("\"${ref.wpt.name}\" will be removed.") },
            confirmButton = { TextButton(onClick = { onWptDelete(ref); deletingWpt = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deletingWpt = null }) { Text("Cancel") } },
        )
    }
}

/** A small dialog with one name field. */
@Composable
fun NameDialog(title: String, initial: String, onSave: (String) -> Unit, onCancel: () -> Unit, confirm: String = "Save") {
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

private fun formatKm(m: Double) = if (m < 1000) "%.0f m".format(m) else "%.1f km".format(m / 1000)

/** Settings, in sections. */
@Composable
fun SettingsPage(
    layer: BaseLayer,
    onLayer: (BaseLayer) -> Unit,
    audioOn: Boolean,
    onAudio: (Boolean) -> Unit,
    simEnabled: Boolean,
    onSimEnabled: (Boolean) -> Unit,
    recording: Boolean,
    recordedKm: Double,
    onRecording: (Boolean) -> Unit,
    offline: OfflineStatus,
    onOffline: () -> Unit,
    onDownloadArea: () -> Unit,
    onImport: () -> Unit,
    geoPdfs: List<GeoPdfMap> = emptyList(),
    onImportGeoPdf: () -> Unit = {},
    onGeoPdfVisible: (String, Boolean) -> Unit = { _, _ -> },
    onGeoPdfDelete: (String) -> Unit = {},
    trackerOn: Boolean = false,
    trackerUrl: String = "",
    onTracker: (Boolean, String) -> Unit = { _, _ -> },
    remoteOn: Boolean = false,
    onRemoteEnabled: (Boolean) -> Unit = {},
    onRemoteLearn: () -> Unit = {},
    onRemoteReset: () -> Unit = {},
    version: String,
    onClose: () -> Unit,
) {
    var trackUrl by remember(trackerUrl) { mutableStateOf(trackerUrl) }
    FullScreenPage(title = "Settings", onClose = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            Section("Map")
            BaseLayer.entries.forEach { l ->
                Row(
                    Modifier.fillMaxWidth().clickable { onLayer(l) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = layer == l, onClick = { onLayer(l) })
                    Column {
                        Text(l.label, style = MaterialTheme.typography.bodyLarge)
                        Text(l.note, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Section("Imported maps (GeoPDF)")
            geoPdfs.forEach { m ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(m.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onGeoPdfVisible(m.id, !m.visible) }) {
                        Icon(
                            if (m.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = if (m.visible) "Shown on map. Tap to hide" else "Hidden. Tap to show on map",
                        )
                    }
                    IconButton(onClick = { onGeoPdfDelete(m.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove ${m.name}")
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onImportGeoPdf).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text(
                    "Import GeoPDF from phone",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
            }
            Text(
                "Georeferenced PDF map sheets (e.g. NSW topo). Shown as an overlay on the map, kept for offline use.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Section("Navigation")
            Row(
                Modifier.fillMaxWidth().clickable { onAudio(!audioOn) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Voice prompts", style = MaterialTheme.typography.bodyLarge)
                    Text("Spoken turns in Nav mode", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = audioOn, onCheckedChange = onAudio)
            }

            Row(
                Modifier.fillMaxWidth().clickable { onSimEnabled(!simEnabled) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Simulator", style = MaterialTheme.typography.bodyLarge)
                    Text("Shows a SIM/LIVE button to ride a track without moving. Off: always live GPS.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = simEnabled, onCheckedChange = onSimEnabled)
            }

            Section("Track history")
            Row(
                Modifier.fillMaxWidth().clickable { onRecording(!recording) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Save track history", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (recording) "Recording where you ride: %.1f km so far. Turn off to save it to My tracks.".format(recordedKm)
                        else "Records the track you actually ride, even with the screen off, and shows it on the map. Off: nothing is recorded or shown.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = recording, onCheckedChange = onRecording)
            }

            Section("Bike tracker")
            Row(
                Modifier.fillMaxWidth().clickable { onTracker(!trackerOn, trackUrl) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Show tracker on map", style = MaterialTheme.typography.bodyLarge)
                    Text("Reads a find-my-bike beacon's location from your Haystack bridge and marks it in purple. Off: nothing is fetched.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = trackerOn, onCheckedChange = { onTracker(it, trackUrl) })
            }
            OutlinedTextField(
                value = trackUrl,
                onValueChange = { trackUrl = it },
                label = { Text("Tracker URL") },
                placeholder = { Text("http://192.168.1.126:6177/tracker") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onTracker(trackerOn, trackUrl) }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Button(
                // When it's off, saving a URL also turns it on; when on, just save the URL.
                onClick = { onTracker(trackerOn || trackUrl.isNotBlank(), trackUrl) },
                enabled = trackUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) { Text(if (trackerOn) "Save tracker URL" else "Save and turn on") }

            Section("Handlebar remote")
            Row(
                Modifier.fillMaxWidth().clickable { onRemoteEnabled(!remoteOn) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Bluetooth bar remote", style = MaterialTheme.typography.bodyLarge)
                    Text("Wheel zooms, push recentres, Back shows the whole route, Next drops a waypoint. The wheel's volume keys won't change the phone volume.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = remoteOn, onCheckedChange = onRemoteEnabled)
            }
            Button(
                onClick = onRemoteLearn,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) { Text("Set up buttons") }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onRemoteReset).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Reset buttons to defaults", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

            Section("Offline maps")
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onDownloadArea).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Download maps", style = MaterialTheme.typography.bodyLarge)
                    Text("Pick an area on the map and save it at full detail for no-signal riding.", style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Rounded.Add, contentDescription = null)
            }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOffline).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Saved maps", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "%,d tiles, %.0f MB".format(offline.savedTiles, offline.savedBytes / 1e6) +
                            (if (offline.areas.isNotEmpty()) " · ${offline.areas.size} areas" else "") +
                            if (offline.queued > 0) " · %,d to go".format(offline.queued) else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("Manage", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }

            Section("Tracks")
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onImport).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Import GPX or KML file", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.Add, contentDescription = null)
            }

            Section("About")
            Text(
                "MotoNav $version\nOpen source ADV navigation for Australia.\n" +
                    "Maps: NSW Spatial Services (CC BY 4.0), OpenTopoMap, © OpenStreetMap contributors.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

private fun plural(n: Int, word: String) = "%,d %s%s".format(n, word, if (n == 1) "" else "s")
