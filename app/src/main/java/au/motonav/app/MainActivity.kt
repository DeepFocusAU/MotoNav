package au.motonav.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.maplibre.android.MapLibre

class MainActivity : ComponentActivity() {
    /** A GPX file handed to us by another app ("Open with" / "Share"). */
    private val incomingGpx = mutableStateOf<Uri?>(null)
    /** A GeoPDF handed to us by another app ("Open with" / "Share"). */
    private val incomingGeoPdf = mutableStateOf<Uri?>(null)

    /** Height in px of the MotoDash's tacho strip over the bottom of the screen (0 = none). */
    private val dashStripPx = mutableIntStateOf(0)
    /** The dash supports hiding its strip (it sends [DashStrip.EXTRA_HIDDEN]), and whether it is hidden now. */
    private val dashCanHide = mutableStateOf(false)
    private val dashHidden = mutableStateOf(false)
    private val inPopup = mutableStateOf(false)
    private val dashBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {}
    }

    private val dashStripReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacks(noDashStrip)
            readDashStrip(intent)
        }
    }
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    /** The dash didn't answer: its strip is gone, so the map takes the whole screen. */
    private val noDashStrip = Runnable { clearDashStrip() }
    private val lowPowerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = LowPower.readDash(intent)
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = LowPower.readBattery(intent)
    }
    private val dashNavReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = DashNav.resend(context)
    }
    /**
     * Handlebar remote forwarded from MotoDash: in the mini-split the dash's tacho strip overlay can hold
     * key focus, so MotoDash catches the remote press there and forwards the mapped input to us to act on
     * (zoom etc.), just as if MotoNav had received the key itself.
     */
    private val remoteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val name = intent.getStringExtra(REMOTE_EXTRA_INPUT) ?: return
            runCatching { RemoteInput.valueOf(name) }.getOrNull()?.let { RemoteBus.events.tryEmit(it) }
        }
    }

    /**
     * Handlebar remote: route hardware key events (from a BLE remote seen as a keyboard/media device)
     * to the map. When enabled, matched keys are consumed so the wheel's volume keys zoom the map
     * without touching the phone's volume. This runs only while MotoNav has key focus, which includes
     * when it is the full-screen map under MotoDash's tacho strip.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        if (RemoteBus.learning) {
            // Capture any key (other than system Back) for remapping, and swallow it.
            if (event.action == android.view.KeyEvent.ACTION_DOWN && code != android.view.KeyEvent.KEYCODE_BACK) {
                RemoteBus.learnCode.tryEmit(code)
            }
            return code != android.view.KeyEvent.KEYCODE_BACK
        }
        if (RemoteConfig.enabled(this)) {
            val input = RemoteConfig.inputFor(this, code)
            if (input != null) {
                if (event.action == android.view.KeyEvent.ACTION_DOWN) RemoteBus.events.tryEmit(input)
                return true  // consume down and up, so volume keys never change the phone volume
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        TileStore.init(this)
        // Riding: keep the screen on while the app is in front.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // White status bar icons over a dark scrim, so they read on any map.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        intent.incomingUri()?.let { (uri, isPdf) -> if (isPdf) incomingGeoPdf.value = uri else incomingGpx.value = uri }
        inPopup.value = isInMultiWindowMode
        // Reopened from Recents (or recreated), the intent is the old one from the dash: its strip
        // may be long gone. Start full screen; the query in onResume brings the strip back if it is up.
        val fromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !fromHistory) readDashStrip(intent)
        ContextCompat.registerReceiver(this, dashStripReceiver, IntentFilter(DashStrip.ACTION), ContextCompat.RECEIVER_EXPORTED)
        // L/Power: the dash's setting, else the phone battery (the sticky broadcast answers at once)
        LowPower.readDash(intent)
        ContextCompat.registerReceiver(this, lowPowerReceiver, IntentFilter(LowPower.ACTION), ContextCompat.RECEIVER_EXPORTED)
        LowPower.readBattery(ContextCompat.registerReceiver(this, batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED))
        ContextCompat.registerReceiver(this, dashNavReceiver, IntentFilter(DashNav.ACTION_REQUEST), ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(this, remoteReceiver, IntentFilter(REMOTE_ACTION), ContextCompat.RECEIVER_EXPORTED)
        // Under the dash strip MotoNav is the bike's map: Back with nothing open stays on the map
        // instead of closing it. Added first, so the map's own Back handlers (tools, cards) win.
        onBackPressedDispatcher.addCallback(this, dashBack)
        setContent {
            MaterialTheme {
                // Under the dash strip: the map fills the screen above it, status bar area included.
                // (In a pop-up window the dash already sized the window, so nothing to leave out.)
                // With the strip hidden the map has the whole screen.
                val underStrip = !inPopup.value && dashStripPx.intValue > 0
                val stripPx = if (underStrip && !dashHidden.value) dashStripPx.intValue else 0
                val stripDp = with(LocalDensity.current) { stripPx.toDp() }
                // The keyboard comes up over the strip, so the strip's height counts as already
                // taken off the keyboard's: pages pad only for the part of the keyboard above it.
                Box(Modifier.fillMaxSize().padding(bottom = stripDp).consumeWindowInsets(PaddingValues(bottom = stripDp))) {
                    MapScreen(
                        incomingGpx = incomingGpx.value,
                        onIncomingHandled = { incomingGpx.value = null },
                        incomingGeoPdf = incomingGeoPdf.value,
                        onIncomingGeoPdfHandled = { incomingGeoPdf.value = null },
                        dashStrip = if (underStrip && dashCanHide.value) dashHidden.value else null,
                        onDashStrip = { visible -> askDashStrip(visible) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.incomingUri()?.let { (uri, isPdf) -> if (isPdf) incomingGeoPdf.value = uri else incomingGpx.value = uri }
        readDashStrip(intent)
        LowPower.readDash(intent)
    }

    override fun onResume() {
        super.onResume()
        // Is the dash's strip still over us? Opened by itself, MotoNav must not keep a stale gap.
        runCatching { sendBroadcast(Intent(DashStrip.DASH_ACTION_QUERY).setPackage(DashStrip.DASH_PKG)) }
        handler.removeCallbacks(noDashStrip)
        if (dashStripPx.intValue > 0) handler.postDelayed(noDashStrip, DashStrip.QUERY_TIMEOUT_MS)
    }

    override fun onPause() {
        handler.removeCallbacks(noDashStrip)
        super.onPause()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(dashStripReceiver) }
        runCatching { unregisterReceiver(lowPowerReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(dashNavReceiver) }
        runCatching { unregisterReceiver(remoteReceiver) }
        super.onDestroy()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        inPopup.value = isInMultiWindowMode
        applySystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()   // bars swiped in come back hidden
    }

    private fun readDashStrip(intent: Intent?) {
        if (intent?.hasExtra(DashStrip.EXTRA_HEIGHT_PX) != true) return
        dashStripPx.intValue = intent.getIntExtra(DashStrip.EXTRA_HEIGHT_PX, 0).coerceAtLeast(0)
        dashCanHide.value = intent.hasExtra(DashStrip.EXTRA_HIDDEN)
        dashHidden.value = dashStripPx.intValue > 0 && intent.getBooleanExtra(DashStrip.EXTRA_HIDDEN, false)
        dashBack.isEnabled = dashStripPx.intValue > 0
        applySystemBars()
        // Follow the dash's brightness (Damien, 2026-12-14): full screen matches the mini dash view.
        applyBrightness(if (dashStripPx.intValue > 0) intent.getFloatExtra(DashStrip.EXTRA_BRIGHTNESS, -1f) else -1f)
    }

    /** -1 = the phone's own brightness. */
    private fun applyBrightness(level: Float) {
        val v = if (level in 0f..1f) level else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window.attributes.screenBrightness != v) window.attributes = window.attributes.apply { screenBrightness = v }
    }

    private fun clearDashStrip() {
        applyBrightness(-1f)
        dashStripPx.intValue = 0
        dashCanHide.value = false
        dashHidden.value = false
        dashBack.isEnabled = false
        applySystemBars()
    }

    /** Asks the MotoDash to hide or show its tacho strip. It answers with the new state. */
    private fun askDashStrip(visible: Boolean) {
        runCatching {
            sendBroadcast(Intent(DashStrip.DASH_ACTION_VISIBLE).setPackage(DashStrip.DASH_PKG)
                .putExtra(DashStrip.DASH_EXTRA_VISIBLE, visible))
        }
    }

    /** With the dash strip up (or hidden by the rider), MotoNav runs full screen: no status or navigation bar. */
    private fun applySystemBars() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (dashStripPx.intValue > 0 && !isInMultiWindowMode) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** A file handed to us by another app, and whether it's a GeoPDF (vs a GPX). */
    @Suppress("DEPRECATION")
    private fun Intent.incomingUri(): Pair<Uri, Boolean>? {
        val uri = when (action) {
            Intent.ACTION_VIEW -> data
            Intent.ACTION_SEND -> getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        } ?: return null
        val isPdf = type == "application/pdf" ||
            runCatching { contentResolver.getType(uri) }.getOrNull() == "application/pdf" ||
            (uri.lastPathSegment ?: "").endsWith(".pdf", ignoreCase = true)
        return uri to isPdf
    }
}
