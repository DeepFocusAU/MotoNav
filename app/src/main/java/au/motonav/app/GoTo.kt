package au.motonav.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Festival
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Panorama
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Signpost
import androidx.compose.material.icons.rounded.SportsBar
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cabin
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material.icons.rounded.Water
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Date

/** Go-to blue: the Directions and Go buttons, and the route line, share it. */
val GO_BLUE = Color(0xFF1565C0)
private val DIRT_BROWN = Color(0xFF8D5A2B)
const val ROUTE_ALT_LAYER = "route-alt-line"
const val SEARCH_PIN_LAYER = "search-pin-dots"

/**
 * Planning a trip: where to, any stops on the way, the route options found and which one is picked.
 * Nothing is followed until Go.
 */
data class RoutePlan(
    val destName: String,
    val dest: GpxPoint,
    val stops: List<SearchResult> = emptyList(),
    val options: List<RouteResult> = emptyList(),
    val selected: Int = 0,
    val busy: Boolean = true,
    val error: String? = null,
    val fromSaved: Boolean = false,
    /** Longest stretch without fuel (km) per option index, once worked out (online only). */
    val fuelGapKm: Map<Int, Double> = emptyMap(),
    /** Set when riding a saved route or track: its own path, kept so a ride-style change keeps it. */
    val savedPath: List<GpxPoint>? = null,
) {
    val chosen get() = options.getOrNull(selected)
    val waypoints get() = stops.map { it.point } + dest
}

fun PlaceKind.icon(): ImageVector = when (this) {
    PlaceKind.WAYPOINT -> Icons.Rounded.Flag
    PlaceKind.TRACK -> Icons.Rounded.Timeline
    PlaceKind.ROUTE -> Icons.Rounded.Route
    PlaceKind.FAVOURITE -> Icons.Rounded.Star
    PlaceKind.COORDS -> Icons.Rounded.MyLocation
    PlaceKind.TOWN -> Icons.Rounded.LocationCity
    PlaceKind.FUEL -> Icons.Rounded.LocalGasStation
    PlaceKind.FOOD -> Icons.Rounded.Restaurant
    PlaceKind.PUB -> Icons.Rounded.SportsBar
    PlaceKind.CAMP -> Icons.Rounded.Festival
    PlaceKind.WATER -> Icons.Rounded.WaterDrop
    PlaceKind.LOOKOUT -> Icons.Rounded.Panorama
    PlaceKind.HUT -> Icons.Rounded.Cabin
    PlaceKind.TOILETS -> Icons.Rounded.Wc
    PlaceKind.MECHANIC -> Icons.Rounded.Build
    PlaceKind.PEAK -> Icons.Rounded.Terrain
    PlaceKind.WATERWAY -> Icons.Rounded.Water
    PlaceKind.PARK -> Icons.Rounded.Park
    PlaceKind.ROAD -> Icons.Rounded.Signpost
    PlaceKind.PLACE -> Icons.Rounded.Place
}

/** Icon colour per kind: your own things gold, fuel red, water blue, nature green, the rest blue-grey. */
fun PlaceKind.tint(): Color = when (this) {
    PlaceKind.WAYPOINT, PlaceKind.FAVOURITE, PlaceKind.TRACK, PlaceKind.ROUTE -> Color(0xFFE6A100)
    PlaceKind.FUEL, PlaceKind.MECHANIC -> Color(0xFFD84315)
    PlaceKind.WATER, PlaceKind.WATERWAY -> Color(0xFF0277BD)
    PlaceKind.CAMP, PlaceKind.HUT, PlaceKind.PARK, PlaceKind.PEAK, PlaceKind.LOOKOUT -> Color(0xFF2E7D32)
    PlaceKind.FOOD, PlaceKind.PUB -> Color(0xFFEF6C00)
    else -> Color(0xFF455A64)
}

/** A round, softly tinted badge with the kind's icon. */
@Composable
fun KindBadge(kind: PlaceKind, size: Int = 40) {
    Box(
        Modifier.size(size.dp).background(kind.tint().copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(kind.icon(), contentDescription = null, tint = kind.tint(), modifier = Modifier.size((size * 0.55f).dp)) }
}

fun formatKmShort(m: Double): String = when {
    m < 1000 -> "%.0f m".format(m)
    m < 10_000 -> "%.1f km".format(m / 1000)
    else -> "%,.0f km".format(m / 1000)
}

fun compassPoint(deg: Double): String =
    listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]

/** "12 km NE" from [from] to [to]. */
fun distanceAndBearing(from: GpxPoint, to: GpxPoint): String =
    formatKmShort(TrackSimulator.distanceM(from, to)) + " " + compassPoint(TrackSimulator.bearingDeg(from, to))

fun formatTripTime(sec: Double): String {
    val m = (sec / 60).toInt().coerceAtLeast(1)
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}

fun arrivalTime(ctx: Context, sec: Double): String =
    android.text.format.DateFormat.getTimeFormat(ctx).format(Date(System.currentTimeMillis() + (sec * 1000).toLong()))

private fun copyText(ctx: Context, label: String, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun share(ctx: Context, name: String, p: GpxPoint) {
    val ll = Coords.format(p)
    val text = "$name\n$ll\n${Coords.toGrid(p)}\nhttps://www.openstreetmap.org/?mlat=%.5f&mlon=%.5f#map=14/%.5f/%.5f"
        .format(java.util.Locale.ROOT, p.lat, p.lon, p.lat, p.lon)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share location"))
}

/** Go-to screens use blue for every accent (text buttons, switches, progress) so nothing clashes with Go. */
@Composable
fun GoTheme(content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    MaterialTheme(
        colorScheme = c.copy(primary = GO_BLUE, onPrimary = Color.White, primaryContainer = Color(0xFFD6E4F7), onPrimaryContainer = Color(0xFF0D3A73),
            secondaryContainer = Color(0xFFD6E4F7), surfaceVariant = Color(0xFFEEF1F4)),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

private val cardMod = Modifier.padding(horizontal = 8.dp, vertical = 8.dp).fillMaxWidth()

/**
 * The card for a place you tapped, searched or dropped a pin on: what and where it is,
 * how far, and one big Directions button. Save as favourite, save as waypoint, share.
 */
@Composable
fun PlaceCard(
    name: String,
    desc: String,
    point: GpxPoint,
    kind: PlaceKind,
    here: GpxPoint?,
    favourite: Boolean,
    canSaveWaypoint: Boolean,
    onDirections: () -> Unit,
    onRidePath: (() -> Unit)? = null,
    onFavourite: () -> Unit,
    onSaveWaypoint: () -> Unit,
    onClose: () -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    GoTheme {
    Card(modifier.then(cardMod), elevation = CardDefaults.cardElevation(6.dp), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                KindBadge(kind)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).padding(top = 2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (desc.isNotBlank()) Text(desc, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    here?.let {
                        Text(distanceAndBearing(it, point) + " from you", style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                IconButton(onClick = { share(ctx, name, point) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share location", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
            }
            // Coordinates and grid reference: tap to copy.
            Text(
                Coords.format(point) + "\nMGA " + Coords.toGrid(point),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 6.dp, end = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { copyText(ctx, name, Coords.format(point)); onCopied("Coordinates copied") }
                    .padding(vertical = 4.dp),
            )
            // A saved track or route: ride its own path rather than a fresh route.
            if (onRidePath != null) OutlinedButton(
                onClick = onRidePath,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.padding(top = 6.dp, end = 8.dp).fillMaxWidth().height(40.dp),
            ) {
                Icon(Icons.Rounded.Route, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ride this " + if (kind == PlaceKind.ROUTE) "route" else "track", maxLines = 1)
            }
            Row(Modifier.padding(top = 6.dp, end = 8.dp), verticalAlignment = Alignment.Top) {
                Button(
                    onClick = onDirections,
                    colors = ButtonDefaults.buttonColors(containerColor = GO_BLUE),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(44.dp).weight(1f),
                ) {
                    Icon(Icons.Rounded.Directions, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Directions", fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Spacer(Modifier.width(6.dp))
                RoundAction(if (favourite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favourite) "Saved" else "Save",
                    tint = if (favourite) Color(0xFFE6A100) else MaterialTheme.colorScheme.onSurface, onClick = onFavourite)
                if (canSaveWaypoint) RoundAction(Icons.Rounded.AddLocationAlt, "Waypoint", onClick = onSaveWaypoint)
            }
        }
    }
    }
}

/** A round icon button with a small label under it (Google Maps style). */
@Composable
private fun RoundAction(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Column(
        Modifier.padding(start = 2.dp).width(62.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(40.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp)) }
        Text(label, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Route preview: ride style, the route options (time, distance, arrival, how much is dirt, which roads),
 * stops on the way, and Go. Tapping an option (or its grey line on the map) picks it.
 */
@Composable
fun RoutePlanCard(
    plan: RoutePlan,
    profile: RouteProfile,
    routingAvailable: Boolean,
    onProfile: (RouteProfile) -> Unit,
    onSelect: (Int) -> Unit,
    onGo: () -> Unit,
    onAddStop: () -> Unit,
    onRemoveStop: (Int) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    fuelRangeKm: Int = 250,
    onFuelRange: () -> Unit = {},
) {
    val ctx = LocalContext.current
    GoTheme {
    Card(modifier.then(cardMod), elevation = CardDefaults.cardElevation(6.dp), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Flag, contentDescription = null, tint = Color(0xFFD32F2F), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("To " + plan.destName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
            }
            // Ride style.
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(end = 8.dp, top = 2.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RouteProfile.entries.forEach { p ->
                    val on = p == profile
                    Surface(
                        onClick = { if (!on) onProfile(p) },
                        enabled = !plan.busy,
                        shape = RoundedCornerShape(50),
                        color = if (on) GO_BLUE else MaterialTheme.colorScheme.surface,
                        contentColor = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                        border = if (on) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(p.label, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            if (plan.stops.isNotEmpty()) {
                plan.stops.forEachIndexed { i, s ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                        Box(Modifier.size(20.dp).background(Color(0xFF455A64), CircleShape), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                style = androidx.compose.ui.text.TextStyle(
                                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                                    lineHeight = 11.sp,
                                    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                                        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                                        androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                                    ),
                                ))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Stop: " + s.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                        IconButton(onClick = { onRemoveStop(i) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove stop", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            when {
                plan.busy -> Column(Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = GO_BLUE, trackColor = GO_BLUE.copy(alpha = 0.15f))
                    Text("Finding routes offline…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
                plan.error != null -> Text(
                    plan.error,
                    style = MaterialTheme.typography.bodyMedium, color = Color(0xFFC62828),
                    modifier = Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp),
                )
                else -> Column(Modifier.heightIn(max = 196.dp).verticalScroll(rememberScrollState()).padding(end = 8.dp)) {
                    plan.options.forEachIndexed { i, r -> RouteOptionRow(ctx, r, i == plan.selected, plan.options.size > 1) { onSelect(i) } }
                }
            }
            plan.fuelGapKm[plan.selected]?.takeIf { !plan.busy }?.let { gap ->
                val short = gap > fuelRangeKm
                Row(
                    Modifier.padding(end = 8.dp, top = 2.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (short) Color(0xFFFFF3E0) else Color.Transparent)
                        .clickable(onClick = onFuelRange).padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.LocalGasStation, contentDescription = null, modifier = Modifier.size(16.dp),
                        tint = if (short) Color(0xFFE65100) else Color(0xFF2E7D32))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (short) "%.0f km without fuel: more than your %d km range".format(gap, fuelRangeKm)
                        else "Fuel at least every %.0f km (range %d km)".format(gap, fuelRangeKm),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (short) FontWeight.Bold else FontWeight.Normal,
                        color = if (short) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            Row(Modifier.padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onAddStop, enabled = !plan.busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Add stop", maxLines = 1) }
                if (plan.chosen != null && !plan.fromSaved) TextButton(onClick = onSave, enabled = !plan.busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Save", maxLines = 1) }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onGo,
                    enabled = !plan.busy && plan.chosen != null,
                    colors = ButtonDefaults.buttonColors(containerColor = GO_BLUE),
                    contentPadding = PaddingValues(horizontal = 22.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(Icons.Rounded.Navigation, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Go", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
        }
    }
    }
}

@Composable
private fun RouteOptionRow(ctx: Context, r: RouteResult, selected: Boolean, showTag: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val s = r.surface
    val dirt = s?.let { if (it.unsealedKm >= 0.5) "%.0f km dirt".format(it.unsealedKm) else "all sealed" }
    Column(
        Modifier
            .padding(vertical = 3.dp)
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected) Modifier.background(GO_BLUE.copy(alpha = 0.08f)).border(1.5.dp, GO_BLUE, shape)
                  else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = if (selected) 7.dp else 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatTripTime(r.timeSec), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = if (selected) GO_BLUE else MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Text(formatKmShort(r.lengthKm * 1000) + if (!selected && dirt != null && !(showTag && r.tag.isNotEmpty())) " · $dirt" else "",
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            // The tag takes whatever room is left, at the right, and gives way (ellipsis) before the time or distance do.
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (showTag && r.tag.isNotEmpty()) {
                    val c = if (r.tag == "Most dirt") DIRT_BROWN else GO_BLUE
                    Text(r.tag, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1, color = c,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp).background(c.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 2.dp))
                }
            }
        }
        // Only the picked route shows its full detail; the others stay one line so the map keeps its room.
        if (selected) {
            Text(
                listOfNotNull("Arrive " + arrivalTime(ctx, r.timeSec), dirt).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (s != null && s.totalKm > 0) SurfaceBar(s, Modifier.padding(top = 4.dp))
            if (r.via.isNotEmpty()) Text(r.via, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** A thin bar: sealed in grey, dirt in brown, 4WD track in dark brown. */
@Composable
fun SurfaceBar(s: RouteSurface, modifier: Modifier = Modifier) {
    val total = s.totalKm.coerceAtLeast(0.001)
    val track = (s.trackKm / total).toFloat().coerceIn(0f, 1f)
    val dirt = ((s.unsealedKm - s.trackKm) / total).toFloat().coerceIn(0f, 1f)
    val sealed = (1f - dirt - track).coerceIn(0f, 1f)
    Row(modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))) {
        if (sealed > 0f) Box(Modifier.weight(sealed).height(5.dp).background(Color(0xFF90A4AE)))
        if (dirt > 0f) Box(Modifier.weight(dirt).height(5.dp).background(Color(0xFFC08A4E)))
        if (track > 0f) Box(Modifier.weight(track).height(5.dp).background(DIRT_BROWN))
    }
}

/** The card for a route that's ready but not being navigated (you left Nav): summary, Cancel, Save, Resume. */
@Composable
fun ActiveRouteCard(
    r: RouteResult,
    destName: String,
    saved: Boolean,
    busy: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    GoTheme {
    Card(modifier.then(cardMod), elevation = CardDefaults.cardElevation(6.dp), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Flag, contentDescription = null, tint = Color(0xFFD32F2F), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (destName.isNotBlank()) "To $destName" else "Route ready", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTripTime(r.timeSec), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = GO_BLUE)
                Spacer(Modifier.width(8.dp))
                Text(formatKmShort(r.lengthKm * 1000) + " · " + r.profile.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            Text(
                listOfNotNull("Arrive " + arrivalTime(ctx, r.timeSec), r.surface?.let { "%.0f km dirt".format(it.unsealedKm) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            r.surface?.takeIf { it.totalKm > 0 }?.let { SurfaceBar(it, Modifier.padding(top = 4.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFC62828))) { Text("End route") }
                if (!saved) TextButton(onClick = onSave, enabled = !busy, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Save") }
                if (busy) Text("Rerouting…", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                else Spacer(Modifier.weight(1f))
                Button(onClick = onResume, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = GO_BLUE),
                    modifier = Modifier.height(44.dp)) {
                    Icon(Icons.Rounded.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Resume", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    }
}

// ---------- Map layers ----------

/**
 * Route options on the map: the other options as grey lines (tap one to pick it), and the dirt
 * stretches of the chosen route as a brown dashed line on top of the blue route line.
 */
fun org.maplibre.android.maps.Style.showRouteOptions(options: List<RouteResult>, selected: Int, shown: RouteResult?) {
    val alts = options.withIndex().filter { it.index != selected }.map { (i, r) ->
        Feature.fromGeometry(LineString.fromLngLats(r.points.map { Point.fromLngLat(it.lon, it.lat) })).apply { addNumberProperty("idx", i) }
    }
    val dirt = shown?.surface?.dirtLines.orEmpty().filter { it.size >= 2 }.map { l ->
        Feature.fromGeometry(LineString.fromLngLats(l.map { Point.fromLngLat(it.lon, it.lat) }))
    }
    val altFc = FeatureCollection.fromFeatures(alts)
    val dirtFc = FeatureCollection.fromFeatures(dirt)
    val altSrc = getSourceAs<GeoJsonSource>("route-alts")
    if (altSrc != null) {
        altSrc.setGeoJson(altFc)
        getSourceAs<GeoJsonSource>("route-dirt")?.setGeoJson(dirtFc)
        return
    }
    addSource(GeoJsonSource("route-alts", altFc))
    addSource(GeoJsonSource("route-dirt", dirtFc))
    val altCasing = LineLayer("route-alt-casing", "route-alts").withProperties(
        PropertyFactory.lineColor("#ffffff"), PropertyFactory.lineWidth(10f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val altLine = LineLayer(ROUTE_ALT_LAYER, "route-alts").withProperties(
        PropertyFactory.lineColor("#8fa4b8"), PropertyFactory.lineWidth(6f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val dirtLine = LineLayer("route-dirt-line", "route-dirt").withProperties(
        PropertyFactory.lineColor("#c08a4e"), PropertyFactory.lineWidth(3f),
        PropertyFactory.lineDasharray(arrayOf(1.5f, 1.2f)),
        PropertyFactory.lineCap(Property.LINE_CAP_BUTT), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    // Alternatives go under the main route; the dirt dashes over it.
    if (getLayer("route-casing") != null) {
        addLayerBelow(altCasing, "route-casing"); addLayerBelow(altLine, "route-casing")
        addLayerAbove(dirtLine, "route-line")
    } else {
        addOverlay(altCasing); addOverlay(altLine); addOverlay(dirtLine)
    }
}

/** Destination flag and numbered stops for the trip being planned or ridden. */
fun org.maplibre.android.maps.Style.showTripMarkers(dest: GpxPoint?, stops: List<GpxPoint>) {
    val feats = stops.mapIndexed { i, p -> Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply { addStringProperty("label", "${i + 1}"); addStringProperty("kind", "stop") } } +
        listOfNotNull(dest?.let { p -> Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply { addStringProperty("label", ""); addStringProperty("kind", "dest") } })
    val fc = FeatureCollection.fromFeatures(feats)
    val src = getSourceAs<GeoJsonSource>("trip-marks")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("trip-marks", fc))
    addOverlay(CircleLayer("trip-mark-dots", "trip-marks").withProperties(
        PropertyFactory.circleRadius(Expression.match(Expression.get("kind"), Expression.literal("dest"), Expression.literal(9f), Expression.literal(10f))),
        PropertyFactory.circleColor(Expression.match(Expression.get("kind"), Expression.literal("dest"), Expression.color(android.graphics.Color.parseColor("#d32f2f")), Expression.color(android.graphics.Color.parseColor("#455a64")))),
        PropertyFactory.circleStrokeColor("#ffffff"),
        PropertyFactory.circleStrokeWidth(3f),
    ))
    addOverlay(SymbolLayer("trip-mark-labels", "trip-marks").withProperties(
        PropertyFactory.textField(Expression.get("label")),
        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
        PropertyFactory.textSize(11f),
        PropertyFactory.textColor("#ffffff"),
        PropertyFactory.textAllowOverlap(true),
        PropertyFactory.textIgnorePlacement(true),
    ))
}

/** Search results ("Show on map"): small coloured dots with names; tap one for its card. */
fun org.maplibre.android.maps.Style.showSearchPins(results: List<SearchResult>) {
    val fc = FeatureCollection.fromFeatures(results.mapIndexed { i, r ->
        Feature.fromGeometry(Point.fromLngLat(r.lon, r.lat)).apply {
            addNumberProperty("idx", i)
            addStringProperty("name", r.name)
            addStringProperty("colour", "#%06X".format(0xFFFFFF and r.kind.tint().toArgbInt()))
        }
    })
    val src = getSourceAs<GeoJsonSource>("search-pins")
    if (src != null) { src.setGeoJson(fc); return }
    addSource(GeoJsonSource("search-pins", fc))
    addOverlay(CircleLayer(SEARCH_PIN_LAYER, "search-pins").withProperties(
        PropertyFactory.circleRadius(8f),
        PropertyFactory.circleColor(Expression.get("colour")),
        PropertyFactory.circleStrokeColor("#ffffff"),
        PropertyFactory.circleStrokeWidth(2.5f),
    ))
    addOverlay(SymbolLayer("search-pin-labels", "search-pins").withProperties(
        PropertyFactory.textField(Expression.get("name")),
        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
        PropertyFactory.textSize(11f),
        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
        PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
        PropertyFactory.textHaloColor("#ffffff"),
        PropertyFactory.textHaloWidth(1.5f),
        PropertyFactory.textOptional(true),
    ).apply { minZoom = 9f })
}

private fun Color.toArgbInt(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt(),
)

/** Set the bike's fuel range (km), used to warn about long stretches without fuel. */
@Composable
fun FuelRangeDialog(current: Int, onSave: (Int) -> Unit, onCancel: () -> Unit) {
    var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(current.toString()) }
    GoTheme {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onCancel,
            title = { Text("Fuel range") },
            text = {
                Column {
                    Text("How far your bike goes on a tank, with some spare. Routes warn when fuel stops are further apart.",
                        style = MaterialTheme.typography.bodySmall)
                    androidx.compose.material3.OutlinedTextField(
                        value = text,
                        onValueChange = { v -> text = v.filter { it.isDigit() }.take(4) },
                        singleLine = true,
                        suffix = { Text("km") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = { TextButton(enabled = (text.toIntOrNull() ?: 0) in 30..2000, onClick = { onSave(text.toInt()) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        )
    }
}
