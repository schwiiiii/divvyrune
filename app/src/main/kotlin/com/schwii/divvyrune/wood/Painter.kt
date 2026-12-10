package com.schwii.divvyrune.wood

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.withClip
import com.schwii.divvyrune.engine.DX
import com.schwii.divvyrune.engine.DY
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.NONE
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.opp
import com.schwii.divvyrune.wood.Palette.rgba
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Where a channel meets side [d] of the cell centred on (x, y): f = 0.475 is the block's edge, 0.5 the cell's. */
fun edge(x: Float, y: Float, z: Float, d: Int, f: Float = 0.475f) = floatArrayOf(x + DX[d] * z * f, y + DY[d] * z * f)

/**
 * Point [t] (0..1) along the route through a cell entering on side [a] and leaving on side [b] (NONE = the centre).
 * Turns are quadratic curves bending around the centre, so marbles never take a sharp corner.
 */
fun routePoint(x: Float, y: Float, z: Float, a: Int, b: Int, t: Float): FloatArray {
    val p0 = if (a == NONE) floatArrayOf(x, y) else edge(x, y, z, a, 0.5f)
    val p2 = if (b == NONE) floatArrayOf(x, y) else edge(x, y, z, b, 0.5f)
    if (a == NONE || b == NONE || a == opp(b)) return floatArrayOf(p0[0] + (p2[0] - p0[0]) * t, p0[1] + (p2[1] - p0[1]) * t)
    val u = 1 - t
    return floatArrayOf(u * u * p0[0] + 2 * u * t * x + t * t * p2[0], u * u * p0[1] + 2 * u * t * y + t * t * p2[1])
}

/**
 * A channel's route through a cell from side [a] to side [b], run on a little past both edges: drawn clipped to its
 * block, so a groove's light and shadow carry right through to the block's edge.
 */
private fun routePath(p: Path, x: Float, y: Float, z: Float, a: Int, b: Int) {
    val e0 = edge(x, y, z, a, 0.5f); val e1 = edge(x, y, z, b, 0.5f)
    val o0 = edge(x, y, z, a, 0.85f); val o1 = edge(x, y, z, b, 0.85f)
    p.moveTo(o0[0], o0[1]); p.lineTo(e0[0], e0[1])
    if (a == opp(b)) p.lineTo(e1[0], e1[1]) else p.quadTo(x, y, e1[0], e1[1])
    p.lineTo(o1[0], o1[1])
}

fun angleOf(d: Int) = atan2(DY[d].toFloat(), DX[d].toFloat())

/** Draws walnut and maple blocks, carved channels, cups and glass marbles; a port of the prototype's renderer. */
open class Painter(private val labelFace: Typeface = Fonts.label, private val labelVariation: String? = Fonts.labelVariation) {
    /** Screen pixels per dp, for lines drawn at a fixed width on screen. */
    var unit = 1f
    /** A still picture (the icon): every branch drawn alike, no grid. */
    var still = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; typeface = labelFace
        labelVariation?.let { fontVariationSettings = it }
    }
    private val rect = RectF()
    private val path = Path()
    private val matrix = Matrix()
    private val shaders = HashMap<Bitmap, BitmapShader>()

    /** Puts [sh] on the fill paint at full opacity: a paint keeps the last alpha set on it otherwise. */
    private fun shade(sh: Shader): Paint { fill.color = android.graphics.Color.BLACK; fill.shader = sh; return fill }

    private fun shaderOf(b: Bitmap) = shaders.getOrPut(b) { BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }

    /** The linen table, its grain anchored to the board so it pans and zooms with the blocks; plus faint pencil dots. */
    open fun table(c: Canvas, w: Float, h: Float, ox: Float, oy: Float, z: Float) {
        val sh = shaderOf(Woods.table)
        matrix.reset(); matrix.setTranslate(ox, oy); matrix.preScale(z / 34f, z / 34f)
        sh.setLocalMatrix(matrix)
        c.drawRect(0f, 0f, w, h, shade(sh)); fill.shader = null
        fill.color = rgba(255, 255, 255, 0.16); c.drawRect(0f, 0f, w, h, fill)
        fill.color = rgba(90, 70, 50, 0.16)
        val gx0 = Math.floor((-ox / z).toDouble()).toInt() - 1
        val gy0 = Math.floor((-oy / z).toDouble()).toInt() - 1
        var gx = gx0
        while (gx < gx0 + w / z + 2) {
            var gy = gy0
            while (gy < gy0 + h / z + 2) { c.drawRect(ox + gx * z - 1, oy + gy * z - 1, ox + gx * z + 1, oy + gy * z + 1, fill); gy++ }
            gx++
        }
    }

    open fun blockShadow(c: Canvas, x: Float, y: Float, z: Float) {
        val s = z
        fill.color = rgba(60, 38, 20, 0.10)
        rect.set(x - s / 2 + z * 0.01f, y - s / 2 + z * 0.06f, x - s / 2 + z * 0.01f + s + z * 0.05f, y - s / 2 + z * 0.06f + s + z * 0.04f)
        c.drawRect(rect, fill)
        fill.color = rgba(60, 38, 20, 0.16)
        rect.set(x - s / 2 + z * 0.025f, y - s / 2 + z * 0.045f, x + s / 2 + z * 0.025f, y + s / 2 + z * 0.045f)
        c.drawRect(rect, fill)
    }

    private fun blockBody(c: Canvas, x: Float, y: Float, z: Float, wood: Bitmap, seed: Int, stain: Int?) {
        val s = z; val x0 = x - s / 2; val y0 = y - s / 2; val r = 0f   // blocks fill their cells: neighbours share an edge
        val rr = rand(seed)
        c.save()
        path.reset(); rect.set(x0, y0, x0 + s, y0 + s); path.addRoundRect(rect, r, r, Path.Direction.CW); c.clipPath(path)
        val sh = shaderOf(wood)
        matrix.reset(); matrix.setTranslate(x, y); matrix.preScale(z / 60f, z / 60f)
        if (rr() >= 0.5) matrix.preRotate(90f)
        matrix.preTranslate((rr() * 384).toFloat(), (rr() * 384).toFloat())
        sh.setLocalMatrix(matrix)
        c.drawRect(rect, shade(sh)); fill.shader = null
        if (stain != null) { fill.color = stain; fill.alpha = (0.78 * 255).toInt(); c.drawRect(rect, fill) }
        shade(LinearGradient(x0, y0, x0 + s, y0 + s, intArrayOf(rgba(255, 255, 255, 0.28), rgba(255, 255, 255, 0.0), rgba(80, 50, 25, 0.16)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP))
        c.drawRect(rect, fill); fill.shader = null
        stroke.strokeWidth = max(1f, z * 0.025f); stroke.strokeCap = Paint.Cap.BUTT
        stroke.color = rgba(255, 255, 255, 0.45)
        c.drawLine(x0 + r, y0 + 1, x0 + s - r, y0 + 1, stroke); c.drawLine(x0 + 1, y0 + r, x0 + 1, y0 + s - r, stroke)
        stroke.color = rgba(80, 50, 25, 0.22)
        c.drawLine(x0 + r, y0 + s - 1, x0 + s - r, y0 + s - 1, stroke); c.drawLine(x0 + s - 1, y0 + r, x0 + s - 1, y0 + s - r, stroke)
        c.restore()
    }

    /** A routed channel: cut edge, recessed floor, shade under the upper wall, light on the lower lip. */
    /** A channel's width: the same on screen at every zoom and inside machines, but never wider than a block can hold. */
    private fun chan(z: Float) = minOf(12f * unit, z * 0.55f)

    private val atop = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)

    /**
     * A routed channel, a rounded groove lit from the top left: a faint rim, the top-left wall in the soft shadow the
     * rim casts, the floor and the bottom-right wall catching the light, every edge feathered. Walnut cuts darker
     * than maple.
     */
    private fun carve(c: Canvas, z: Float, p: Path, dark: Boolean) {
        val w = chan(z); val s = w * 0.24f
        stroke.strokeCap = Paint.Cap.BUTT; stroke.strokeJoin = Paint.Join.ROUND; stroke.pathEffect = null
        stroke.color = if (dark) rgba(30, 17, 8, 0.45) else rgba(110, 74, 42, 0.3); stroke.strokeWidth = w * 1.08f; c.drawPath(p, stroke)
        c.saveLayer(null, null)
        // the groove in shadow, then the light falling on all of it but the top-left wall
        stroke.color = if (dark) rgba(48, 29, 16, 1.0) else rgba(168, 126, 84, 1.0); stroke.strokeWidth = w; c.drawPath(p, stroke)
        stroke.xfermode = atop
        // the light's edges feathered, so the shadow fades softly into the floor
        stroke.maskFilter = android.graphics.BlurMaskFilter(s * 0.9f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        c.translate(s, s)
        stroke.color = if (dark) rgba(78, 51, 32, 1.0) else rgba(206, 168, 124, 1.0); c.drawPath(p, stroke)
        c.translate(s * 0.9f, s * 0.9f)
        stroke.color = if (dark) rgba(110, 78, 54, 1.0) else rgba(230, 202, 162, 1.0); stroke.strokeWidth = w * 0.55f; c.drawPath(p, stroke)
        c.translate(-s * 1.9f, -s * 1.9f)
        stroke.maskFilter = null
        stroke.xfermode = null
        c.restore()
    }

    private fun hollow(c: Canvas, x: Float, y: Float, r: Float, deep: Boolean) {
        shade(RadialGradient(x - r * 0.25f, y - r * 0.35f, r, intArrayOf(
            if (deep) rgba(30, 18, 10, 0.9) else rgba(70, 42, 20, 0.45),
            if (deep) rgba(50, 30, 16, 0.75) else rgba(110, 72, 40, 0.25),
            rgba(255, 248, 235, 0.3)), floatArrayOf(0.1f, 0.8f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(x, y, r, fill); fill.shader = null
    }

    open fun burnText(c: Canvas, s: String, x: Float, y: Float, size: Float, maxWidth: Float = Float.MAX_VALUE, light: Boolean = false) {
        text.textSize = size
        text.color = if (light) rgba(255, 240, 215, 0.7) else rgba(59, 38, 22, 0.75)
        val w = text.measureText(s)
        c.save()
        if (w > maxWidth) { c.translate(x, 0f); c.scale(maxWidth / w, 1f); c.translate(-x, 0f) }
        val fm = text.fontMetrics
        c.drawText(s, x, y - (fm.ascent + fm.descent) / 2, text)
        c.restore()
    }

    /**
     * One block. [ins] / [outs] are the sides its channels connect to; 
     * [label] is burned onto inputs and outputs ("IN", "A 1/2").
     */
    open fun tile(c: Canvas, x: Float, y: Float, z: Float, t: Tile, ins: List<Int>, outs: List<Int>, seed: Int, label: String? = null, labelScale: Float = 1f, slab: Boolean = false) {
        val mech = t.kind == Kind.SPLIT || t.kind == Kind.MERGE
        val stain = when (t.kind) { Kind.SRC -> Palette.stainSrc; Kind.OUT -> Palette.stainOut; else -> null }
        // on the board each piece is its own block; inside a machine its channels are carved into the machine's slab
        if (t.kind == Kind.BLOCK) { obstacle(c, x, y, z, seed, slab); return }
        if (!slab) blockBody(c, x, y, z, if (mech) Woods.walnut else Woods.maple, seed, stain)
        val p = Path()
        c.withClip(x - z / 2, y - z / 2, x + z / 2, y + z / 2) {   // channels run on past the edge, cut at the block
        when (t.kind) {
            Kind.BELT -> {
                routePath(p, x, y, z, t.from, t.out); carve(c, z, p, false)
            }
            Kind.SPLIT -> if (outs.isNotEmpty()) {
                outs.forEach { routePath(p, x, y, z, t.inSide, it) }; carve(c, z, p, !slab)
            } else stub(c, p, x, y, z, t.inSide, true)
            Kind.MERGE -> {
                if (ins.isNotEmpty()) { ins.forEach { routePath(p, x, y, z, it, t.out) }; carve(c, z, p, !slab) }
                else stub(c, p, x, y, z, t.out, false)
            }
            Kind.SRC -> {
                val e = edge(x, y, z, t.out, 0.85f); p.moveTo(x, y); p.lineTo(e[0], e[1]); carve(c, z, p, false)
                hollow(c, x, y, z * 0.27f, false)
                burnText(c, label ?: "IN", x, y - z * 0.33f, z * 0.15f * labelScale)
            }
            Kind.OUT -> {
                // an output cup: only drawn for the store icon; in the game, ways out are the build's sides
                val side = if (t.inSide != NONE) t.inSide else ins.firstOrNull() ?: NONE
                if (side != NONE) { val e = edge(x, y, z, side); p.moveTo(e[0], e[1]); p.lineTo(x, y); carve(c, z, p, false) }
                hollow(c, x, y, z * 0.23f, true)
                if (label != null) burnText(c, label, x, y - z * 0.35f, z * 0.14f * labelScale, z * 0.84f)
            }
            Kind.MACHINE, Kind.BLOCK -> Unit   // drawn by [machine] / [obstacle]
            Kind.BRIDGE -> {
                // the across lane is carved into the block; the other runs over it on a raised plank
                routePath(p, x, y, z, opp(t.out), t.out); carve(c, z, p, false)
                val vertical = t.inSide % 2 == 1
                val hw = z * 0.2f; val hl = z * 0.475f
                if (vertical) rect.set(x - hw, y - hl, x + hw, y + hl) else rect.set(x - hl, y - hw, x + hl, y + hw)
                fill.color = rgba(60, 38, 20, 0.28)
                rect.offset(z * 0.03f, z * 0.05f); c.drawRoundRect(rect, z * 0.05f, z * 0.05f, fill); rect.offset(-z * 0.03f, -z * 0.05f)
                shade(LinearGradient(rect.left, rect.top, rect.right, rect.bottom, 0xFFF3E4C4.toInt(), 0xFFDCC193.toInt(), Shader.TileMode.CLAMP))
                c.drawRoundRect(rect, z * 0.05f, z * 0.05f, fill); fill.shader = null
                val q = Path(); routePath(q, x, y, z, opp(t.inSide), t.inSide); carve(c, z * 0.8f, q, false)
            }
        }
        }
    }

    /**
     * A block: a walnut end-grain block with no channel, its growth rings showing, raised a little above the rest. Inside
     * a machine, a dark square on the slab.
     */
    private fun obstacle(c: Canvas, x: Float, y: Float, z: Float, seed: Int, slab: Boolean) {
        if (slab) { fill.color = rgba(84, 56, 36, 0.85); rect.set(x - z * 0.42f, y - z * 0.42f, x + z * 0.42f, y + z * 0.42f); c.drawRect(rect, fill); return }
        blockBody(c, x, y, z, Woods.walnut, seed, rgba(70, 44, 26, 1.0))
        val rr = rand(seed * 31 + 7)
        val cx = x + z * (rr().toFloat() - 0.5f) * 0.5f; val cy = y + z * (rr().toFloat() - 0.5f) * 0.5f
        c.withClip(x - z / 2, y - z / 2, x + z / 2, y + z / 2) {
            stroke.pathEffect = null; stroke.strokeWidth = max(1f, z * 0.018f)
            var r = z * (0.06f + 0.04f * rr().toFloat())
            var k = 0
            while (r < z * 1.1f) {
                stroke.color = if (k++ % 2 == 0) rgba(30, 17, 8, 0.32) else rgba(150, 110, 78, 0.22)
                c.drawCircle(cx, cy, r, stroke)
                r += z * (0.07f + 0.05f * rr().toFloat())
            }
            // a check (a split in the grain) from the pith outward
            stroke.color = rgba(24, 13, 6, 0.5); stroke.strokeWidth = max(1f, z * 0.025f)
            val a = rr() * 2 * Math.PI
            c.drawLine(cx, cy, cx + (Math.cos(a) * z * 0.38).toFloat(), cy + (Math.sin(a) * z * 0.38).toFloat(), stroke)
        }
    }

    /**
     * A machine's block: walnut, with a pale floor its build is drawn onto, filling the square at ([x], [y]) of side
     * [size] (top left). An [outdated] machine wears an amber dot: its level has a better build now.
     */
    open fun machineBlock(c: Canvas, x: Float, y: Float, size: Float, seed: Int, outdated: Boolean) {
        // one maple slab filling the cell, its build carved into it, a fine walnut edge marking it as a machine
        val cx = x + size / 2; val cy = y + size / 2
        blockBody(c, cx, cy, size, Woods.maple, seed, rgba(214, 190, 150, 1.0))
        rect.set(x, y, x + size, y + size)
        stroke.color = machineEdge; stroke.strokeWidth = minOf(1.6f * unit, size * 0.06f); stroke.pathEffect = null
        rect.inset(stroke.strokeWidth / 2, stroke.strokeWidth / 2); c.drawRect(rect, stroke)
        if (outdated) {
            fill.color = rgba(212, 162, 79, 1.0); c.drawCircle(cx + size * 0.38f, cy - size * 0.38f, size * 0.08f, fill)
            stroke.color = rgba(59, 38, 22, 0.7); stroke.strokeWidth = max(1f, size * 0.02f); c.drawCircle(cx + size * 0.38f, cy - size * 0.38f, size * 0.08f, stroke)
        }
    }

    /** A machine's border, and the flares where its sides become ports. */
    private val machineEdge = rgba(98, 66, 44, 1.0)

    /** A faint dot where grid lines meet, inside a machine: none in wood, where a machine is one plain slab. */
    open fun gridDot(c: Canvas, x: Float, y: Float) = Unit

    /** A machine's input or way out: a channel along the points [pts] (x, y pairs) from its cell's edge, at cell size [z]. */
    open fun connector(c: Canvas, pts: FloatArray, z: Float) {
        val q = Path(); q.moveTo(pts[0], pts[1]); var k = 2
        while (k < pts.size) { q.lineTo(pts[k], pts[k + 1]); k += 2 }
        carve(c, z, q, false)
    }

    /**
     * Where a splitter sends its next marble: [active] is that side, of its ways out [outs]. As in the wireframe
     * look, every other branch is dimmed, so the open path swaps as marbles pass; the input and the open branch stay
     * clear.
     */
    open fun turn(c: Canvas, x: Float, y: Float, z: Float, t: Tile, active: Int, angle: Float, outs: List<Int> = emptyList()) {
        if (still || active == NONE || t.inSide == NONE || outs.size < 2) return
        val w = chan(z)
        c.withClip(x - z / 2, y - z / 2, x + z / 2, y + z / 2) {
            c.saveLayer(x - z / 2, y - z / 2, x + z / 2, y + z / 2, null)
            stroke.strokeCap = Paint.Cap.BUTT; stroke.strokeJoin = Paint.Join.ROUND; stroke.pathEffect = null
            stroke.color = rgba(24, 14, 6, 0.62); stroke.strokeWidth = w * 1.12f
            val p = Path(); outs.filter { it != active }.forEach { routePath(p, x, y, z, t.inSide, it) }; c.drawPath(p, stroke)
            // keep the way the marble takes clear
            stroke.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            val q = Path(); routePath(q, x, y, z, t.inSide, active); stroke.strokeWidth = w * 1.14f; c.drawPath(q, stroke)
            stroke.xfermode = null
            c.restore()
        }
    }

    /**
     * Where a way out leaves the build: a dotted line from the piece at ([x0], [y0]) to the box's edge at ([x1], [y1]),
     * then a small green tag past the edge with [label] ("A 1/4", "rest").
     */
    open fun exitTag(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, tx: Float, ty: Float, z: Float, label: String, tone: ExitTone) {
        stroke.color = rgba(95, 62, 32, 0.4); stroke.strokeWidth = max(1.5f, z * 0.05f); stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeWidth = 1.2f * unit; stroke.color = rgba(95, 62, 32, 0.3)
        c.drawLine(x0, y0, x1, y1, stroke)
        text.textSize = z * 0.2f
        val w = max(z * 0.5f, text.measureText(label) + z * 0.2f); val h = z * 0.34f
        rect.set(tx - w / 2, ty - h / 2, tx + w / 2, ty + h / 2)
        fill.color = when (tone) { ExitTone.OK -> Palette.stainOut; ExitTone.REST -> Palette.stainDump; ExitTone.BAD -> Palette.stainBad; ExitTone.COUNT -> Palette.stainCount }
        c.drawRoundRect(rect, h / 2, h / 2, fill)
        burnText(c, label, tx, ty, z * 0.2f, w)
    }

    /** The box around the machine, where ports sit: a faint dashed frame. */
    open fun machineBox(c: Canvas, l: Float, t: Float, r: Float, b: Float, z: Float) {
        stroke.color = rgba(95, 62, 32, 0.28); stroke.strokeWidth = 1f * unit; stroke.strokeCap = Paint.Cap.BUTT
        stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(z * 0.16f, z * 0.1f), 0f)
        c.drawRect(l, t, r, b, stroke); stroke.pathEffect = null
    }

    /** An unconnected splitter or converger: a channel stub toward its marked side and a small hollow. */
    private fun stub(c: Canvas, p: Path, x: Float, y: Float, z: Float, side: Int, inward: Boolean) {
        val e = edge(x, y, z, side)
        if (inward) { p.moveTo(e[0], e[1]); p.lineTo(x, y) } else { p.moveTo(x, y); p.lineTo(e[0], e[1]) }
        carve(c, z, p, true)
        hollow(c, x, y, z * 0.2f, false)
    }

    /**
     * A ring spreading from a marble that just sounded, like a drop landing in water: [t] from 0 (just sounded) to 1
     * (gone); a second, fainter ring follows the first. [alpha] is how bright it starts.
     */
    open fun ripple(c: Canvas, x: Float, y: Float, z: Float, t: Float, color: Int, alpha: Float) =
        rings(c, x, y, chan(z) * 0.5f, chan(z) * 0.5f * 3.4f, t, color, alpha, max(1.2f * unit, chan(z) * 0.16f))

    /** Rings from radius [r0] out to [r1] over [t], [w] wide at first, thinning and fading as they go. */
    protected fun rings(c: Canvas, x: Float, y: Float, r0: Float, r1: Float, t: Float, color: Int, alpha: Float, w: Float) {
        for ((lag, bright) in listOf(0f to 1f, 0.28f to 0.5f)) {
            val u = ((t - lag) / (1 - lag)).coerceIn(0f, 1f)
            if (u <= 0f || u >= 1f) continue
            val e = 1 - (1 - u) * (1 - u) * (1 - u)   // fast, then slowing, as a ripple does
            stroke.color = color
            stroke.alpha = (alpha * bright * (1 - u) * (1 - u) * 255).toInt().coerceIn(0, 255)
            stroke.strokeWidth = w * (1 - 0.7f * u)
            c.drawCircle(x, y, r0 + (r1 - r0) * e, stroke)
        }
        stroke.alpha = 255
    }

    /** A soft flash of [color] where a sound just played: a disc of radius [r], fading with [alpha]. */
    open fun pulse(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float) {
        fill.shader = null
        fill.color = color
        fill.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        c.drawCircle(x, y, r, fill)
        fill.alpha = 255
    }

    /** A clear glass marble with its shadow, as wide as the channels of a cell [z] across; [alpha] fades it out. */
    /**
     * A glass marble; [grow] scales it (a pile drawn as one drop), [warm] tints it from sea glass to amber (0–1), and
     * a [hue] (degrees; negative: none) colours the glass instead.
     */
    open fun marble(c: Canvas, x: Float, y: Float, z: Float, alpha: Float = 1f, grow: Float = 1f, warm: Float = 0f, hue: Float = -1f) {
        val r = chan(z) * 0.5f * grow   // it fills the channel it rolls in
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        fill.color = rgba(50, 30, 15, 0.25); fill.alpha = (fill.alpha * alpha).toInt()
        rect.set(x + r * 0.25f - r * 0.95f, y + r * 0.45f - r * 0.55f, x + r * 0.25f + r * 0.95f, y + r * 0.45f + r * 0.55f); c.drawOval(rect, fill)
        fun mix(p: Int, q: Int) = (p + (q - p) * warm).toInt()
        val stops = if (hue >= 0f) intArrayOf(rgba(255, 255, 255, 0.95), hsv(hue, 0.5f, 0.95f, 0.85f), hsv(hue, 0.75f, 0.55f, 0.92f))
            else intArrayOf(rgba(255, 255, mix(255, 235), 0.95), rgba(mix(190, 245), mix(225, 190), mix(222, 110), 0.8), rgba(mix(80, 175), mix(140, 90), mix(140, 30), 0.9))
        shade(RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.35f, stops, floatArrayOf(0.04f, 0.25f, 0.75f), Shader.TileMode.CLAMP))
        fill.alpha = a
        c.drawCircle(x, y, r, fill); fill.shader = null; fill.alpha = 255
    }

    /** A marble's colour for its trail: its [hue], or the glass's own tint. */
    open fun marbleColor(hue: Float): Int = if (hue >= 0f) hsv(hue, 0.6f, 0.8f, 1f) else rgba(110, 175, 175, 1.0)

    /** A piece of a marble's fading trail, from ([x0], [y0]) to ([x1], [y1]): [color] at [alpha], [w] of the marble's width. */
    open fun trail(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, z: Float, color: Int, alpha: Float, w: Float) {
        stroke.color = color
        stroke.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        stroke.strokeWidth = chan(z) * 0.7f * w
        stroke.strokeCap = Paint.Cap.BUTT
        c.drawLine(x0, y0, x1, y1, stroke)
        stroke.alpha = 255
    }

    /** A lit path ([p], screen pixels) along the channels: [color] at [alpha], a little narrower than a channel. */
    open fun glowPath(c: Canvas, p: android.graphics.Path, z: Float, color: Int, alpha: Float) {
        stroke.color = color
        stroke.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        stroke.strokeWidth = chan(z) * 0.7f
        stroke.strokeCap = Paint.Cap.ROUND
        val join = stroke.strokeJoin
        stroke.strokeJoin = Paint.Join.ROUND
        c.drawPath(p, stroke)
        stroke.strokeJoin = join; stroke.strokeCap = Paint.Cap.BUTT; stroke.alpha = 255
    }

    protected fun hsv(h: Float, s: Float, v: Float, a: Float): Int =
        android.graphics.Color.HSVToColor((a * 255).toInt().coerceIn(0, 255), floatArrayOf(((h % 360f) + 360f) % 360f, s, v))

    /** The belt being drawn: a soft stroke through cell centres, [color] red when it can't be placed. */
    open fun previewPath(c: Canvas, pts: List<Float>, width: Float, color: Int) {
        path.reset(); path.moveTo(pts[0], pts[1])
        for (k in 2 until pts.size step 2) path.lineTo(pts[k], pts[k + 1])
        stroke.color = color; stroke.alpha = (0.55 * 255).toInt(); stroke.strokeWidth = width
        stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeJoin = Paint.Join.ROUND
        c.drawPath(path, stroke); stroke.alpha = 255
    }

    /** The Select-mode box: a faint fill with a dashed edge. */
    open fun box(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int) {
        fill.color = color; fill.alpha = (0.06 * 255).toInt(); c.drawRect(l, t, r, b, fill); fill.alpha = 255
        stroke.color = color; stroke.strokeWidth = 3f; stroke.strokeCap = Paint.Cap.BUTT
        stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(12f, 8f), 0f)
        c.drawRect(l, t, r, b, stroke); stroke.pathEffect = null
    }

    /** A selection or placement outline around one cell. */
    open fun outline(c: Canvas, x: Float, y: Float, z: Float, color: Int, width: Float, dashed: Boolean = false) {
        stroke.color = color; stroke.strokeWidth = width; stroke.strokeCap = Paint.Cap.BUTT
        stroke.pathEffect = if (dashed) android.graphics.DashPathEffect(floatArrayOf(z * 0.12f, z * 0.08f), 0f) else null
        rect.set(x - z * 0.5f + 1, y - z * 0.5f + 1, x + z * 0.5f - 1, y + z * 0.5f - 1)
        c.drawRoundRect(rect, z * 0.14f, z * 0.14f, stroke)
        stroke.pathEffect = null
    }
}

/** How a way out's tag reads: it meets its output, it carries the rest, or it's not right yet. */
/** A way out's tag: right, carrying the rest, wrong, or still counting. */
enum class ExitTone { OK, REST, BAD, COUNT }
