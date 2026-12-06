package au.motonav.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
fun PauseGlyph(color: Color, size: Dp = 22.dp) = Canvas(Modifier.size(size).semantics { contentDescription = "Pause" }) {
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

/** Eye (shown) or eye with a slash (hidden), for show/hide toggles. */
@Composable
fun EyeGlyph(visible: Boolean, color: Color, size: Dp = 24.dp) = Canvas(
    Modifier.size(size).semantics { contentDescription = if (visible) "Shown on map. Tap to hide" else "Hidden. Tap to show on map" }
) {
    val w = this.size.width
    val stroke = w * 0.09f
    val c = if (visible) color else color.copy(alpha = 0.45f)
    val outline = Path().apply {
        moveTo(w * 0.06f, w / 2)
        quadraticTo(w / 2, w * 0.05f, w * 0.94f, w / 2)
        quadraticTo(w / 2, w * 0.95f, w * 0.06f, w / 2)
        close()
    }
    drawPath(outline, c, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
    drawCircle(c, radius = w * 0.14f, center = Offset(w / 2, w / 2))
    if (!visible) drawLine(color, Offset(w * 0.15f, w * 0.85f), Offset(w * 0.85f, w * 0.15f), stroke * 1.2f, StrokeCap.Round)
}

/** Ruler, for the measure tool. */
@Composable
fun RulerGlyph(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size).semantics { contentDescription = "Measure distance" }) {
    val w = this.size.width
    val stroke = w * 0.08f
    rotate(-45f) {
        drawRect(color, topLeft = Offset(w * 0.08f, w * 0.34f), size = androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.32f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        for (i in 1..4) {
            val x = w * 0.08f + w * 0.84f * i / 5
            drawLine(color, Offset(x, w * 0.34f), Offset(x, w * (if (i % 2 == 0) 0.52f else 0.46f)), stroke * 0.8f)
        }
    }
}

/** Folded paper map, for the Map view button (free look, north up). */
@Composable
fun MapGlyph(color: Color, size: Dp = 26.dp) = Canvas(Modifier.size(size).semantics { contentDescription = "Map view" }) {
    val w = this.size.width
    val stroke = w * 0.08f
    val top = w * 0.18f
    val bot = w * 0.82f
    val x = listOf(w * 0.08f, w * 0.36f, w * 0.64f, w * 0.92f)
    // Three panels, zig-zagging like a folded map.
    val outline = Path().apply {
        moveTo(x[0], top + w * 0.06f); lineTo(x[1], top); lineTo(x[2], top + w * 0.06f); lineTo(x[3], top)
        lineTo(x[3], bot - w * 0.06f); lineTo(x[2], bot); lineTo(x[1], bot - w * 0.06f); lineTo(x[0], bot); close()
    }
    drawPath(outline, color, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawLine(color, Offset(x[1], top), Offset(x[1], bot - w * 0.06f), stroke)
    drawLine(color, Offset(x[2], top + w * 0.06f), Offset(x[2], bot), stroke)
}

/** Navigation arrowhead, for the turn-by-turn (Nav) view button. */
@Composable
fun NavArrowGlyph(color: Color, size: Dp = 26.dp) = Canvas(Modifier.size(size).semantics { contentDescription = "Turn-by-turn view" }) {
    val w = this.size.width
    val arrow = Path().apply {
        moveTo(w * 0.5f, w * 0.06f)
        lineTo(w * 0.88f, w * 0.92f)
        lineTo(w * 0.5f, w * 0.72f)
        lineTo(w * 0.12f, w * 0.92f)
        close()
    }
    drawPath(arrow, color)
}

/** Small chevron, up or down, for the show / hide dash strip tab. */
@Composable
fun ChevronGlyph(color: Color, up: Boolean, size: Dp = 20.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val stroke = w * 0.14f
    val (yEdge, yTip) = if (up) w * 0.68f to w * 0.32f else w * 0.32f to w * 0.68f
    drawLine(color, Offset(w * 0.18f, yEdge), Offset(w * 0.5f, yTip), stroke, StrokeCap.Round)
    drawLine(color, Offset(w * 0.5f, yTip), Offset(w * 0.82f, yEdge), stroke, StrokeCap.Round)
}
