package com.schwii.divvyrune.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.schwii.divvyrune.board.TrayItem
import com.schwii.divvyrune.board.drawBuild
import com.schwii.divvyrune.board.lookPainter
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Move
import com.schwii.divvyrune.game.Game
import kotlin.math.max
import kotlin.math.min

/** Where the guide's finger can go off the board: each tray chip, the Rotate button, the Select tool (in the root). */
class GuideSpots {
    val chips = mutableStateMapOf<TrayItem, Rect>()
    var rotate by mutableStateOf<Rect?>(null)
    var select by mutableStateOf<Rect?>(null)
}

val LocalGuideSpots = staticCompositionLocalOf { GuideSpots() }

/** How long one gesture of a move lasts. */
private const val GESTURE_MS = 2200

/** One gesture of a move the finger shows: a tap at [pts]'s one point, or a drag along them. */
private class Gesture(val pts: List<Offset>, val drag: Boolean)

/**
 * A lesson demo's move, over the whole screen: what the move makes, drawn faintly where it goes, and a finger making
 * it (a chip dragged from the tray, a belt drawn, a tap on a piece then on Rotate, a box dragged after Select), over
 * and over. Touches pass straight through it. [board] is the board's bounds in the root.
 */
@Composable
fun LessonGuide(game: Game, board: Rect, spots: GuideSpots, animate: Boolean) {
    val lesson = game.lesson ?: return
    val k = game.demo ?: return
    val b = game.board
    b.frame; b.version   // follow the camera and the build
    if (game.sheet != null || board.isEmpty) return
    val step = lesson.steps.getOrNull(k) ?: return
    val m = step.move ?: return
    fun cell(c: Cell) = Offset(board.left + b.screenX(c.x), board.top + b.screenY(c.y))
    val gestures = when (m) {
        is Move.Place -> listOfNotNull(spots.chips[TrayItem(m.kind, ref = m.ref)]?.center?.let { Gesture(listOf(it, cell(m.to)), true) })
        is Move.Draw -> listOf(Gesture(m.path.map(::cell), true))
        is Move.Turn -> listOfNotNull(Gesture(listOf(cell(m.at)), false), spots.rotate?.center?.let { Gesture(listOf(it), false) })
        is Move.TurnGroup -> listOfNotNull(spots.select?.center?.let { Gesture(listOf(it), false) }, Gesture(listOf(cell(m.a), cell(m.b)), true),
            spots.rotate?.center?.let { Gesture(listOf(it), false) })
    }
    if (gestures.isEmpty()) return
    val loop = GESTURE_MS * gestures.size
    val phase = if (animate) {
        val t by rememberInfiniteTransition(label = "guide").animateFloat(0f, 1f, infiniteRepeatable(tween(loop, easing = LinearEasing), RepeatMode.Restart), label = "finger")
        t
    } else 0.55f / gestures.size
    val after = lesson.after(k)
    val ghost = after.filter { (c, t) -> b.tiles[c] != t }
    val lib = b.lib
    val ink = Ink; val gold = Src; val glow = Raise
    Canvas(Modifier.fillMaxSize()) {
        // what the move makes, faintly, where it goes
        if (ghost.isNotEmpty()) clipRect(board.left, board.top, board.right, board.bottom) {
            drawIntoCanvas { cv ->
                val nc = cv.nativeCanvas
                val x0 = ghost.keys.minOf { it.x }; val y0 = ghost.keys.minOf { it.y }
                val w = ghost.keys.maxOf { it.x } - x0 + 1; val h = ghost.keys.maxOf { it.y } - y0 + 1
                val size = max(w, h) * b.z
                val l = board.left + b.ox + x0 * b.z - (size - w * b.z) / 2
                val t = board.top + b.oy + y0 * b.z - (size - h * b.z) / 2
                val layer = nc.saveLayerAlpha(board.left, board.top, board.right, board.bottom, 110)
                drawBuild(nc, lookPainter(), ghost, lib, l, t, size)
                nc.restoreToCount(layer)
            }
        }
        // the gesture under way, and how far through it
        val at = phase * gestures.size
        val g = gestures[min(gestures.size - 1, at.toInt())]
        val p = at - at.toInt()
        val route = g.pts
        val drags = g.drag
        // the finger: down at the start, along the route, up at the end; a tap pulses in place
        val r = 15.dp.toPx()
        val press = if (drags) ((p - 0.05f) / 0.12f).coerceIn(0f, 1f) else 1f
        val move = if (drags) ((p - 0.17f) / 0.58f).coerceIn(0f, 1f) else 0f
        val fade = when { p < 0.05f -> p / 0.05f; p > 0.88f -> (1 - p) / 0.12f; else -> 1f }.coerceIn(0f, 1f)
        val (pos, done) = along(route, smooth(move))
        if (drags && route.size > 1) {
            // the trail it leaves, as a belt would follow it
            val path = Path().apply { moveTo(route[0].x, route[0].y); done.forEach { lineTo(it.x, it.y) }; lineTo(pos.x, pos.y) }
            drawPath(path, gold.copy(alpha = 0.7f * fade), style = Stroke(r * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val tap = if (!drags) ((p % 0.5f) / 0.5f) else 0f
        if (!drags) drawCircle(gold.copy(alpha = (1 - tap) * 0.8f * fade), r * (1 + 1.6f * tap), pos, style = Stroke(r * 0.18f))
        val down = if (drags) press * (1 - ((p - 0.78f) / 0.08f).coerceIn(0f, 1f)) else if (tap < 0.25f) 1f else 0f
        drawCircle(glow.copy(alpha = 0.75f * fade), r * (1.15f - 0.2f * down), pos)
        drawCircle(ink.copy(alpha = 0.85f * fade), r * (1.15f - 0.2f * down), pos, style = Stroke(r * 0.16f))
        if (down > 0f) drawCircle(gold.copy(alpha = 0.55f * fade * down), r * 0.55f, pos)
    }
}

/**
 * A lesson's demo card, over the top of the board: the screen's caption, ‹ and › to step through at the player's
 * pace, and Skip; the last screen (the demo built, running) offers the player's turn.
 */
@Composable
fun DemoCard(game: Game, modifier: Modifier = Modifier) {
    val lesson = game.lesson ?: return
    val k = game.demo ?: return
    val last = k >= lesson.steps.size
    val caption = lesson.steps.getOrNull(k)?.caption ?: "Now a build of your own."
    Column(
        modifier.padding(10.dp).fillMaxWidth().background(Raise, RoundedCornerShape(10.dp)).border(1.dp, Line, RoundedCornerShape(10.dp))
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
    ) {
        Text(caption, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DemoButton("‹", "Back", enabled = k > 0) { game.demoBack() }
            Text("${k + 1} / ${lesson.screens}", color = Dim, fontSize = 13.sp, style = BodyTnum, modifier = Modifier.padding(horizontal = 4.dp))
            DemoButton("›", "Next", enabled = !last) { game.demoNext() }
            Spacer(Modifier.weight(1f))
            DemoButton(if (last) "Your turn" else "Skip", if (last) "Your turn" else "Skip the demo", strong = last) { game.startPuzzle() }
        }
    }
}

@Composable
private fun DemoButton(text: String, label: String, enabled: Boolean = true, strong: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(8.dp)).alpha(if (enabled) 1f else 0.3f)
            .then(if (strong) Modifier.background(Out, RoundedCornerShape(8.dp)) else Modifier)
            .clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (strong) On else Ink, fontSize = if (text.length == 1) 24.sp else 15.sp, fontWeight = FontWeight.Bold)
    }
}

/** Eases in and out. */
private fun smooth(t: Float) = t * t * (3 - 2 * t)

/** The point [t] of the way along [route] (by length), and the corners already passed. */
private fun along(route: List<Offset>, t: Float): Pair<Offset, List<Offset>> {
    if (route.size == 1) return route[0] to emptyList()
    val lens = route.zipWithNext { a, b -> (b - a).getDistance() }
    var left = lens.sum() * t
    for (i in lens.indices) {
        if (left <= lens[i] || i == lens.lastIndex) {
            val f = if (lens[i] > 0f) min(1f, left / lens[i]) else 1f
            return route[i] + (route[i + 1] - route[i]) * f to route.subList(1, i + 1)
        }
        left -= lens[i]
    }
    return route.last() to route.subList(1, route.size - 1)
}
