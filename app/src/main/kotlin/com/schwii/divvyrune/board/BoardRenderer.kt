package com.schwii.divvyrune.board

import android.graphics.Bitmap
import android.graphics.Canvas
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.DX
import com.schwii.divvyrune.engine.DY
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.Frame
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.MachineLib
import com.schwii.divvyrune.engine.NONE
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.wood.Look
import com.schwii.divvyrune.wood.Painter
import com.schwii.divvyrune.wood.Palette
import com.schwii.divvyrune.wood.WirePainter
import com.schwii.divvyrune.wood.angleOf
import com.schwii.divvyrune.wood.edge
import com.schwii.divvyrune.wood.hashCell
import com.schwii.divvyrune.wood.routePoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The painter for the current look. */
private val woodPainter by lazy { Painter() }
private val wirePainter by lazy { WirePainter() }
fun lookPainter(): Painter = if (Look.wire) wirePainter else woodPainter

/**
 * Where a graph's nodes are drawn: node i's cell centre and size on screen, for a board whose cell (0, 0) has its
 * corner at ([ox], [oy]) and whose cells are [z] pixels. Nodes inside machines sit in their machine's smaller grid.
 */
class Layout(val g: Graph, val ox: Float, val oy: Float, val z: Float) {
    fun x(i: Int) = g.nodes[i].let { ox + (it.frame.cx(it.local) * z).toFloat() }
    fun y(i: Int) = g.nodes[i].let { oy + (it.frame.cy(it.local) * z).toFloat() }
    fun size(i: Int) = (g.nodes[i].frame.s * z).toFloat()
    fun side(i: Int, j: Int) = sideBetween(g, i, j)

    /** The middle of the side of its machine that port [i] is on: where the parent's line meets it. */
    private fun portMid(i: Int): FloatArray {
        val n = g.nodes[i]; val v = n.portView!!
        val cx = ox + ((v.x + v.size / 2) * z).toFloat(); val cy = oy + ((v.y + v.size / 2) * z).toFloat()
        val h = (v.size * z / 2).toFloat()
        return floatArrayOf(cx + DX[n.portSide] * h, cy + DY[n.portSide] * h)
    }

    /** Where port [i]'s own line, in its row or column, meets its machine's edge. */
    private fun portLane(i: Int): FloatArray {
        val n = g.nodes[i]; val m = portMid(i)
        return if (n.portSide % 2 == 0) floatArrayOf(m[0], y(i)) else floatArrayOf(x(i), m[1])
    }

    /** The edge of the piece port [i] joins inside its machine, facing it. */
    private fun portInner(i: Int): FloatArray {
        val n = g.nodes[i]
        val j = (n.succ + n.pred).firstOrNull { g.nodes[it].frame == n.frame } ?: return portLane(i)
        return edge(x(j), y(j), size(j), side(j, i), 0.5f)
    }

    /**
     * Point [t] along node [i]'s route from side [from] to side [to] (NONE: the centre). A machine's input runs from
     * the middle of its side (where the parent's line ends) along the edge to its own row or column, then straight in
     * to the piece it feeds; a way out the same in reverse. So marbles cross into machines without a jump.
     */
    fun at(i: Int, from: Int, to: Int, t: Float): FloatArray {
        val n = g.nodes[i]
        if (n.portView != null && n.portSide != NONE && (from == n.portSide || to == n.portSide)) {
            val pts = if (from == n.portSide) listOf(portMid(i), portLane(i), portInner(i)) else listOf(portInner(i), portLane(i), portMid(i))
            val (a, b, u) = if (t < 0.5f) Triple(pts[0], pts[1], t * 2) else Triple(pts[1], pts[2], t * 2 - 1)
            return floatArrayOf(a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u)
        }
        return routePoint(x(i), y(i), size(i), from, to, t)
    }

    /** Port [i]'s line: from its machine's edge straight to the piece it joins. */
    fun connector(i: Int): FloatArray { val a = portLane(i); val b = portInner(i); return floatArrayOf(a[0], a[1], b[0], b[1]) }
}

/**
 * Draws [g]'s blocks with [painter], laid out by [lay]: board pieces, then each machine's block, then everything
 * inside machines at their own scale with the lines that carry marbles to and from their edges. [skip] leaves board
 * cells out (pieces lifted for a move); [label] names input blocks.
 */
fun paintBuild(
    c: Canvas, painter: Painter, lay: Layout, outdated: (String) -> Boolean = { false },
    skip: Set<Cell> = emptySet(), label: (Int) -> String? = { null }, dimmed: Set<Cell> = emptySet(),
) {
    val g = lay.g
    val nodes = g.nodes
    fun args(i: Int) = nodes[i].let { n -> Triple(n.pred.map { lay.side(i, it) }, n.succ.map { lay.side(i, it) }, hashCell(n.local.x * 31 + n.cell.x, n.local.y * 17 + n.cell.y)) }
    // one block per cell: ways out have none, a bridge's lanes share one, a machine's insides come later
    val board = nodes.indices.filter { g.idx[nodes[it].cell] == it && nodes[it].cell !in skip }.sortedWith(compareBy({ nodes[it].cell.y }, { nodes[it].cell.x }))
    for (i in board) painter.blockShadow(c, lay.ox + (nodes[i].cell.x + 0.5f) * lay.z, lay.oy + (nodes[i].cell.y + 0.5f) * lay.z, lay.z)
    for (i in board) {
        val n = nodes[i]
        val dim = n.cell in dimmed
        if (dim) c.saveLayerAlpha(null, (0.35f * 255).toInt())
        val x = lay.ox + (n.cell.x + 0.5f) * lay.z; val y = lay.oy + (n.cell.y + 0.5f) * lay.z
        val m = n.machine
        if (m != null) {
            // a machine's block (a broken one shows just that)
            painter.machineBlock(c, x - lay.z / 2, y - lay.z / 2, lay.z, args(i).third, m.ref != null && outdated(m.ref!!))
        } else {
            val (ins, outs, seed) = args(i)
            painter.tile(c, x, y, lay.z, n.bridge ?: n.tile, ins, outs, seed, label = label(i))
        }
        if (dim) c.restore()
    }
    // machines inside machines get their blocks too; every machine shows its own grid's dots
    for (v in g.machines) {
        if (v.size < 1.0) painter.machineBlock(c, lay.ox + (v.x * lay.z).toFloat(), lay.oy + (v.y * lay.z).toFloat(), (v.size * lay.z).toFloat(), 0, false)
        val f = v.inner
        val n = Math.round(v.size / f.s).toInt()
        val i0 = Math.round((v.x - f.ox) / f.s).toInt(); val j0 = Math.round((v.y - f.oy) / f.s).toInt()
        for (i in 1 until n) for (j in 1 until n) painter.gridDot(c, lay.ox + ((f.ox + (i0 + i) * f.s) * lay.z).toFloat(), lay.oy + ((f.oy + (j0 + j) * f.s) * lay.z).toFloat())
    }
    // everything inside machines, each cell once
    val seen = HashSet<Pair<Frame, Cell>>()
    for (i in nodes.indices) {
        val n = nodes[i]
        if (!n.inside || n.kind == Kind.MACHINE || n.cell in skip || !seen.add(n.frame to n.local)) continue
        if (n.portView != null) {   // a machine's input or way out: its line from the middle of its side
            painter.connector(c, lay.connector(i), lay.size(i))
            continue
        }
        val (ins, outs, seed) = args(i)
        painter.tile(c, lay.x(i), lay.y(i), lay.size(i), n.bridge ?: n.tile, ins, outs, seed, slab = true)
    }
}

/**
 * Draws a [BoardState]. The table and blocks never move between build or camera changes, so they are drawn into a
 * cached bitmap; each frame only blits it and adds the marbles and the splitters' and convergers' turns.
 */
class BoardRenderer(
    private val state: BoardState,
    private val fixedPainter: Painter? = null,
    private val reduceMotion: Boolean = false,
    private val editor: Editor? = null,
    /** Just the build's lines, every branch lit: no box, labels, tags, grid or marbles (for the icon). */
    private val bare: Boolean = false,
) {
    private val painter get() = fixedPainter ?: lookPainter()
    private var layer: Bitmap? = null
    private var layerKey = ""

    private fun lay() = Layout(state.graph, state.ox, state.oy, state.z)

    private fun drawLayer(w: Int, h: Int) {
        val s = state
        val lifted = editor?.move?.takeIf { it.shifted }?.cells?.toSet()
        val tags = if (bare) "" else s.graph.ports.filter { !it.isInput }.joinToString(";") { s.exitTag(it.node)?.toString() ?: "" }
        val key = "${s.version}|${s.ox}|${s.oy}|${s.z}|$w|$h|${lifted?.joinToString(";")}|${Look.wire}|$tags"
        if (key == layerKey && layer != null) return
        layerKey = key
        val bmp = layer?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { layer = it }
        val c = Canvas(bmp)
        painter.table(c, w.toFloat(), h.toFloat(), s.ox, s.oy, s.z)
        val nodes = s.graph.nodes
        // the machine's box, or the start cell while there's no machine: inputs sit around it
        val b = com.schwii.divvyrune.engine.portBox(s.tiles)
        if (!bare) painter.machineBox(c, s.ox + b.x0 * s.z, s.oy + b.y0 * s.z, s.ox + (b.x1 + 1) * s.z, s.oy + (b.y1 + 1) * s.z, s.z)
        // bare (the icon): no input nodes; every input and way out runs straight on off the canvas instead
        val inputs = if (bare) nodes.filter { it.kind == Kind.SRC && it.frame == Frame.BOARD }.map { it.cell }.toSet() else emptySet()
        paintBuild(c, painter, lay(), s.outdated, skip = inputs, label = { if (bare) "" else s.labelOf(it) }, dimmed = lifted ?: emptySet())
        if (bare) {
            val half = s.z * 0.5f; val far = (w + h).toFloat()
            fun runOff(cell: Cell, side: Int, away: Int) {
                val x = s.screenX(cell.x) + DX[side] * half; val y = s.screenY(cell.y) + DY[side] * half
                painter.connector(c, floatArrayOf(x, y, x + DX[away] * far, y + DY[away] * far), s.z)
            }
            for (n in nodes) if (n.cell in inputs) runOff(n.cell, n.tile.out, (n.tile.out + 2) % 4)   // from where it meets the build
            for (p in s.graph.ports) if (!p.isInput) runOff(nodes[p.piece].cell, p.side, p.side)
        }
        // ways out: a dotted line to the edge of the box, and a tag past it with its share: counting, then locked,
        // red unless it's right; nothing while the build settles
        if (!bare) for (p in s.graph.ports) if (!p.isInput) {
            val from = nodes[p.piece].cell
            val half = s.z * 0.5f
            val ex = s.screenX(p.edge.x) - DX[p.side] * half
            val ey = s.screenY(p.edge.y) - DY[p.side] * half
            val (label, tone) = s.exitTag(p.node) ?: continue
            painter.exitTag(c, s.screenX(from.x) + DX[p.side] * half, s.screenY(from.y) + DY[p.side] * half,
                ex, ey, s.screenX(p.edge.x), s.screenY(p.edge.y), s.z, label, tone)
        }
        for (n in nodes) if (n.errs.isNotEmpty() && n.frame == Frame.BOARD) painter.outline(c, s.screenX(n.cell.x), s.screenY(n.cell.y), s.z, Palette.bad, 2f * max(1f, s.z / 44f), dashed = true)
    }

    fun draw(out: Canvas, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        painter.unit = state.density
        painter.still = bare
        drawLayer(w, h)
        val s = state
        // the warble: while the flange sweeps, the board ripples with it, a few pixels at most
        amp = if (bare || reduceMotion) 0f else s.warble * WARBLE * s.z
        theta = 2 * Math.PI * s.warblePhase
        viewW = w.toFloat(); viewH = h.toFloat()
        // while it ripples, the whole frame (table, blocks, turns, marbles) is drawn flat first, then rippled through
        // one mesh, so every line moves with the lines it meets
        val rippling = amp > 0.2f
        if (!rippling) amp = 0f
        val c = if (rippling) frameCanvas(w, h) else out
        c.drawBitmap(layer!!, 0f, 0f, null)
        if (bare) { painter.still = false; if (rippling) drawWarped(out, frame!!, w, h); return }   // the icon: just the lines
        val nodes = s.graph.nodes
        val sim = s.sim
        val lay = lay()
        val a = s.alpha
        // what just sounded: the piece flashes in its sound's colour, as big and bright as it was loud
        val now = s.clockMs
        for ((i, p) in s.piecePulses) {
            val age = now - p.at
            if (age < 0f || age > PULSE_MS || i >= nodes.size) continue
            if (com.schwii.divvyrune.sound.Visual.PULSE !in s.recipe.part(p.role).shows) continue
            val t = age / PULSE_MS
            val loud = min(1f, p.gain * 4f)
            run { painter.pulse(c, lay.x(i), lay.y(i), lay.size(i) * (0.28f + 0.18f * loud + 0.14f * t), flashColor(p.role, -1f), (1 - t) * min(0.55f, 0.2f + p.gain * 2f)) }
        }
        // the way each splitter sends: its branches but one dimmed. While a pile is still rolling out it holds on the
        // branch its last marble took, then moves once, to where the next marble goes: once a pile, not marble by marble.
        val rolling = HashMap<Int, Int>()   // splitter → the branch its last marble out took, while that marble is still in it
        if (s.recipe.splitterHighlight) {
            if (s.speeding) {
                for (sn in sim.n) for (it in sn.items) {
                    val sg = it.track.lastOrNull { g -> g.t <= a } ?: continue
                    if (sg.next >= 0 && sim.n[sg.node].kind == Kind.SPLIT && sg.prev >= 0 && sg.along(a) < 0.5f) {
                        if (sg.t >= (rollingAt[sg.node] ?: -1f)) { rolling[sg.node] = sg.next; rollingAt[sg.node] = sg.t }
                    }
                }
                rollingAt.clear()
            } else if (a < 0.5f) {
                val out = HashSet<Int>()
                sim.n.forEachIndexed { j, sn -> for (it in sn.items) if (it.pf != j) out += it.pf }
                for (g in sim.ghosts) out += g.from
                for (i in out) { val sn = sim.n[i]; if (sn.kind == Kind.SPLIT && sn.succ.isNotEmpty()) rolling[i] = sn.succ[Math.floorMod(sn.rr - 1, sn.succ.size)] }
            }
        }
        if (s.recipe.splitterHighlight) sim.n.forEachIndexed { i, sn ->
            if (sn.kind != Kind.SPLIT) return@forEachIndexed   // a converger takes whatever comes, so it shows no turn
            val list = sn.succ
            if (list.isEmpty()) return@forEachIndexed
            val active = s.sideTo(i, rolling[i] ?: list[sn.rr % list.size])
            val target = angleOf(active)
            var ang = s.flipperAngles[i] ?: target
            val d = (target - ang).let { atan2(sin(it), cos(it)) }
            ang += if (reduceMotion) d else d * 0.22f
            s.flipperAngles[i] = ang
            if (list.size > 1 || painter is WirePainter) run { painter.turn(c, lay.x(i), lay.y(i), lay.size(i), nodes[i].tile, active, ang, list.map { s.sideTo(i, it) }) }
        }
        // marbles: the first half of a tick finishes the old cell's route, the second half starts the new one; with
        // marble speeds, each follows its own path through the tick. Marbles sharing a route (a pile travelling
        // together) string out along it, a little apart, or with piles as one drop, roll as one drop sized by the
        // lab's binding (the cube root of its count by default).
        val rc = s.recipe
        class Spot(val item: com.schwii.divvyrune.engine.Item?, val id: Int, val node: Int, val from: Int, val to: Int, val t: Float, val sz: Float, val lo: Float, val hi: Float, val fade: Float = 1f)
        val spots = LinkedHashMap<Long, ArrayList<Spot>>()
        fun add(sp: Spot, group: Long) { spots.getOrPut(group) { ArrayList() } += sp }
        if (s.speeding) {
            // where a marble's path has it at this moment: heading from one centre to the next, f of the way
            fun place(it: com.schwii.divvyrune.engine.Item) {
                val k = it.track.indexOfLast { sg -> sg.t <= a }
                if (k < 0) return
                val seg = it.track[k]
                if (seg.next == -2) return   // already left the build
                val i = seg.node
                val inSide = if (seg.prev < 0) NONE else s.sideTo(i, seg.prev)
                if (seg.next < 0) { add(Spot(it, it.id, i, inSide, NONE, 0.5f, lay.size(i), 0.05f, 0.95f), (i.toLong() shl 20) or 0xfffffL); return }
                val f = seg.along(a)
                val j = seg.next
                val key = (i.toLong() shl 40) or (j.toLong() shl 20) or (f * 1000).toLong()
                if (f < 0.5f) { add(Spot(it, it.id, i, inSide, s.sideTo(i, j), 0.5f + f, lay.size(i), 0f, 1f), key); return }
                val back = s.sideTo(j, i)
                if (nodes[j].kind == Kind.OUT) { add(Spot(it, it.id, j, back, NONE, f - 0.5f, lay.size(i), 0f, 1f, max(0f, 1f - (f - 0.5f) * 2)), key); return }
                // where it goes from there: its own path if it gets there this tick, else where it's due to be dealt
                val after = it.track.getOrNull(k + 1)?.takeIf { sg -> sg.node == j }?.next ?: it.then
                val on = if (after < 0) NONE else s.sideTo(j, after)
                add(Spot(it, it.id, j, back, on, f - 0.5f, lay.size(j), 0f, 1f), key xor ((after + 2L) shl 56))
            }
            for (sn in sim.n) for (it in sn.items) place(it)
            for (it in sim.gone) place(it)
        } else sim.n.forEachIndexed { i, sn ->
            sn.items.forEachIndexed { k, it ->
                val sp = when {
                    it.pf == i -> Spot(it, it.id, i, it.curIn, s.exitSide(i, k), 0.5f, lay.size(i), 0.05f, 0.95f)
                    a < 0.5f -> Spot(it, it.id, it.pf, it.prevIn, s.sideTo(it.pf, i), 0.5f + a, lay.size(it.pf), 0.05f, 1f)
                    else -> Spot(it, it.id, i, it.curIn, s.exitSide(i, k), a - 0.5f, lay.size(i), 0f, 0.95f)
                }
                // a pile leaving a cell strings out together whichever sides its marbles came in by, each on its own curve
                val from = if (sp.node == it.pf && it.pf != i) 5L else sp.from + 1L
                add(sp, (sp.node.toLong() shl 8) or (from shl 4) or (sp.to + 1L))
            }
        }
        if (!s.speeding) for (g in sim.ghosts) {
            val sp = if (a < 0.5f) Spot(g.item, g.id, g.from, g.item?.curIn ?: NONE, s.sideTo(g.from, g.to), 0.5f + a, lay.size(g.from), 0f, 1f)
                else Spot(g.item, g.id, g.to, s.sideTo(g.to, g.from), NONE, a - 0.5f, lay.size(g.from), 0f, 1f, max(0f, 1f - (a - 0.5f) * 2))
            add(sp, -1L - g.id)   // each on its own: it leaves alone
        }
        // the lab's bindings: a marble's colour, a drop's size and the trail's length follow something about it
        fun mean(ks: List<Spot>, by: com.schwii.divvyrune.sound.Attr) = ks.sumOf { s.attr(by, it.item, ks.size).toDouble() }.toFloat() / ks.size
        fun hueOf(ks: List<Spot>) = if (rc.colourBy == com.schwii.divvyrune.sound.Attr.FIXED) -1f else rc.hueStart + rc.hueSpan * mean(ks, rc.colourBy)
        fun trailOf(ks: List<Spot>) = if (rc.trailBy == com.schwii.divvyrune.sound.Attr.FIXED) rc.trailLong else rc.trailShort + (rc.trailLong - rc.trailShort) * mean(ks, rc.trailBy)
        val trailing = (rc.trailLong > 0f || rc.trailShort > 0f)
        val drawn = ArrayList<Triple<List<Spot>, FloatArray, Float>>()   // what's drawn where, and its hue
        for (ks in spots.values) {
            if (rc.pileBall) {
                val t = ks.sumOf { it.t.toDouble() }.toFloat() / ks.size
                drawn += Triple(ks, lay.at(ks[0].node, ks[0].from, ks[0].to, t.coerceIn(ks[0].lo, ks[0].hi)), hueOf(ks))
            } else ks.forEachIndexed { q, sp ->
                val off = (q - (ks.size - 1) / 2f) * PILE_GAP
                drawn += Triple(listOf(sp), lay.at(sp.node, sp.from, sp.to, (sp.t + off).coerceIn(sp.lo, sp.hi)), hueOf(listOf(sp)))
            }
        }
        if (trailing) {
            // each marble's trail: where it has been drawn lately, in board cells, fading back from it
            if (sim !== trailSim || sim.tick < trailTick) trails.clear()
            trailSim = sim; trailTick = sim.tick
            val seen = HashSet<Int>()
            for ((ks, p, hue) in drawn) {
                val bx = (p[0] - s.ox) / s.z; val by = (p[1] - s.oy) / s.z
                val len = trailOf(ks)
                val color = painter.marbleColor(hue)
                for ((n, sp) in ks.withIndex()) {
                    seen += sp.id
                    val pts = trails.getOrPut(sp.id) { ArrayDeque() }
                    val last = pts.lastOrNull()
                    if (last == null || kotlin.math.hypot(last[0] - bx, last[1] - by) > 0.02f) pts.addLast(floatArrayOf(bx, by))
                    // trim to the longest a trail may be
                    var total = 0f
                    for (q in pts.size - 1 downTo 1) {
                        total += kotlin.math.hypot(pts[q][0] - pts[q - 1][0], pts[q][1] - pts[q - 1][1])
                        if (total > max(rc.trailLong, rc.trailShort) + 0.5f) { repeat(q - 1) { pts.removeFirst() }; break }
                    }
                    if (n > 0 || len <= 0f) continue   // a drop draws one trail
                    var d = 0f
                    for (q in pts.size - 1 downTo 1) {
                        val a0 = pts[q]; val a1 = pts[q - 1]
                        val seg = kotlin.math.hypot(a0[0] - a1[0], a0[1] - a1[1])
                        if (seg > 1.5f) break   // a jump (a new run, or a marble that left and came back): no line across it
                        val fade = 1f - d / len
                        if (fade <= 0f) break
                        painter.trail(c, s.ox + a0[0] * s.z, s.oy + a0[1] * s.z, s.ox + a1[0] * s.z, s.oy + a1[1] * s.z, ks[0].sz, color, 0.55f * fade * ks[0].fade, 0.35f + 0.65f * fade)
                        d += seg
                    }
                }
            }
            trails.keys.retainAll(seen)
        } else trails.clear()
        // a marble leaving lights the whole way it came, in its colour as it leaves, fading
        if (sim !== glowSim) { lit.clear(); s.glows.clear(); glowSim = sim }
        if (s.glows.isNotEmpty()) {
            val due = s.glows.filter { it.at <= now }
            s.glows.removeAll(due)
            if (!reduceMotion && due.isNotEmpty()) {
                val hueAt = HashMap<Int, Float>()
                for ((ks, _, hue) in drawn) for (sp in ks) hueAt[sp.id] = hue
                for (g in due) lit += g to flashColor(g.role, hueAt[g.marble] ?: -1f)
            }
        }
        lit.removeAll { now - it.first.at > GLOW_MS }
        for ((g, color) in lit) {
            val t = (now - g.at) / GLOW_MS
            glowLine.reset()
            for (r in g.path) {
                val i = com.schwii.divvyrune.engine.routeNode(r)
                if (i !in nodes.indices) continue
                val prev = com.schwii.divvyrune.engine.routePrev(r); val next = com.schwii.divvyrune.engine.routeNext(r)
                val from = if (prev < 0 || prev !in nodes.indices) NONE else s.sideTo(i, prev)
                val to = if (next < 0 || next !in nodes.indices) NONE else s.sideTo(i, next)
                val t0 = if (from == NONE) 0.5f else 0f; val t1 = if (to == NONE) 0.5f else 1f
                if (t1 <= t0) continue
                for (q in 0..8) {
                    val p = lay.at(i, from, to, t0 + (t1 - t0) * q / 8f)
                    if (q == 0) glowLine.moveTo(p[0], p[1]) else glowLine.lineTo(p[0], p[1])
                }
            }
            painter.glowPath(c, glowLine, s.z, color, (1f - t) * min(0.6f, 0.25f + g.gain * 2f))
        }
        for ((ks, p, hue) in drawn) {
            val n = ks.size
            val grow = if (!rc.pileBall) 1f else when (rc.dropBy) {
                com.schwii.divvyrune.sound.Attr.FIXED -> 1f
                com.schwii.divvyrune.sound.Attr.PILE -> Math.cbrt(n.toDouble()).toFloat().coerceIn(1f, max(1f, rc.pileMax))
                else -> 1f + (max(1f, rc.pileMax) - 1f) * mean(ks, rc.dropBy)
            }
            val warm = if (rc.pileBall && rc.pileTint) (log2(n.toFloat()) / 4f).coerceIn(0f, 1f) else 0f
            run {
                painter.marble(c, p[0], p[1], ks[0].sz, ks[0].fade, grow, warm, hue)
                val heard = ks.maxByOrNull { s.marblePulses[it.id]?.at?.takeIf { a -> a <= now } ?: -1f }!!
                marbleFlash(c, heard.id, p[0], p[1], ks[0].sz * grow, now, hue)
            }
        }
        // bursts whose sound has come: each starts where its marble is now, flying the way it was going
        if (sim !== fxSim) { effects.clear(); s.bursts.clear(); fxSim = sim }
        if (s.bursts.isNotEmpty()) {
            val at = HashMap<Int, Triple<FloatArray, Float, List<Spot>>>()
            for ((ks, p, hue) in drawn) for (sp in ks) at[sp.id] = Triple(p, hue, ks)
            val due = s.bursts.filter { it.at <= now }
            s.bursts.removeAll(due)
            if (!reduceMotion) for (b in due) {
                val seen = if (b.marble >= 0) at[b.marble] else null
                val bx: Float; val by: Float
                if (seen != null) { bx = (seen.first[0] - s.ox) / s.z; by = (seen.first[1] - s.oy) / s.z }
                else if (b.place in nodes.indices) { bx = (lay.x(b.place) - s.ox) / s.z; by = (lay.y(b.place) - s.oy) / s.z }
                else continue
                // the marble's velocity (cells a second), from where it was drawn last frame
                val last = if (b.marble >= 0) fxLast[b.marble] else null
                val dt = (now - fxLastAt) / 1000f
                val vx = if (last != null && dt > 0f && dt < 0.25f) (bx - last[0]) / dt else 0f
                val vy = if (last != null && dt > 0f && dt < 0.25f) (by - last[1]) / dt else 0f
                val hue = seen?.second ?: -1f
                val size = if (rc.burstBy == com.schwii.divvyrune.sound.Attr.FIXED || seen == null) rc.burstBig
                    else rc.burstSmall + (rc.burstBig - rc.burstSmall) * mean(seen.third, rc.burstBy)
                for (v in s.recipe.part(b.role).shows) if (v in BURSTS)
                    effects.start(v, b.at, bx, by, vx, vy, flashColor(b.role, hue), size, b.gain, b.marble * 7919 + v.ordinal * 131 + b.at.toInt())
            }
        }
        fxLast.clear(); fxLastAt = now
        for ((ks, p, _) in drawn) for (sp in ks) fxLast[sp.id] = floatArrayOf((p[0] - s.ox) / s.z, (p[1] - s.oy) / s.z)
        if (effects.active) effects.draw(c, now, s.ox, s.oy, s.z, painter.unit, shadow = painter !is com.schwii.divvyrune.wood.WirePainter)
        if (rippling) drawWarped(out, frame!!, w, h)
        editor?.let { drawOverlays(out, it) }
    }

    /** Paths lit by marbles that left, with their colours, for the run [glowSim]. */
    private val lit = ArrayList<Pair<BoardState.Glow, Int>>()
    /** How many paths are lit now. */
    val litPaths get() = lit.size
    private var glowSim: com.schwii.divvyrune.engine.Sim? = null
    private val glowLine = android.graphics.Path()

    /** The bursts flying, for the run [fxSim], and where each marble was drawn last frame (board cells). */
    val effects = Effects()
    private var fxSim: com.schwii.divvyrune.engine.Sim? = null
    private val fxLast = HashMap<Int, FloatArray>()
    private var fxLastAt = 0f

    /** The colour of what a sound shows, by the lab's choice: its sound's own, its marble's ([hue]), or white. */
    private fun flashColor(role: com.schwii.divvyrune.sound.Role, hue: Float): Int = when (state.recipe.flashColour) {
        com.schwii.divvyrune.sound.FlashColour.SOUND -> pulseColor(role)
        com.schwii.divvyrune.sound.FlashColour.MARBLE -> painter.marbleColor(hue)
        com.schwii.divvyrune.sound.FlashColour.WHITE -> android.graphics.Color.WHITE
    }

    /** Each marble's trail: the points (in board cells) it has been drawn at lately, for the run [trailSim]. */
    private val trails = HashMap<Int, ArrayDeque<FloatArray>>()
    private val rollingAt = HashMap<Int, Float>()
    private var trailSim: com.schwii.divvyrune.engine.Sim? = null
    private var trailTick = 0

    /** The frame drawn flat before it ripples, cleared for this frame. */
    private var frame: Bitmap? = null
    private var frameC: Canvas? = null
    private fun frameCanvas(w: Int, h: Int): Canvas {
        val b = frame?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { frame = it; frameC = Canvas(it) }
        b.eraseColor(android.graphics.Color.TRANSPARENT)
        return frameC!!
    }

    // the warble this frame: how far the board ripples (pixels) and where the sweep is (radians)
    private var amp = 0f
    private var theta = 0.0
    private var mesh = FloatArray(0)
    private var viewW = 0f
    private var viewH = 0f
    /** The mesh's cell size this frame; the ripple eases out over two of them at the screen's edges. */
    private var meshStep = 12f
    private val meshPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)

    /** How much of the ripple reaches ([x], [y]): all of it, easing to none at the screen's edges. */
    private fun edge(x: Float, y: Float) = min(1f, min(min(x, viewW - x), min(y, viewH - y)) / (2 * meshStep)).coerceAtLeast(0f)

    /**
     * How far the ripple moves the point at ([x], [y]): a slow wave across the rows sways it sideways, a longer one
     * across the columns nods it up and down, both travelling with the flange's sweep. The waves are fixed to the
     * board, so they pan and zoom with it.
     */
    private fun warpX(y: Float) = amp * sin(2 * Math.PI * (y - state.oy) / (state.z * 3.1) + theta).toFloat()
    private fun warpY(x: Float) = amp * 0.6f * sin(2 * Math.PI * (x - state.ox) / (state.z * 3.9) - theta).toFloat()

    /** [bmp] (the whole frame) through a mesh rippled by [warpX] and [warpY]; still at the screen's edges. */
    private fun drawWarped(c: Canvas, bmp: Bitmap, w: Int, h: Int) {
        val step = max(12f, state.z * 0.4f)
        meshStep = step
        // fine enough that the straight edges between its points don't show on thin lines
        val cols = (w / step).toInt().coerceIn(4, 96); val rows = (h / step).toInt().coerceIn(4, 160)
        val n = (cols + 1) * (rows + 1) * 2
        if (mesh.size != n) mesh = FloatArray(n)
        var k = 0
        for (j in 0..rows) {
            val y = h * j / rows.toFloat()
            val dx = warpX(y)
            for (i in 0..cols) {
                val x = w * i / cols.toFloat()
                val f = edge(x, y)
                mesh[k++] = x + dx * f
                mesh[k++] = y + warpY(x) * f
            }
        }
        // filtered: drawn unfiltered, the board's thin lines lose pixels where the mesh shifts them part of a pixel
        c.drawBitmapMesh(bmp, cols, rows, mesh, 0, null, 0, meshPaint)
    }

    /** The marble that just made a sound sends out a ring in its sound's colour, like a drop landing in water. */
    private fun marbleFlash(c: Canvas, id: Int, x: Float, y: Float, z: Float, now: Float, hue: Float) {
        val p = state.marblePulses[id] ?: return
        val age = now - p.at
        if (age < 0f || age > MARBLE_PULSE_MS) return
        if (com.schwii.divvyrune.sound.Visual.RIPPLE !in state.recipe.part(p.role).shows) return
        painter.ripple(c, x, y, z, age / MARBLE_PULSE_MS, flashColor(p.role, hue), min(1f, 0.45f + p.gain * 3f))
    }

    /** Selection, the belt being drawn, the selection box, lifted pieces and a tray chip's landing spot. */
    private fun drawOverlays(c: Canvas, e: Editor) {
        val s = state
        val z = s.z
        val m = e.move
        val outlineW = 2f * max(1f, z / 44f)
        (if (m != null && m.shifted) emptyList() else e.selection).forEach {
            painter.outline(c, s.screenX(it.x), s.screenY(it.y), z, Palette.ink, outlineW)
        }
        when (val g = e.gesture) {
            is Editor.Draw -> if (g.path.size > 1) {
                val valid = com.schwii.divvyrune.engine.pathValid(s.tiles, g.path)
                val pts = g.path.flatMap { listOf(s.screenX(it.x), s.screenY(it.y)) }
                painter.previewPath(c, pts, z * 0.3f, if (valid) Palette.beltPreview else Palette.bad)
            }
            is Editor.Box -> {
                val x0 = minOf(g.a.x, g.b.x); val x1 = maxOf(g.a.x, g.b.x); val y0 = minOf(g.a.y, g.b.y); val y1 = maxOf(g.a.y, g.b.y)
                painter.box(c, s.ox + x0 * z, s.oy + y0 * z, s.ox + (x1 + 1) * z, s.oy + (y1 + 1) * z, Palette.ink)
            }
            else -> Unit
        }
        if (m != null && m.shifted) {
            val moved = m.cells.mapNotNull { cell -> s.tiles[cell]?.let { Cell(cell.x + m.dx, cell.y + m.dy) to it } }.toMap()
            drawTiles(c, moved, s.ox, s.oy, z, lift = true)
            for (to in moved.keys) if (e.blockedAt(to)) painter.outline(c, s.screenX(to.x), s.screenY(to.y), z, Palette.bad, outlineW * 1.5f)
        }
        e.chipGhost?.let { gh ->
            val at = gh.cell
            val fits = e.chipFits(gh.item, gh.cell)
            c.saveLayerAlpha(null, (0.9f * 255).toInt())
            drawTiles(c, mapOf(at to e.chipTile(gh.item, gh.cell)), s.ox, s.oy, z, lift = true,
                label = if (gh.item.kind == Kind.SRC) s.level.inputLabel(maxOf(gh.item.id, 0)) else null)
            c.restore()
            painter.outline(c, s.screenX(at.x), s.screenY(at.y), z, if (fits) Palette.ink else Palette.bad, if (fits) outlineW else outlineW * 1.5f)
        }
    }

    /** A few tiles on their own (lifted pieces, a chip's ghost), machines with their insides. */
    private fun drawTiles(c: Canvas, tiles: Map<Cell, Tile>, ox: Float, oy: Float, z: Float, lift: Boolean, label: String? = null) {
        val g = buildGraph(tiles, state.level, state.lib)
        if (lift) for (cell in tiles.keys) painter.blockShadow(c, ox + (cell.x + 0.54f) * z, oy + (cell.y + 0.56f) * z, z)
        paintBuild(c, painter, Layout(g, ox, oy, z), state.outdated, label = { i -> if (g.nodes[i].kind == Kind.SRC) label else null })
    }
}

/**
 * Draws [tiles] fitted into the square at ([l], [t]) of side [size]: tray chips and previews.
 */
fun drawBuild(c: Canvas, painter: Painter, tiles: Map<Cell, Tile>, lib: MachineLib, l: Float, t: Float, size: Float, outdated: (String) -> Boolean = { false }) {
    if (tiles.isEmpty()) return
    val x0 = tiles.keys.minOf { it.x }; val y0 = tiles.keys.minOf { it.y }
    val w = tiles.keys.maxOf { it.x } - x0 + 1; val h = tiles.keys.maxOf { it.y } - y0 + 1
    val z = size / maxOf(w, h)
    val ins = Level("draw", List(tiles.values.count { it.kind == Kind.SRC }) { Frac(1, 1) }, emptyList())
    val g = buildGraph(tiles, ins, lib)
    paintBuild(c, painter, Layout(g, l + (size - w * z) / 2 - x0 * z, t + (size - h * z) / 2 - y0 * z, z), outdated)
}

/** How long a marble's lit path takes to fade, ms. */
private const val GLOW_MS = 1000f

/** How far the board ripples at the flange's strongest, in cells. */
private const val WARBLE = 0.04f

/** How long a piece's flash lasts, and a marble's. */
private const val PULSE_MS = 350f
private const val MARBLE_PULSE_MS = 650f

/** How far apart marbles sharing a route string out, as a share of a cell's route. */
private const val PILE_GAP = 0.2f

/** Each sound's flash colour: splits and flips gold, ways out green, joins, piles and inputs a light highlight (white on wireframe). */
private fun pulseColor(r: com.schwii.divvyrune.sound.Role): Int = when (r) {
    com.schwii.divvyrune.sound.Role.SPLIT, com.schwii.divvyrune.sound.Role.FLIP -> Palette.stainSrc
    com.schwii.divvyrune.sound.Role.VANISH -> Palette.stainOut
    else -> if (com.schwii.divvyrune.wood.Look.wire) Palette.ink else android.graphics.Color.rgb(0xff, 0xf6, 0xe0)
}
