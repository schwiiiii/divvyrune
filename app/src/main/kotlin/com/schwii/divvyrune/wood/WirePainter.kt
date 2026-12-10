package com.schwii.divvyrune.wood

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.NONE
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.opp
import com.schwii.divvyrune.wood.Palette.rgba
import kotlin.math.max

/**
 * The wireframe look, as plain as it gets: white lines on a dark ground, following the same curves as the wood
 * channels, all one width on screen at every zoom, and marbles as small balls. A splitter's branches are dim but for the one its next marble takes (drawn by [turn]), so the
 * bright branch swaps as marbles pass; a converger's inputs likewise.
 */
class WirePainter : Painter() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.label; Fonts.labelVariation?.let { fontVariationSettings = it } }
    private val rect = RectF()

    private val ground = rgba(20, 22, 26, 1.0)
    private val white = rgba(237, 239, 242, 1.0)
    private val faint = rgba(237, 239, 242, 0.22)
    private val amber = rgba(242, 193, 78, 1.0)
    private val green = rgba(123, 211, 137, 1.0)
    private val grey = rgba(154, 160, 168, 1.0)

    /** Every line is the same width on screen, whatever the zoom and however deep inside machines. */
    @Suppress("UNUSED_PARAMETER")
    private fun width(z: Float) = 2.2f * unit

    private fun stroke(c: Canvas, p: Path, z: Float, color: Int, w: Float = width(z)) {
        line.color = color; line.strokeWidth = w; line.pathEffect = null
        c.drawPath(p, line)
    }

    private fun route(p: Path, x: Float, y: Float, z: Float, a: Int, b: Int) {
        val e0 = edge(x, y, z, a, 0.5f); val e1 = edge(x, y, z, b, 0.5f)
        p.moveTo(e0[0], e0[1])
        if (a == opp(b)) p.lineTo(e1[0], e1[1]) else p.quadTo(x, y, e1[0], e1[1])
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, maxWidth: Float = Float.MAX_VALUE) {
        text.textSize = size; text.color = color
        val w = text.measureText(s)
        c.withSave {
            if (w > maxWidth) { translate(x, 0f); scale(maxWidth / w, 1f); translate(-x, 0f) }
            val fm = text.fontMetrics
            drawText(s, x, y - (fm.ascent + fm.descent) / 2, text)
        }
    }

    override fun table(c: Canvas, w: Float, h: Float, ox: Float, oy: Float, z: Float) {
        fill.color = ground; c.drawRect(0f, 0f, w, h, fill)
        if (still) return
        // faint dots where grid lines meet, so the cells show
        var gx = Math.floor((-ox / z).toDouble()).toInt()
        while (ox + gx * z <= w) {
            var gy = Math.floor((-oy / z).toDouble()).toInt()
            while (oy + gy * z <= h) { gridDot(c, ox + gx * z, oy + gy * z); gy++ }
            gx++
        }
    }

    override fun gridDot(c: Canvas, x: Float, y: Float) {
        fill.color = rgba(237, 239, 242, 0.16); c.drawCircle(x, y, 1.1f * unit, fill)
    }

    override fun blockShadow(c: Canvas, x: Float, y: Float, z: Float) = Unit

    override fun burnText(c: Canvas, s: String, x: Float, y: Float, size: Float, maxWidth: Float, light: Boolean) =
        label(c, s, x, y, size, white, maxWidth)

    override fun tile(c: Canvas, x: Float, y: Float, z: Float, t: Tile, ins: List<Int>, outs: List<Int>, seed: Int, label: String?, labelScale: Float, slab: Boolean) {
        val col = white
        val p = Path()
        when (t.kind) {
            Kind.BELT -> { route(p, x, y, z, t.from, t.out); stroke(c, p, z, col) }
            Kind.SPLIT -> {
                // every branch dim (the next one is lit by [turn]); with none, a stub where marbles come in
                if (outs.isEmpty()) { val e = edge(x, y, z, t.inSide, 0.5f); p.moveTo(e[0], e[1]); p.lineTo(x, y); stroke(c, p, z, col) }
                for (o in outs) { val q = Path(); route(q, x, y, z, t.inSide, o); stroke(c, q, z, if (still) col else faint) }
            }
            Kind.MERGE -> {
                if (ins.isEmpty()) { val e = edge(x, y, z, t.out, 0.5f); p.moveTo(x, y); p.lineTo(e[0], e[1]); stroke(c, p, z, col) }
                for (i in ins) { val q = Path(); route(q, x, y, z, i, t.out); stroke(c, q, z, col) }   // a converger takes whatever comes: every input lit
            }
            Kind.SRC -> {
                val e = edge(x, y, z, t.out, 0.5f); p.moveTo(x, y); p.lineTo(e[0], e[1]); stroke(c, p, z, amber)
                line.color = amber; line.strokeWidth = width(z); c.drawCircle(x, y, z * 0.18f, line)
                label(c, label ?: "IN", x, y - z * 0.33f, z * 0.15f * labelScale, amber, z * 0.95f)
            }
            Kind.BRIDGE -> {
                route(p, x, y, z, opp(t.out), t.out); stroke(c, p, z, col)
                val q = Path(); route(q, x, y, z, opp(t.inSide), t.inSide)
                // a gap where the other line passes over, cut square at the cell's edges so it never eats the neighbours' lines
                line.strokeCap = Paint.Cap.BUTT; stroke(c, q, z, ground, width(z) * 3.2f); line.strokeCap = Paint.Cap.ROUND
                stroke(c, q, z, col)
            }
            Kind.OUT -> {
                val side = if (t.inSide != NONE) t.inSide else ins.firstOrNull() ?: NONE
                if (side != NONE) { val e = edge(x, y, z, side, 0.5f); p.moveTo(e[0], e[1]); p.lineTo(x, y); stroke(c, p, z, green) }
                line.color = green; line.strokeWidth = width(z); c.drawCircle(x, y, z * 0.18f, line)
                if (label != null) label(c, label, x, y - z * 0.35f, z * 0.14f * labelScale, green, z * 0.95f)
            }
            Kind.MACHINE -> Unit
            Kind.BLOCK -> {
                // a hatched square: something lines go round
                val h = z * 0.36f
                c.save(); c.clipRect(x - h, y - h, x + h, y + h)
                line.color = grey; line.strokeWidth = width(z) * 0.6f
                var d = -2 * h
                while (d <= 2 * h) { c.drawLine(x + d - h, y + h, x + d + h, y - h, line); d += h / 2.5f }
                c.restore()
                line.strokeWidth = width(z); rect.set(x - h, y - h, x + h, y + h); c.drawRect(rect, line)
            }
        }
    }

    override fun turn(c: Canvas, x: Float, y: Float, z: Float, t: Tile, active: Int, angle: Float, outs: List<Int>) {
        if (active == NONE) return
        val p = Path()
        if (t.kind == Kind.SPLIT) { route(p, x, y, z, t.inSide, active); stroke(c, p, z, white) }
    }

    override fun machineBlock(c: Canvas, x: Float, y: Float, size: Float, seed: Int, outdated: Boolean) {
        // the border on the cell's edge
        rect.set(x, y, x + size, y + size)
        fill.color = rgba(28, 31, 36, 1.0); c.drawRect(rect, fill)
        line.color = grey; line.strokeWidth = 1.4f * unit; line.pathEffect = null; line.strokeCap = Paint.Cap.BUTT
        rect.inset(line.strokeWidth / 2, line.strokeWidth / 2); c.drawRect(rect, line); line.strokeCap = Paint.Cap.ROUND
        if (outdated) { fill.color = amber; c.drawCircle(x + size * 0.88f, y + size * 0.12f, size * 0.07f, fill) }
    }

    override fun connector(c: Canvas, pts: FloatArray, z: Float) {
        val p = Path(); p.moveTo(pts[0], pts[1]); var k = 2
        while (k < pts.size) { p.lineTo(pts[k], pts[k + 1]); k += 2 }
        stroke(c, p, z, white)
    }

    override fun exitTag(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, tx: Float, ty: Float, z: Float, label: String, tone: ExitTone) {
        line.color = faint; line.strokeWidth = width(z); line.pathEffect = null
        c.drawLine(x0, y0, x1, y1, line)
        text.textSize = z * 0.2f
        val w = max(z * 0.5f, text.measureText(label) + z * 0.2f); val h = z * 0.34f
        rect.set(tx - w / 2, ty - h / 2, tx + w / 2, ty + h / 2)
        val col = when (tone) { ExitTone.OK -> green; ExitTone.REST -> grey; ExitTone.BAD -> Palette.bad; ExitTone.COUNT -> Palette.dim }
        line.color = col; line.strokeWidth = max(1f, z * 0.03f)
        c.drawRoundRect(rect, h / 2, h / 2, line)
        label(c, label, tx, ty, z * 0.2f, col, w)
    }

    override fun machineBox(c: Canvas, l: Float, t: Float, r: Float, b: Float, z: Float) {
        line.color = rgba(154, 160, 168, 0.35); line.strokeWidth = 1f * unit
        line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(z * 0.12f, z * 0.1f), 0f)
        c.drawRect(l, t, r, b, line); line.pathEffect = null
    }

    override fun ripple(c: Canvas, x: Float, y: Float, z: Float, t: Float, color: Int, alpha: Float) =
        rings(c, x, y, 3.4f * unit, 3.4f * unit * 4.5f, t, color, alpha, 1.4f * unit)

    override fun marble(c: Canvas, x: Float, y: Float, z: Float, alpha: Float, grow: Float, warm: Float, hue: Float) {
        fun mix(p: Int, q: Int) = (p + (q - p) * warm).toInt()
        fill.color = if (hue >= 0f) hsv(hue, 0.45f, 1f, alpha) else rgba(mix(191, 255), mix(233, 200), mix(255, 120), alpha.toDouble())
        c.drawCircle(x, y, 3.4f * unit * grow, fill)   // the same size on screen at every zoom, like the lines
    }

    override fun marbleColor(hue: Float): Int = if (hue >= 0f) hsv(hue, 0.45f, 1f, 1f) else rgba(191, 233, 255, 1.0)

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }

    override fun glowPath(c: Canvas, p: android.graphics.Path, z: Float, color: Int, alpha: Float) {
        trailPaint.color = color
        trailPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        trailPaint.strokeWidth = 3.4f * unit * 1.4f
        trailPaint.strokeCap = Paint.Cap.ROUND; trailPaint.strokeJoin = Paint.Join.ROUND
        c.drawPath(p, trailPaint)
        trailPaint.strokeCap = Paint.Cap.BUTT; trailPaint.strokeJoin = Paint.Join.MITER
    }

    override fun trail(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, z: Float, color: Int, alpha: Float, w: Float) {
        trailPaint.color = color
        trailPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        trailPaint.strokeWidth = 3.4f * unit * 1.4f * w
        c.drawLine(x0, y0, x1, y1, trailPaint)
    }
}
