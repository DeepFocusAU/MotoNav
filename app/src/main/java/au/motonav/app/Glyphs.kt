package au.motonav.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Drawn icons for the few shapes material-icons-core lacks, so they look the same on every font and zoom. */

@Composable
fun PlusGlyph(color: Color, size: Dp = 22.dp, minus: Boolean = false) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val stroke = w * 0.14f
    drawLine(color, Offset(w * 0.15f, w / 2), Offset(w * 0.85f, w / 2), stroke, StrokeCap.Round)
    if (!minus) drawLine(color, Offset(w / 2, w * 0.15f), Offset(w / 2, w * 0.85f), stroke, StrokeCap.Round)
}

@Composable
fun PauseGlyph(color: Color, size: Dp = 22.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val stroke = w * 0.22f
    drawLine(color, Offset(w * 0.32f, w * 0.18f), Offset(w * 0.32f, w * 0.82f), stroke, StrokeCap.Round)
    drawLine(color, Offset(w * 0.68f, w * 0.18f), Offset(w * 0.68f, w * 0.82f), stroke, StrokeCap.Round)
}

/** Compass needle: red half points north. [bearing] is the map bearing in degrees. */
@Composable
fun CompassNeedle(bearing: Float, size: Dp = 34.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val c = w / 2
    rotate(-bearing) {
        val north = Path().apply { moveTo(c, w * 0.04f); lineTo(c + w * 0.17f, c); lineTo(c - w * 0.17f, c); close() }
        val south = Path().apply { moveTo(c, w * 0.96f); lineTo(c + w * 0.17f, c); lineTo(c - w * 0.17f, c); close() }
        drawPath(north, Color(0xFFD32F2F))
        drawPath(south, Color(0xFF9E9E9E))
        drawCircle(Color.White, radius = w * 0.06f, center = Offset(c, c))
    }
}

/** Turn arrow for a Valhalla manoeuvre type: an arrow rotated to the turn, or a U shape for U-turns. */
@Composable
fun TurnArrow(type: Int, color: Color, size: Dp = 44.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val angle = when (type) {
        9, 18, 20, 23, 37 -> 45f     // slight right, ramp/exit/stay right, merge right
        10 -> 90f                     // right
        11 -> 135f                    // sharp right
        14 -> -135f                   // sharp left
        15 -> -90f                    // left
        16, 19, 21, 24, 38 -> -45f   // slight left, ramp/exit/stay left, merge left
        else -> 0f
    }
    val stroke = w * 0.13f
    if (type == 12 || type == 13) {
        // U-turn: up, over, down.
        val l = w * 0.3f; val r = w * 0.7f
        val dir = if (type == 12) 1f else -1f
        val (a, b) = if (dir > 0) l to r else r to l
        drawLine(color, Offset(a, w * 0.85f), Offset(a, w * 0.35f), stroke, StrokeCap.Round)
        drawArc(color, 180f, 180f * dir, false, Offset(l, w * 0.15f), androidx.compose.ui.geometry.Size(r - l, w * 0.4f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round))
        drawLine(color, Offset(b, w * 0.35f), Offset(b, w * 0.6f), stroke, StrokeCap.Round)
        val head = Path().apply { moveTo(b - w * 0.14f, w * 0.55f); lineTo(b + w * 0.14f, w * 0.55f); lineTo(b, w * 0.78f); close() }
        drawPath(head, color)
        return@Canvas
    }
    rotate(angle) {
        drawLine(color, Offset(w / 2, w * 0.9f), Offset(w / 2, w * 0.3f), stroke, StrokeCap.Round)
        val head = Path().apply { moveTo(w / 2, w * 0.08f); lineTo(w * 0.78f, w * 0.4f); lineTo(w * 0.22f, w * 0.4f); close() }
        drawPath(head, color)
    }
}
