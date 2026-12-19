package au.motonav.app

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * The phone's own mobile-coverage level, 0..4 bars, or -1 when there is no service (no SIM, out of
 * range, or flight mode). Reads the cellular signal only; it works whether or not MotoDash is running,
 * so MotoNav shows coverage on its own. Level 0..4 needs no extra permission.
 */
@Composable
fun rememberCellLevel(): State<Int> {
    val context = LocalContext.current
    val level = remember { mutableStateOf(-1) }
    DisposableEffect(Unit) {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (tm == null) {
            level.value = -1
            return@DisposableEffect onDispose { }
        }
        fun apply(s: SignalStrength?) {
            val inService = tm.simState == TelephonyManager.SIM_STATE_READY
            level.value = if (!inService || s == null) -1 else s.level.coerceIn(0, 4)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = apply(signalStrength)
            }
            runCatching { tm.registerTelephonyCallback(context.mainExecutor, cb) }
            onDispose { runCatching { tm.unregisterTelephonyCallback(cb) } }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onSignalStrengthsChanged(s: SignalStrength) = apply(s)
            }
            @Suppress("DEPRECATION")
            runCatching { tm.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS) }
            onDispose {
                @Suppress("DEPRECATION")
                runCatching { tm.listen(listener, PhoneStateListener.LISTEN_NONE) }
            }
        }
    }
    return level
}

/**
 * Four ascending coverage bars. [level] 1..4 fills that many bars; 0 or -1 shows all dim (a thin
 * slash marks no service when [showNoService] is on). Sized by [Modifier] (about 4:3 wide:tall works).
 */
@Composable
fun SignalBars(
    level: Int,
    modifier: Modifier = Modifier,
    on: Color = Color.White,
    off: Color = Color.White.copy(alpha = 0.3f),
    showNoService: Boolean = true,
) {
    Canvas(modifier) {
        val n = 4
        val gap = size.width * 0.14f / (n - 1)
        val barW = (size.width - gap * (n - 1)) / n
        val radius = CornerRadius(barW * 0.3f, barW * 0.3f)
        for (i in 0 until n) {
            val h = size.height * (0.4f + 0.2f * i)  // 40%, 60%, 80%, 100%
            val x = i * (barW + gap)
            val y = size.height - h
            drawRoundRect(
                color = if (level >= 1 && i < level) on else off,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = radius,
            )
        }
        if (showNoService && level < 0) {
            // A thin diagonal slash for "no service".
            drawLine(on, Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = size.height * 0.08f)
        }
    }
}
