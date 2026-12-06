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
