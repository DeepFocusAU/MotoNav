package au.motonav.app

/**
 * The MotoDash (github.com/DeepFocusAU/MotoDash) can run MotoNav full screen with its
 * tacho strip floating over the bottom of the screen. It tells MotoNav how tall the strip is, so
 * MotoNav keeps its own controls above it and uses the rest of the screen, status bar area included.
 *
 * - Launch intent extra [EXTRA_HEIGHT_PX]: the strip's height in pixels (0 = no strip).
 * - Broadcast [ACTION] with the same extra whenever the strip appears, changes or goes away.
 */
object DashStrip {
    const val ACTION = "au.motonav.app.action.DASH_STRIP"
    const val EXTRA_HEIGHT_PX = "au.motonav.app.extra.DASH_STRIP_PX"

    /**
     * Sent with the height by a dash that lets MotoNav hide the strip: true while it is hidden
     * (MotoNav then uses the whole screen and shows a tab to bring it back). A dash that never sends
     * it can't be hidden, so MotoNav shows no hide tab.
     */
    const val EXTRA_HIDDEN = "au.motonav.app.extra.DASH_STRIP_HIDDEN"

    /**
     * Sent with the height: the dash's screen brightness, 0 to 1 (its level, night dimming included),
     * or -1 for the phone's own. While the strip shows, its window sets the screen brightness; once
     * hidden it can't, so MotoNav applies this to its own window, and the map doesn't jump brighter.
     */
    const val EXTRA_BRIGHTNESS = "au.motonav.app.extra.DASH_BRIGHTNESS"

    /** MotoNav asks the dash to hide (visible = false) or show the strip. The dash answers with [ACTION]. */
    const val DASH_PKG = "com.husky701.dash"
    const val DASH_ACTION_VISIBLE = "com.husky701.dash.action.STRIP_VISIBLE"
    const val DASH_EXTRA_VISIBLE = "com.husky701.dash.extra.VISIBLE"

    /**
     * MotoNav asks, each time it comes to the front, whether the strip is still up. A dash with its
     * strip up answers with [ACTION]; no answer within [QUERY_TIMEOUT_MS] means no strip, so MotoNav
     * uses the whole screen (for example when it is opened by itself after the dash has closed).
     */
    const val DASH_ACTION_QUERY = "com.husky701.dash.action.STRIP_QUERY"
    const val QUERY_TIMEOUT_MS = 700L
}
