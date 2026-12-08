package com.schwii.divvyrune.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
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

/** Where the guide's finger can go off the board: each tray chip, the Rotate button, the Check button (in the root). */
class GuideSpots {
    val chips = mutableStateMapOf<TrayItem, Rect>()
    var rotate by mutableStateOf<Rect?>(null)
    var check by mutableStateOf<Rect?>(null)
}

val LocalGuideSpots = staticCompositionLocalOf { GuideSpots() }

/** How long one showing of a move lasts, start to start. */
private const val LOOP_MS = 2600

/**
 * The lesson's guide, over the whole screen: what the next move makes, drawn faintly where it goes, and a finger
 * showing the move (a chip dragged from the tray, a belt drawn, a tap on a piece then on Rotate). Once the build is
 * done it waits for the shares to lock, then taps Stats. Touches pass straight through it. [board] is the board's bounds in the root.
 */
@Composable
fun LessonGuide(game: Game, board: Rect, spots: GuideSpots, animate: Boolean) {
    val lesson = game.lesson ?: return
    val b = game.board
    b.frame; b.version   // follow the camera and the build
    if (game.sheet != null || board.isEmpty) return
    val phase = if (animate) {
        val t by rememberInfiniteTransition(label = "guide").animateFloat(0f, 1f, infiniteRepeatable(tween(LOOP_MS, easing = LinearEasing), RepeatMode.Restart), label = "finger")
        t
    } else 0.55f
    val at = lesson.offset(b.tiles)
    val step = lesson.next(b.tiles, at)
    fun cell(c: Cell) = Offset(board.left + b.screenX(c.x + at.x), board.top + b.screenY(c.y + at.y))
    val sel = game.editor.selection
    // the finger's route, and whether it drags (else it taps the last point)
    val (route, drags) = when (val m = step?.move) {
        is Move.Place -> listOfNotNull(spots.chips[TrayItem(m.kind, m.id)]?.center, cell(m.to)) to true
        is Move.Draw -> m.path.map(::cell) to true
        is Move.Turn -> {
            val c = Cell(m.at.x + at.x, m.at.y + at.y)
            listOfNotNull(if (sel == setOf(c)) spots.rotate?.center else cell(m.at)) to false
        }
        null -> listOfNotNull(spots.check?.center?.takeIf { b.exitsRight }) to false   // built: once it locks right, Stats
    }
    if (route.isEmpty()) return
    val ghost = step?.tiles?.filter { (c, t) -> b.tiles[Cell(c.x + at.x, c.y + at.y)] != t }?.mapKeys { (c, _) -> Cell(c.x + at.x, c.y + at.y) }
    val lib = b.lib
    val ink = Ink; val gold = Src; val glow = Raise
    Canvas(Modifier.fillMaxSize()) {
        // what the move makes, faintly, where it goes
        if (!ghost.isNullOrEmpty()) clipRect(board.left, board.top, board.right, board.bottom) {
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
        // the finger: down at the start, along the route, up at the end; a tap pulses in place
        val r = 15.dp.toPx()
        val press = if (drags) ((phase - 0.05f) / 0.12f).coerceIn(0f, 1f) else 1f
        val move = if (drags) ((phase - 0.17f) / 0.58f).coerceIn(0f, 1f) else 0f
        val fade = when { phase < 0.05f -> phase / 0.05f; phase > 0.88f -> (1 - phase) / 0.12f; else -> 1f }.coerceIn(0f, 1f)
        val (pos, done) = along(route, smooth(move))
        if (drags && route.size > 1) {
            // the trail it leaves, as a belt would follow it
            val p = Path().apply { moveTo(route[0].x, route[0].y); done.forEach { lineTo(it.x, it.y) }; lineTo(pos.x, pos.y) }
            drawPath(p, gold.copy(alpha = 0.7f * fade), style = Stroke(r * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val tap = if (!drags) ((phase % 0.5f) / 0.5f) else 0f
        if (!drags) drawCircle(gold.copy(alpha = (1 - tap) * 0.8f * fade), r * (1 + 1.6f * tap), pos, style = Stroke(r * 0.18f))
        val down = if (drags) press * (1 - ((phase - 0.78f) / 0.08f).coerceIn(0f, 1f)) else if (tap < 0.25f) 1f else 0f
        drawCircle(glow.copy(alpha = 0.75f * fade), r * (1.15f - 0.2f * down), pos)
        drawCircle(ink.copy(alpha = 0.85f * fade), r * (1.15f - 0.2f * down), pos, style = Stroke(r * 0.16f))
        if (down > 0f) drawCircle(gold.copy(alpha = 0.55f * fade * down), r * 0.55f, pos)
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
