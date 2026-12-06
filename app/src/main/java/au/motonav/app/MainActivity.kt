package au.motonav.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import org.maplibre.android.MapLibre

class MainActivity : ComponentActivity() {
    /** A GPX file handed to us by another app ("Open with" / "Share"). */
    private val incomingGpx = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        // Riding: keep the screen on while the app is in front.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        incomingGpx.value = intent.gpxUri()
        setContent {
            MaterialTheme {
                MapScreen(incomingGpx = incomingGpx.value, onIncomingHandled = { incomingGpx.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.gpxUri()?.let { incomingGpx.value = it }
    }

    @Suppress("DEPRECATION")
    private fun Intent.gpxUri(): Uri? = when (action) {
        Intent.ACTION_VIEW -> data
        Intent.ACTION_SEND -> getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }
}
