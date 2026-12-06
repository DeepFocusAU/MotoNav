package au.motonav.app

/**
 * The Husky701 Dash (github.com/DeepFocusAU/husky701-dash) can run MotoNav full screen with its
 * tacho strip floating over the bottom of the screen. It tells MotoNav how tall the strip is, so
 * MotoNav keeps its own controls above it and uses the rest of the screen, status bar area included.
 *
 * - Launch intent extra [EXTRA_HEIGHT_PX]: the strip's height in pixels (0 = no strip).
 * - Broadcast [ACTION] with the same extra whenever the strip appears, changes or goes away.
 */
object DashStrip {
    const val ACTION = "au.motonav.app.action.DASH_STRIP"
    const val EXTRA_HEIGHT_PX = "au.motonav.app.extra.DASH_STRIP_PX"
}
