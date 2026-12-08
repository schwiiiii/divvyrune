package com.schwii.divvyrune.board

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.schwii.divvyrune.sound.Visual
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The bursts a sound sets off (see [Visual]): a glow, a shockwave ring, glass shards, paint splatter, electric sparks.
 * Each starts where its marble was, flying the way it was going (all round when it wasn't moving), in board cells, so
 * it stays put as the camera moves.
 */
class Effects {
    private class Fx(
        val kind: Visual, val start: Float, val x: Float, val y: Float, val vx: Float, val vy: Float, val dir: Float, val aimed: Boolean,
        val color: Int, val size: Float, val gain: Float, val seed: Int,
    ) {
        /** How hard it's thrown: faster marbles throw their bursts harder. */
        val throwBy = 1f + 0.35f * min(4f, hypot(vx, vy))
    }

    private val live = ArrayList<Fx>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    val active get() = live.isNotEmpty()
    /** How many bursts are flying. */
    val count get() = live.size

    /**
     * Starts burst [kind] at ([x], [y]) (board cells) at [now] (ms), from a marble moving at [vx], [vy] (cells a
     * second; zero: all round, staying put), in [color], [size] times its usual size, as loud as [gain]. Its pieces
     * fly mostly the marble's way and carry on with its momentum, slowing as they go.
     */
    fun start(kind: Visual, now: Float, x: Float, y: Float, vx: Float, vy: Float, color: Int, size: Float, gain: Float, seed: Int) {
        val aimed = hypot(vx, vy) > 1e-3f
        live += Fx(kind, now, x, y, vx, vy, if (aimed) atan2(vy, vx) else 0f, aimed, color, size, gain, seed)
        if (live.size > 400) live.removeAt(0)
    }

    fun clear() = live.clear()

    /**
     * Draws every live burst at [now] (ms) for a board whose cell (0, 0) has its corner at ([ox], [oy]), cells [z] px.
     * With [shadow] (light wood), each piece casts a soft dark shadow first, so pale colours still show.
     */
    fun draw(c: Canvas, now: Float, ox: Float, oy: Float, z: Float, unit: Float, shadow: Boolean = false) {
        live.removeAll { now - it.start > life(it.kind) }
        for (f in live) for (pass in if (shadow && f.kind != Visual.GLOW) 0..1 else 1..1) {
            val age = now - f.start
            if (age < 0f) continue
            val u = age / life(f.kind)
            val drop = if (pass == 0) z * 0.018f else 0f
            // the marble's momentum, carried on and dying away
            val carry = CARRY_S * (1 - exp(-age / 1000f / CARRY_S)) * z
            val x = ox + f.x * z + drop + f.vx * carry; val y = oy + f.y * z + drop + f.vy * carry
            val loud = (0.55f + f.gain * 3f).coerceIn(0.4f, 1f) * if (pass == 0) 0.4f else 1f
            val color = if (pass == 0) android.graphics.Color.rgb(0x2a, 0x1a, 0x10) else f.color
            val rnd = Random(f.seed)
            when (f.kind) {
                Visual.GLOW -> {
                    val r = z * f.size * (0.35f + 0.45f * ease(u))
                    val a = (0.7f * loud * (1 - u) * (1 - u) * 255).toInt().coerceIn(0, 255)
                    fill.shader = RadialGradient(x, y, max(1f, r), withAlpha(color, a), withAlpha(color, 0), Shader.TileMode.CLAMP)
                    c.drawCircle(x, y, r, fill)
                    fill.shader = null
                }
                Visual.RING -> {
                    stroke.color = color
                    stroke.alpha = (0.85f * loud * (1 - u) * 255).toInt().coerceIn(0, 255)
                    stroke.strokeWidth = max(unit, z * 0.05f * f.size * (1 - 0.7f * u))
                    c.drawCircle(x, y, z * f.size * (0.12f + 0.9f * ease(u)), stroke)
                }
                Visual.SHARDS -> {
                    val n = (6 + 7 * f.size).toInt()
                    val fade = (1 - u) * (1 - u)
                    repeat(n) {
                        val ang = angle(f, rnd, 1.25f)
                        val sp = z * f.size * f.throwBy * (0.55f + 0.6f * rnd.nextFloat())
                        val d = sp * ease(u)
                        val len = z * f.size * (0.07f + 0.09f * rnd.nextFloat())
                        val spin = ang + (rnd.nextFloat() - 0.5f) * 2f + (rnd.nextFloat() - 0.5f) * 9f * u
                        val px = x + cos(ang) * d; val py = y + sin(ang) * d
                        // a thin sliver: long one way, narrow the other, catching the light as it turns
                        val w = len * 0.28f
                        path.reset()
                        path.moveTo(px + cos(spin) * len, py + sin(spin) * len)
                        path.lineTo(px + cos(spin + PI.toFloat() / 2) * w, py + sin(spin + PI.toFloat() / 2) * w)
                        path.lineTo(px - cos(spin) * len * 0.6f, py - sin(spin) * len * 0.6f)
                        path.lineTo(px - cos(spin + PI.toFloat() / 2) * w, py - sin(spin + PI.toFloat() / 2) * w)
                        path.close()
                        val glint = 0.55f + 0.45f * sin(spin * 3f)
                        fill.color = color
                        fill.alpha = (loud * fade * glint * 255).toInt().coerceIn(0, 255)
                        c.drawPath(path, fill)
                    }
                }
                Visual.SPLATTER -> {
                    val n = (5 + 6 * f.size).toInt()
                    repeat(n) {
                        val ang = angle(f, rnd, 1.1f)
                        val reach = z * f.size * f.throwBy * (0.25f + 0.55f * rnd.nextFloat())
                        val r = z * f.size * (0.025f + 0.045f * rnd.nextFloat())
                        // thrown out fast, landing a third of the way through, then a spot that fades
                        val fly = min(1f, u / 0.32f)
                        val d = reach * ease(fly)
                        val px = x + cos(ang) * d; val py = y + sin(ang) * d
                        val a = (loud * (if (u < 0.32f) 1f else (1 - (u - 0.32f) / 0.68f)) * 255).toInt().coerceIn(0, 255)
                        if (fly < 1f) {
                            stroke.color = color; stroke.alpha = a; stroke.strokeWidth = r * 1.6f
                            val back = reach * ease(max(0f, fly - 0.18f))
                            c.drawLine(x + cos(ang) * back, y + sin(ang) * back, px, py, stroke)
                        } else {
                            fill.color = color; fill.alpha = a
                            c.drawCircle(px, py, r * (1.25f + 0.25f * rnd.nextFloat()), fill)
                        }
                    }
                }
                Visual.SPARKS -> {
                    val n = (3 + 4 * f.size).toInt()
                    // flickering: each frame bright or dim, as electricity is
                    val flick = Random(f.seed * 31 + (age / 33f).toInt()).nextFloat()
                    repeat(n) {
                        var ang = angle(f, rnd, 1.4f)
                        val reach = z * f.size * f.throwBy * (0.35f + 0.45f * rnd.nextFloat()) * min(1f, u / 0.25f + 0.2f)
                        val steps = 4
                        var px = x; var py = y
                        path.reset(); path.moveTo(px, py)
                        for (k in 1..steps) {
                            ang += (rnd.nextFloat() - 0.5f) * 1.3f
                            px += cos(ang) * reach / steps; py += sin(ang) * reach / steps
                            path.lineTo(px, py)
                        }
                        val a = loud * (1 - u) * (0.45f + 0.55f * flick)
                        stroke.color = color
                        stroke.alpha = (a * 0.6f * 255).toInt().coerceIn(0, 255)
                        stroke.strokeWidth = max(2 * unit, z * 0.07f * f.size)
                        c.drawPath(path, stroke)
                        stroke.color = if (pass == 0) color else android.graphics.Color.WHITE
                        stroke.alpha = (a * 255).toInt().coerceIn(0, 255)
                        stroke.strokeWidth = max(unit, z * 0.022f * f.size)
                        c.drawPath(path, stroke)
                    }
                }
                else -> Unit
            }
        }
        stroke.alpha = 255; fill.alpha = 255
    }

    /** A piece's direction: within [spread] radians of the way the marble went, or anywhere if it wasn't moving. */
    private fun angle(f: Fx, rnd: Random, spread: Float): Float =
        if (f.aimed) f.dir + (rnd.nextFloat() - 0.5f) * 2 * spread / f.throwBy else rnd.nextFloat() * 2 * PI.toFloat()

    private companion object { const val CARRY_S = 0.22f }   // how long (s) a burst keeps its marble's momentum

    private fun ease(u: Float) = 1 - (1 - u) * (1 - u) * (1 - u)
    private fun withAlpha(c: Int, a: Int) = (c and 0x00ffffff) or (a shl 24)

    private fun life(k: Visual) = when (k) {
        Visual.GLOW -> 450f
        Visual.RING -> 520f
        Visual.SHARDS -> 600f
        Visual.SPLATTER -> 900f
        Visual.SPARKS -> 320f
        else -> 0f
    }
}
