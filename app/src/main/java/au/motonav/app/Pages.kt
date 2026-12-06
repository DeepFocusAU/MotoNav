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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Surface(shadowElevation = 2.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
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

/** My tracks: every imported and recorded GPX, Gaia "Saved" style. */
@Composable
fun LibraryPage(
    items: List<LibraryItem>,
    onClose: () -> Unit,
    onImport: () -> Unit,
    onToggle: (LibraryItem, Boolean) -> Unit,
    onZoom: (LibraryItem) -> Unit,
    onRename: (LibraryItem, String) -> Unit,
    onDelete: (LibraryItem) -> Unit,
) {
    var sort by remember { mutableStateOf(LibrarySort.NEWEST) }
    var renaming by remember { mutableStateOf<LibraryItem?>(null) }
    var deleting by remember { mutableStateOf<LibraryItem?>(null) }
    val sorted = when (sort) {
        LibrarySort.NEWEST -> items.sortedByDescending { it.addedMs }
        LibrarySort.NAME -> items.sortedBy { it.name.lowercase() }
        LibrarySort.LONGEST -> items.sortedByDescending { it.lengthKm }
    }
    val date = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }

    FullScreenPage(
        title = "My tracks",
        onClose = onClose,
        actions = {
            TextButton(onClick = onImport) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Import")
            }
        },
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LibrarySort.entries.forEach { s ->
                    FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                }
            }
            if (items.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("No tracks yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Import GPX files from your phone (Downloads, Drive, email attachments), " +
                            "or tap REC on the map to record a ride.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onImport) { Text("Import GPX from phone") }
                }
            }
            LazyColumn {
                items(sorted, key = { it.id }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onZoom(item) }.padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = item.visible, onCheckedChange = { onToggle(item, it) })
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val kind = if (item.name.startsWith("MotoNav ")) "Recorded" else "Imported"
                            Text(
                                "$kind ${date.format(Date(item.addedMs))} · %.0f km · ${item.data.tracks.size} tracks · ${item.data.waypoints.size} wpts"
                                    .format(item.lengthKm),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                            )
                        }
                        IconButton(onClick = { onZoom(item) }) { Icon(Icons.Filled.Place, contentDescription = "Show on map") }
                        IconButton(onClick = { renaming = item }) { Icon(Icons.Filled.Edit, contentDescription = "Rename") }
                        IconButton(onClick = { deleting = item }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    renaming?.let { item ->
        var name by remember(item.id) { mutableStateOf(item.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { onRename(item, name.trim()); renaming = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete track?") },
            text = { Text("\"${item.name}\" will be removed from MotoNav. Rides saved in Downloads/MotoNav stay there.") },
            confirmButton = { TextButton(onClick = { onDelete(item); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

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
    onImport: () -> Unit,
    version: String,
    onClose: () -> Unit,
) {
    FullScreenPage(title = "Settings", onClose = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            Section("Map")
            BaseLayer.entries.forEach { l ->
                Row(
                    Modifier.fillMaxWidth().clickable { onLayer(l) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = layer == l, onClick = { onLayer(l) })
                    Text(l.label, style = MaterialTheme.typography.bodyLarge)
                }
            }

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

            Section("Recording")
            Row(
                Modifier.fillMaxWidth().clickable { onRecording(!recording) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Record my track", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (recording) "Recording: %.1f km. Turn off to save it to My tracks.".format(recordedKm)
                        else "Keeps recording with the screen off",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = recording, onCheckedChange = onRecording)
            }

            Section("Offline maps")
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOffline).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("NSW Topo on this phone", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "%,d tiles, %.0f MB".format(offline.savedTiles, offline.savedBytes / 1e6) +
                            if (offline.queued > 0) " · %,d to go".format(offline.queued) else " · up to date",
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
                Text("Import GPX from phone", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.Add, contentDescription = null)
            }

            Section("About")
            Text(
                "MotoNav $version\nOpen source ADV navigation for NSW and Victoria.\n" +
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
