package au.motonav.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Search, Google Maps style but for the bush: one box for places, your waypoints, tracks and routes,
 * favourites, typed coordinates and MGA grid references; quick "nearby" buttons (fuel, pubs, camping,
 * water...); recent searches. Every row has a Directions button for one tap to the route options.
 *
 * [title] changes for "Add a stop" so the same page picks a stop on the way.
 */
@Composable
fun SearchPage(
    items: List<LibraryItem>,
    here: GpxPoint?,
    mapCentre: GpxPoint?,
    online: Boolean,
    saved: SavedPlaces,
    title: String = "Search places or coordinates",
    pickingStop: Boolean = false,
    route: List<GpxPoint>? = null,
    onPick: (SearchResult) -> Unit,
    onDirections: (SearchResult) -> Unit,
    onShowOnMap: (List<SearchResult>, String) -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("motonav", android.content.Context.MODE_PRIVATE) }
    var nearbyFirst by remember { mutableStateOf(prefs.getBoolean("search_nearby_first", true)) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    // With a route planned or being ridden, the quick buttons search along it (3 km either side).
    var alongRoute by remember { mutableStateOf(route != null) }
    var remote by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recents by remember { mutableStateOf(saved.recents()) }
    val favourites = remember { saved.favourites() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val from = here ?: mapCentre

    val coords = remember(query) { Coords.parse(query) }
    val local = remember(query, items) { PlaceSearch.local(query, items, favourites) }

    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    // Scrolling the results puts the keyboard away, so the whole list can be seen.
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) keyboard?.hide() }

    LaunchedEffect(query, online, nearbyFirst) {
        if (category != null) return@LaunchedEffect
        remote = emptyList(); error = null
        if (!online || query.trim().length < 3 || coords != null) return@LaunchedEffect
        delay(350)  // wait for typing to pause
        busy = true
        runCatching { PlaceSearch.remote(query, if (nearbyFirst) mapCentre ?: here else null) }
            .onSuccess { remote = it }
            .onFailure { error = "Online search didn't answer. Your own places still show." }
        busy = false
    }
    LaunchedEffect(category, alongRoute) {
        val cat = category ?: return@LaunchedEffect
        val centre = mapCentre ?: here
        remote = emptyList(); error = null
        if (!online) { error = "Nearby search needs a connection."; return@LaunchedEffect }
        busy = true
        if (alongRoute && route != null) {
            runCatching { PlaceSearch.alongRoute(cat, route, here) }
                .onSuccess { remote = it; if (it.isEmpty()) error = "No ${cat.label.lowercase()} within 3 km of the route ahead." }
                .onFailure { error = "Along-route search didn't answer. Try again in a moment." }
        } else if (centre == null) {
            error = "Waiting for the map"
        } else {
            runCatching { PlaceSearch.nearby(cat, centre) }
                .onSuccess { remote = it; if (it.isEmpty()) error = "No ${cat.label.lowercase()} found within 120 km of the map." }
                .onFailure { error = "Nearby search didn't answer. Try again in a moment." }
        }
        busy = false
    }

    fun pick(r: SearchResult) {
        keyboard?.hide()
        if (r.kind != PlaceKind.COORDS) recents = saved.addRecent(r)
        onPick(r)
    }
    fun go(r: SearchResult) {
        keyboard?.hide()
        if (r.kind != PlaceKind.COORDS) recents = saved.addRecent(r)
        onDirections(r)
    }

    BackHandler(onBack = { if (category != null) category = null else onClose() })
    GoTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.navigationBarsPadding()) {
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Color(0xFF1E2A30)))
            // Search box in the title bar.
            Surface(shadowElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (category != null) category = null else onClose() }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Box(
                        Modifier.weight(1f).height(44.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) Text(
                            category?.let { "${it.label} " + if (alongRoute && route != null) "along your route" else "near the map" } ?: title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (category != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it; category = null },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(GO_BLUE),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    if (query.isNotEmpty() || category != null) {
                        IconButton(onClick = { query = ""; category = null; runCatching { focus.requestFocus() }; keyboard?.show() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    } else Spacer(Modifier.width(8.dp))
                }
            }
            // Nearby: one tap for the things riders look for.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Category.entries.forEach { c ->
                    val on = c == category
                    Surface(
                        onClick = { keyboard?.hide(); query = ""; category = if (on) null else c },
                        shape = RoundedCornerShape(50),
                        color = if (on) c.kind.tint() else MaterialTheme.colorScheme.surface,
                        contentColor = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                        border = if (on) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(c.kind.icon(), contentDescription = null, tint = if (on) Color.White else c.kind.tint(), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(c.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
            }
            if (category != null && route != null) {
                Row(Modifier.padding(start = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(true to "Along route", false to "Near the map").forEach { (v, label) ->
                        val on = alongRoute == v
                        Surface(
                            onClick = { alongRoute = v },
                            shape = RoundedCornerShape(8.dp),
                            color = if (on) GO_BLUE.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
                            contentColor = if (on) GO_BLUE else MaterialTheme.colorScheme.onSurfaceVariant,
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (on) GO_BLUE else MaterialTheme.colorScheme.outlineVariant),
                        ) { Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = GO_BLUE) else Spacer(Modifier.height(2.dp))
            HorizontalDivider()

            val searching = query.trim().isNotEmpty() || category != null
            LazyColumn(Modifier.weight(1f).imePadding(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                if (!searching) {
                    if (favourites.isNotEmpty()) {
                        item { SectionHeader("Favourites", Icons.Rounded.Star) }
                        items(favourites) { r -> ResultRow(r.copy(kind = PlaceKind.FAVOURITE), from, { pick(r) }, { go(r) }, pickingStop) }
                    }
                    if (recents.isNotEmpty()) {
                        item {
                            SectionHeader("Recent", Icons.Rounded.History) {
                                Text("Clear", style = MaterialTheme.typography.labelLarge, color = GO_BLUE,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { saved.clearRecents(); recents = emptyList() }
                                        .padding(horizontal = 12.dp, vertical = 4.dp))
                            }
                        }
                        items(recents) { r -> ResultRow(r, from, { pick(r) }, { go(r) }, pickingStop) }
                    }
                    item { Tips(nearbyFirst, online) { nearbyFirst = it; prefs.edit().putBoolean("search_nearby_first", it).apply() } }
                } else {
                    coords?.let { p ->
                        val r = SearchResult("%.5f, %.5f".format(java.util.Locale.ROOT, p.lat, p.lon), Coords.toGrid(p), p.lat, p.lon, "Mine", PlaceKind.COORDS)
                        item { SectionHeader("Coordinates") }
                        item { ResultRow(r, from, { pick(r) }, { go(r) }, pickingStop) }
                    }
                    if (category == null && local.isNotEmpty()) {
                        item { SectionHeader("Yours") }
                        items(local) { r -> ResultRow(r, from, { pick(r) }, { go(r) }, pickingStop) }
                    }
                    if (remote.isNotEmpty()) {
                        item {
                            SectionHeader(category?.let { "${it.label} · " + if (alongRoute && route != null) "in route order" else "nearest first" } ?: "Places") {
                                if (!pickingStop) TextButton(onClick = { keyboard?.hide(); onShowOnMap(remote, category?.label ?: query.trim()) }) {
                                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Show on map")
                                }
                            }
                        }
                        items(remote) { r -> ResultRow(r, from, { pick(r) }, { go(r) }, pickingStop) }
                    }
                    item {
                        val msg = when {
                            error != null -> error!!
                            busy -> null
                            !online && category == null -> "Offline: showing your own places and typed coordinates."
                            coords == null && local.isEmpty() && remote.isEmpty() && query.trim().length >= 3 -> "Nothing found for \"${query.trim()}\"."
                            query.trim().length in 1..2 -> "Keep typing…"
                            else -> null
                        }
                        if (msg != null) Text(msg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}
}

@Composable
private fun SectionHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
private fun ResultRow(r: SearchResult, from: GpxPoint?, onPick: () -> Unit, onGo: () -> Unit, pickingStop: Boolean) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPick).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindBadge(r.kind, 38)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val away = from?.let { distanceAndBearing(it, r.point) }
            Text(listOfNotNull(away, r.detail.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // One tap to route options (or, when adding a stop, the row itself picks it).
        if (!pickingStop) IconButton(onClick = onGo) {
            Icon(Icons.Rounded.Directions, contentDescription = "Directions to ${r.name}", tint = GO_BLUE)
        }
    }
}

@Composable
private fun Tips(nearbyFirst: Boolean, online: Boolean, onNearbyFirst: (Boolean) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Try", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(
            "Hill End" to "towns, campgrounds, peaks, creeks",
            "-33.87, 151.21" to "coordinates, also 33°52'S 151°12'E",
            "56H 334000 6252000" to "an MGA grid reference",
        ).forEach { (eg, what) ->
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(eg, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).clickable { onNearbyFirst(!nearbyFirst) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Nearby results first", style = MaterialTheme.typography.bodyMedium)
                Text("Sends a rough area (about 10 km)", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = nearbyFirst, onCheckedChange = onNearbyFirst)
        }
        if (!online) Text("Offline: your waypoints, tracks, favourites and coordinates still work.",
            style = MaterialTheme.typography.bodyMedium, color = Color(0xFFC62828), modifier = Modifier.padding(top = 8.dp))
    }
}
