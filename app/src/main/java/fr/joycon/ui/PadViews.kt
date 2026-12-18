package fr.joycon.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

/** Bouton tactile : appuyé tant que le doigt reste dessus. */
@Composable
fun PadButton(
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    color: Color = Color(0xFF2C313A),
    pressedColor: Color = Color(0xFF5A6472),
    textColor: Color = Color.White,
    shape: Shape = CircleShape,
    fontSize: Int = 18,
    onPress: (Boolean) -> Unit,
) {
    var down by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(if (down) pressedColor else color)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    down = true
                    onPress(true)
                    try {
                        do {
                            val e = awaitPointerEvent()
                        } while (e.changes.any { it.pressed })
                    } finally {
                        down = false
                        onPress(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = textColor, fontSize = fontSize.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun WideButton(
    label: String,
    modifier: Modifier = Modifier,
    width: Dp = 90.dp,
    height: Dp = 40.dp,
    color: Color = Color(0xFF2C313A),
    onPress: (Boolean) -> Unit,
) {
    var down by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(width, height)
            .clip(RoundedCornerShape(10.dp))
            .background(if (down) Color(0xFF5A6472) else color)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    down = true
                    onPress(true)
                    try {
                        do {
                            val e = awaitPointerEvent()
                        } while (e.changes.any { it.pressed })
                    } finally {
                        down = false
                        onPress(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontWeight = FontWeight.Bold) }
}

/**
 * Stick tactile. [onMove] reçoit x, y dans -1..1 (y positif vers le haut).
 * Un appui bref sans mouvement peut servir de clic stick via [onClick] si le doigt
 * reste immobile : non utilisé ; le clic stick a son propre bouton.
 */
@Composable
fun StickPad(
    modifier: Modifier = Modifier,
    size: Dp = 150.dp,
    label: String = "",
    onMove: (Float, Float) -> Unit,
    onPress: (Boolean) -> Unit = {},
) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    var active by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    active = true
                    onPress(true)
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)
                    val radius = this.size.width / 2f * 0.62f
                    fun update(p: Offset) {
                        var dx = p.x - center.x
                        var dy = p.y - center.y
                        val dist = hypot(dx, dy)
                        if (dist > radius) { dx = dx * radius / dist; dy = dy * radius / dist }
                        knob = Offset(dx, dy)
                        var nx = dx / radius
                        var ny = -dy / radius
                        if (hypot(nx, ny) < 0.08f) { nx = 0f; ny = 0f }
                        onMove(nx, ny)
                    }
                    update(first.position)
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == first.id } ?: break
                            if (!c.pressed) break
                            update(c.position)
                            c.consume()
                        }
                    } finally {
                        knob = Offset.Zero
                        active = false
                        onMove(0f, 0f)
                        onPress(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            drawCircle(if (active) Color(0xFF3A414D) else Color(0xFF262B33), radius = this.size.minDimension / 2f, center = c)
            drawCircle(Color(0xFF15181D), radius = this.size.minDimension / 2f * 0.55f, center = c + knob)
            drawCircle(Color(0xFF6B7480), radius = this.size.minDimension / 2f * 0.55f, center = c + knob, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
        }
        if (label.isNotEmpty() && !active) Text(label, color = Color(0xFF9AA3AE), fontSize = 12.sp)
    }
}

/** Croix directionnelle à 4 zones. */
@Composable
fun DPad(
    size: Dp = 150.dp,
    onChange: (up: Boolean, down: Boolean, left: Boolean, right: Boolean) -> Unit,
) {
    var dirs by remember { mutableStateOf(booleanArrayOf(false, false, false, false)) }
    Box(
        Modifier
            .size(size)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    fun update(p: Offset) {
                        val dx = p.x - cx
                        val dy = p.y - cy
                        val dead = this.size.width * 0.12f
                        val d = if (hypot(dx, dy) < dead) booleanArrayOf(false, false, false, false)
                        else booleanArrayOf(
                            dy < 0 && -dy >= Math.abs(dx) * 0.5f,
                            dy > 0 && dy >= Math.abs(dx) * 0.5f,
                            dx < 0 && -dx >= Math.abs(dy) * 0.5f,
                            dx > 0 && dx >= Math.abs(dy) * 0.5f,
                        )
                        dirs = d
                        onChange(d[0], d[1], d[2], d[3])
                    }
                    // direction initiale
                    currentEvent.changes.firstOrNull()?.let { update(it.position) }
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull() ?: break
                            if (e.changes.none { it.pressed }) break
                            update(c.position)
                        }
                    } finally {
                        dirs = booleanArrayOf(false, false, false, false)
                        onChange(false, false, false, false)
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val arm = w / 3f
            val col = Color(0xFF2C313A)
            val on = Color(0xFF5A6472)
            val d = dirs
            drawRoundRect(col, topLeft = Offset(arm, 0f), size = androidx.compose.ui.geometry.Size(arm, w), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f))
            drawRoundRect(col, topLeft = Offset(0f, arm), size = androidx.compose.ui.geometry.Size(w, arm), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f))
            if (d[0]) drawRect(on, Offset(arm, 0f), androidx.compose.ui.geometry.Size(arm, arm))
            if (d[1]) drawRect(on, Offset(arm, 2 * arm), androidx.compose.ui.geometry.Size(arm, arm))
            if (d[2]) drawRect(on, Offset(0f, arm), androidx.compose.ui.geometry.Size(arm, arm))
            if (d[3]) drawRect(on, Offset(2 * arm, arm), androidx.compose.ui.geometry.Size(arm, arm))
        }
    }
}
