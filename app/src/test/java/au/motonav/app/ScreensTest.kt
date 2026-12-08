package au.motonav.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots of the go-to screens at the Note 10's real size with Damien's display zoom
 * (320 x 676 dp). CI uploads them as the "screens" artifact.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w320dp-h676dp-port-xxhdpi")
class ScreensTest {
    private val here = GpxPoint(-33.4190, 149.5775)  // Bathurst
    private val hillEnd = GpxPoint(-33.0328, 149.4167)

    @Composable
    private fun OnMap(content: @Composable () -> Unit) = MaterialTheme {
        Box(Modifier.fillMaxSize().background(Color(0xFFE8E4D8)), contentAlignment = Alignment.BottomCenter) { content() }
    }

    private fun route(km: Double, min: Int, dirt: Double, track: Double, tag: String, via: String) = RouteResult(
        points = listOf(here, hillEnd), maneuvers = emptyList(), lengthKm = km, timeSec = min * 60.0,
        profile = RouteProfile.GRAVEL, surface = RouteSurface(km - dirt, dirt, track, emptyList()), tag = tag, via = via,
    )

    private val options = listOf(
        route(83.0, 78, 21.0, 0.0, "Fastest", "via Hill End Road and Bridle Track"),
        route(71.0, 96, 48.0, 12.0, "Most dirt", "via Bridle Track and Turon River Road"),
        route(92.0, 84, 4.0, 0.0, "", "via Sofala Road"),
    )

    @Test fun placeCard() = captureRoboImage("build/screens/1_place_card.png") {
        OnMap {
            PlaceCard("Royal Hotel Hill End", "Pub · Hill End, Bathurst Regional", hillEnd, PlaceKind.PUB, here,
                favourite = true, canSaveWaypoint = true, onDirections = {}, onFavourite = {}, onSaveWaypoint = {}, onClose = {}, onCopied = {})
        }
    }

    @Test fun routeOptions() = captureRoboImage("build/screens/2_route_options.png") {
        OnMap {
            RoutePlanCard(
                RoutePlan("Royal Hotel Hill End", hillEnd, options = options, busy = false, fuelGapKm = mapOf(0 to 83.0)),
                RouteProfile.GRAVEL, true, {}, {}, {}, {}, {}, {}, {},
            )
        }
    }

    @Test fun routeOptionsWithStop() = captureRoboImage("build/screens/3_route_options_stop.png") {
        OnMap {
            RoutePlanCard(
                RoutePlan("Royal Hotel Hill End", hillEnd,
                    stops = listOf(SearchResult("Ampol Kelso", "Fuel", -33.41, 149.60, "Map", PlaceKind.FUEL)),
                    options = listOf(route(312.0, 290, 140.0, 22.0, "Best", "via Bridle Track")), busy = false, fuelGapKm = mapOf(0 to 280.0)),
                RouteProfile.ADVENTURE, true, {}, {}, {}, {}, {}, {}, {},
            )
        }
    }

    @Test fun routeFinding() = captureRoboImage("build/screens/4_route_finding.png") {
        OnMap { RoutePlanCard(RoutePlan("Hill End", hillEnd), RouteProfile.GRAVEL, true, {}, {}, {}, {}, {}, {}, {}) }
    }

    @Test fun activeRoute() = captureRoboImage("build/screens/5_route_paused.png") {
        OnMap { ActiveRouteCard(options[1], "Royal Hotel Hill End", saved = false, busy = false, onCancel = {}, onSave = {}, onResume = {}) }
    }

    @Test fun searchEmpty() {
        val saved = SavedPlaces(ApplicationProvider.getApplicationContext())
        saved.addRecent(SearchResult("Sofala", "Village · Bathurst Regional", -33.08, 149.69, "Map", PlaceKind.TOWN))
        saved.addRecent(SearchResult("Turon Gates", "Camp site · Capertee", -33.06, 149.93, "Map", PlaceKind.CAMP))
        saved.addRecent(SearchResult("Ampol Kelso", "Fuel · 24 h", -33.41, 149.60, "Map", PlaceKind.FUEL))
        saved.toggleFavourite(SearchResult("Home", "My waypoint", -33.70, 150.30, "Mine", PlaceKind.WAYPOINT))
        captureRoboImage("build/screens/6_search_start.png") {
            MaterialTheme {
                SearchPage(emptyList(), here, here, online = true, saved = saved,
                    onPick = {}, onDirections = {}, onShowOnMap = { _, _ -> }, onClose = {})
            }
        }
    }

    @Test fun searchStop() {
        val saved = SavedPlaces(ApplicationProvider.getApplicationContext())
        captureRoboImage("build/screens/7_search_add_stop.png") {
            MaterialTheme {
                SearchPage(emptyList(), here, here, online = false, saved = saved, title = "Add a stop on the way", pickingStop = true,
                    onPick = {}, onDirections = {}, onShowOnMap = { _, _ -> }, onClose = {})
            }
        }
    }
}
