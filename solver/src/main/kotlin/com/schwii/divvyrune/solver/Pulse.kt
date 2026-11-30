package com.schwii.divvyrune.solver

import com.schwii.divvyrune.engine.CHECK_TICKS
import com.schwii.divvyrune.engine.Cycle
import com.schwii.divvyrune.engine.Flow
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Snapshot
import com.schwii.divvyrune.engine.Verdict
import com.schwii.divvyrune.engine.WARM_TICKS
import com.schwii.divvyrune.engine.judge
import com.schwii.divvyrune.engine.solve

/** A splitter that never skips a blocked output: it waits for its turn. */
const val NEVER = Int.MAX_VALUE

/**
 * An experiment, for the pulse lab: the pulse model. Belts take no time: each pulse every marble moves from its piece
 * (input, splitter, converger) to the next piece or out of the build, all at once. A piece holds one marble; it takes
 * one in only if it's empty or its own marble moves on this pulse (so a full ring turns). A converger takes from the
 * belts offering it a marble in fair turns; a splitter offers its marble to the output whose turn it is, and after
 * [patience] blocked pulses in a row to the next free one instead.
 *
 * With [buffered], a run of belts also holds a queue as long as it is: a marble its piece won't take waits at the
 * far end, the next behind it, and its piece moves on; without, belts are bare wires and the marble waits in its piece.
 * With [door] (and bare belts), a marble that loses a converger's turn waits at its door instead: one per input.
 * Nodes keep their graph indices.
 */
class PulseSim(val g: Graph, val rates: List<Frac>, val patience: Int = NEVER, val buffered: Boolean = false, val door: Boolean = false) {
    constructor(g: Graph, level: Level, patience: Int = NEVER, buffered: Boolean = false, door: Boolean = false) : this(g, level.inputs, patience, buffered, door)

    /** A hop: from piece [from] to piece [to] over the belts [path], holding up to [cap] marbles. */
    class Edge(val id: Int, val from: Int, val to: Int, val path: List<Int>, val cap: Int) {
        val queue = ArrayDeque<Int>()   // first = the marble at the far end
    }

    private val nodes = g.nodes
    val edges: List<Edge>
    /** Each piece's hops out (a splitter's in its turn order) and in (a converger's in its turn order). */
    val outs: Array<List<Edge>>
    val ins: Array<List<Edge>>

    init {
        val es = ArrayList<Edge>()
        val o = Array(nodes.size) { ArrayList<Edge>() }
        val i = Array(nodes.size) { ArrayList<Edge>() }
        nodes.forEachIndexed { a, n ->
            if (n.kind == Kind.BELT || n.kind == Kind.OUT) return@forEachIndexed
            for (s in n.succ) {
                val path = ArrayList<Int>()
                var j = s
                while (nodes[j].kind == Kind.BELT) { path += j; j = nodes[j].succ.firstOrNull() ?: break; if (path.size > 10_000) break }
                if (nodes[j].kind == Kind.BELT) continue
                val e = Edge(es.size, a, j, path, if (buffered) path.size else if (door && nodes[j].kind == Kind.MERGE) 1 else 0)
                es += e; o[a] += e; i[j] += e
            }
        }
        edges = es; outs = Array(nodes.size) { o[it] }; ins = Array(nodes.size) { i[it] }
    }

    val srcs = nodes.indices.filter { nodes[it].kind == Kind.SRC }.sortedBy { nodes[it].inputId }
    var tick = 0
    /** The marble each piece holds (0: none). */
    val hold = IntArray(nodes.size)
    val rr = IntArray(nodes.size)
    val jam = Array(nodes.size) { IntArray(outs[it].size) }
    private val want = BooleanArray(srcs.size)
    val sunk = IntArray(nodes.size)
    var emitted = 0
    var blocked = 0
    var skips = 0
    val emittedBy = IntArray(maxOf(rates.size, (srcs.maxOfOrNull { nodes[it].inputId } ?: -1) + 1))
    private var nextId = 1

    /** This pulse: pieces (and inputs) whose marble couldn't move on, splitters that skipped. */
    val waiting = BooleanArray(nodes.size)
    val skipped = BooleanArray(nodes.size)
    /** This pulse: marbles left waiting on belts. */
    var beltWaiting = 0
    /**
     * Where each marble went this pulse, as (marble, edge, from, to): positions along the edge's line, 0 its first
     * piece, path.size + 1 its last; edge -1 means it stayed in piece `from`.
     */
    val moves = ArrayList<IntArray>()

    private fun due(k: Int, tk: Int): Boolean {
        val r = rates.getOrNull(k) ?: return false
        return (tk.toLong() * r.n) / r.d > ((tk - 1).toLong() * r.n) / r.d
    }

    private fun isOut(i: Int) = nodes[i].kind == Kind.OUT

    fun step() {
        val tk = ++tick
        moves.clear(); waiting.fill(false); skipped.fill(false); beltWaiting = 0
        srcs.forEachIndexed { k, si -> if (due(nodes[si].inputId, tk)) want[k] = true }
        // what each holder offers: an edge, or null
        val offer = arrayOfNulls<Edge>(nodes.size)
        val skip = BooleanArray(nodes.size)
        srcs.forEachIndexed { k, si -> if (want[k]) offer[si] = outs[si].firstOrNull() }
        for (i in nodes.indices) {
            if (hold[i] == 0) continue
            val os = outs[i]
            if (os.isEmpty()) continue
            if (nodes[i].kind == Kind.SPLIT) {
                val k = os.size
                val s0 = rr[i] % k
                var e = os[s0]
                if (jam[i][s0] >= patience) for (d in 1 until k) {
                    val c = os[(s0 + d) % k]
                    if (isOut(c.to) || hold[c.to] == 0 || c.queue.size < c.cap) { e = c; skip[i] = true; break }
                }
                offer[i] = e
            } else offer[i] = os[0]
        }
        // the marble at the far end of each edge: its queue's first, or a marble passing straight through
        fun offers(e: Edge) = e.queue.isNotEmpty() || offer[e.from] === e
        // each converger picks one edge, in fair turns
        val chosen = IntArray(nodes.size) { -1 }
        for (m in nodes.indices) {
            if (nodes[m].kind != Kind.MERGE) continue
            val es = ins[m]; val k = es.size
            for (d in 0 until k) { val e = es[(rr[m] + d) % k]; if (offers(e)) { chosen[m] = e.id; break } }
        }
        // the moves that can all happen together: start from all of them and drop those that can't be
        val moving = BooleanArray(nodes.size) { offer[it] != null }
        val leaves = BooleanArray(edges.size) { offers(edges[it]) }
        var changed = true
        while (changed) {
            changed = false
            for (e in edges) if (leaves[e.id]) {
                val t = e.to
                val ok = isOut(t) || ((nodes[t].kind != Kind.MERGE || chosen[t] == e.id) && (hold[t] == 0 || moving[t]))
                if (!ok) { leaves[e.id] = false; changed = true }
            }
            for (i in nodes.indices) if (moving[i]) {
                val e = offer[i]!!
                val ok = if (e.queue.isEmpty()) leaves[e.id] || e.cap > 0 else e.queue.size - (if (leaves[e.id]) 1 else 0) < e.cap
                if (!ok) { moving[i] = false; changed = true }
            }
        }
        val end = { e: Edge -> e.path.size + 1 }
        val queued = IntArray(edges.size) { edges[it].queue.size }
        val arriving = IntArray(nodes.size)
        // queues first: their heads move on, the rest close up behind
        for (e in edges) {
            if (e.queue.isEmpty()) continue
            val n0 = e.queue.size
            if (leaves[e.id]) {
                val id = e.queue.removeFirst()
                moves += intArrayOf(id, e.id, e.path.size, end(e))
                if (isOut(e.to)) sunk[e.to]++ else arriving[e.to] = id
                if (nodes[e.to].kind == Kind.MERGE) rr[e.to] = ins[e.to].indexOf(e) + 1
            }
            e.queue.forEachIndexed { q, id ->
                val was = e.path.size - q - (if (leaves[e.id]) 1 else 0)
                moves += intArrayOf(id, e.id, was, e.path.size - q)
            }
            if (!leaves[e.id]) beltWaiting += n0
        }
        for (i in nodes.indices) {
            val e = offer[i] ?: continue
            if (!moving[i]) {
                waiting[i] = true
                if (nodes[i].kind == Kind.SRC) blocked++
                if (nodes[i].kind == Kind.SPLIT && !skip[i]) jam[i][rr[i] % outs[i].size]++
                if (hold[i] != 0) moves += intArrayOf(hold[i], -1, i, i)
                continue
            }
            val id = if (nodes[i].kind == Kind.SRC) {
                val k = srcs.indexOf(i); want[k] = false; emitted++; emittedBy[nodes[i].inputId]++; nextId++
            } else hold[i].also { hold[i] = 0 }
            if (nodes[i].kind == Kind.SPLIT) {
                val k = outs[i].indexOf(e); jam[i][k] = 0; rr[i] = k + 1
                if (skip[i]) { skips++; skipped[i] = true }
            }
            val through = queued[e.id] == 0 && leaves[e.id]
            if (through) {
                if (nodes[e.to].kind == Kind.MERGE) rr[e.to] = ins[e.to].indexOf(e) + 1
                if (isOut(e.to)) sunk[e.to]++ else arriving[e.to] = id
                moves += intArrayOf(id, e.id, 0, end(e))
            } else {
                // onto the belt, behind whatever waits there
                moves += intArrayOf(id, e.id, 0, e.path.size - e.queue.size)
                e.queue.addLast(id)
            }
        }
        for (i in nodes.indices) if (hold[i] != 0 && offer[i] == null) moves += intArrayOf(hold[i], -1, i, i)
        for (i in nodes.indices) if (arriving[i] != 0) hold[i] = arriving[i]
    }

    fun snap() = Snapshot(tick, emitted, blocked, skips, sunk.copyOf(), emittedBy.copyOf())

    private val schedule: Long = rates.fold(1L) { a, r -> lcm(a, r.d.toLong()) }

    fun stateKey(): Long {
        var h = -0x340d631b7bdddcdbL
        fun mix(v: Long) { h = (h xor v) * 0x100000001b3L; h = h xor (h ushr 29) }
        mix(tick % schedule)
        for (i in nodes.indices) {
            mix(if (hold[i] != 0) 1 else 0)
            val k = when (nodes[i].kind) { Kind.SPLIT -> outs[i].size; Kind.MERGE -> ins[i].size; else -> 0 }
            if (k > 0) mix((rr[i] % k).toLong())
            jam[i].forEach { mix(minOf(it, if (patience == NEVER) 0 else patience).toLong()) }
        }
        for (e in edges) mix(e.queue.size.toLong())
        want.forEach { mix(if (it) 1 else 0) }
        return h
    }
}

/** A way to run the pulse model: belts bare or buffered, and the splitters' patience. */
data class Pulse(val buffered: Boolean, val patience: Int, val door: Boolean = false) {
    fun sim(g: Graph, level: Level) = PulseSim(g, level, patience, buffered, door)
}

fun pulseCheck(g: Graph, level: Level, p: Pulse): Verdict {
    val sol = solve(g, level)
    val s = p.sim(g, level)
    var w0: Snapshot? = null
    for (t in 1..CHECK_TICKS) { s.step(); if (t == WARM_TICKS) w0 = s.snap() }
    return judge(g, level, sol, w0, s.snap())
}

fun pulseCycle(g: Graph, level: Level, p: Pulse, maxTicks: Int = 20_000): Cycle? {
    val s = p.sim(g, level)
    val seen = HashMap<Long, Int>()
    seen[s.stateKey()] = 0
    while (s.tick <= maxTicks) {
        s.step()
        val prev = seen.put(s.stateKey(), s.tick)
        if (prev != null) return Cycle(prev, s.tick - prev)
    }
    return null
}

/** As [com.schwii.divvyrune.engine.flowOf]: the share of marble-pulses spent waiting over one loop. */
fun pulseFlow(g: Graph, level: Level, cycle: Cycle, p: Pulse): Flow {
    val s = p.sim(g, level)
    while (s.tick < cycle.start) s.step()
    var waiting = 0; var marbles = 0
    repeat(cycle.length) {
        s.step()
        g.nodes.indices.forEach { i -> if (s.hold[i] != 0) marbles++; if (s.waiting[i]) waiting++ }
        marbles += s.srcs.count { s.waiting[it] } + s.edges.sumOf { it.queue.size }
        waiting += s.beltWaiting
    }
    return Flow(waiting, marbles)
}

private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
private fun lcm(a: Long, b: Long) = a / gcd(a, b) * b
