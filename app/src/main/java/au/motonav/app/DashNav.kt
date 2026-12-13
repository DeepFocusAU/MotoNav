package au.motonav.app

import android.content.Context
import android.content.Intent

/**
 * Turn-by-turn for the Husky701 Dash (github.com/DeepFocusAU/husky701-dash), shown in the row
 * under its speed.
 *
 * MotoNav sends the whole route once, whenever one starts, is rerouted or ends, and the dash
 * follows it with its own GPS. That keeps the dash's next turn and distance live even while
 * MotoNav is behind the dash and not drawing (its screen code pauses then).
 *
 * - Broadcast [ACTION_ROUTE] to the dash: [EXTRA_ACTIVE] false = no route; otherwise the route
 *   line ([EXTRA_LAT], [EXTRA_LON]) and its manoeuvres ([EXTRA_TEXT], [EXTRA_TYPE] (Valhalla
 *   manoeuvre types, as TurnArrow draws them), [EXTRA_INDEX] (where each begins on the line)).
 * - The dash sends [ACTION_REQUEST] when it starts, and the last route is sent again.
 */
object DashNav {
    const val ACTION_ROUTE = "au.motonav.app.action.NAV_ROUTE"
    const val ACTION_REQUEST = "au.motonav.app.action.NAV_ROUTE_REQUEST"
    const val DASH_PACKAGE = "com.husky701.dash"

    const val EXTRA_ACTIVE = "au.motonav.app.extra.NAV_ACTIVE"
    const val EXTRA_ID = "au.motonav.app.extra.NAV_ID"
    const val EXTRA_LAT = "au.motonav.app.extra.NAV_LAT"
    const val EXTRA_LON = "au.motonav.app.extra.NAV_LON"
    const val EXTRA_TEXT = "au.motonav.app.extra.NAV_TEXT"
    const val EXTRA_TYPE = "au.motonav.app.extra.NAV_TYPE"
    const val EXTRA_INDEX = "au.motonav.app.extra.NAV_INDEX"

    /** Keeps one broadcast well inside Android's ~1 MB limit (16 bytes a point). */
    private const val MAX_POINTS = 20_000

    @Volatile private var last: RouteResult? = null
    private var id = 0L

    /** The active route changed (null = none). */
    fun send(context: Context, route: RouteResult?) {
        if (route == null && last == null) return
        last = route
        id++
        broadcast(context, route)
    }

    /** The dash asked: send the current route again. */
    fun resend(context: Context) = broadcast(context, last)

    private fun broadcast(context: Context, route: RouteResult?) {
        val intent = Intent(ACTION_ROUTE).setPackage(DASH_PACKAGE).putExtra(EXTRA_ID, id)
        if (route == null || route.points.size < 2) {
            intent.putExtra(EXTRA_ACTIVE, false)
        } else {
            val step = (route.points.size + MAX_POINTS - 1) / MAX_POINTS   // thin very long routes
            val pts = route.points.filterIndexed { i, _ -> i % step == 0 || i == route.points.size - 1 }
            intent.putExtra(EXTRA_ACTIVE, true)
                .putExtra(EXTRA_LAT, DoubleArray(pts.size) { pts[it].lat })
                .putExtra(EXTRA_LON, DoubleArray(pts.size) { pts[it].lon })
                .putExtra(EXTRA_TEXT, route.maneuvers.map { it.instruction }.toTypedArray())
                .putExtra(EXTRA_TYPE, route.maneuvers.map { it.type }.toIntArray())
                .putExtra(EXTRA_INDEX, route.maneuvers.map { (it.beginIndex / step).coerceAtMost(pts.size - 1) }.toIntArray())
        }
        runCatching { context.sendBroadcast(intent) }
    }
}
