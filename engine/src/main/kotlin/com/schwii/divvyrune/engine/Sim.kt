package com.schwii.divvyrune.engine

const val CHECK_TICKS = 3000
const val WARM_TICKS = 600

/**
 * A marble. [pf] is the node it was in at the start of this tick, [mt] the tick it last moved.
 * [curIn] / [prevIn] are the sides it entered its current and previous cell from (NONE for the centre), kept for
 * drawing it along the curved channels.
 */
class Item(val id: Int, var pf: Int, var mt: Int) {
    var curIn = NONE
    var prevIn = NONE
    var at = NONE
}

/** A node in the sim: the marbles in it, first arrived first, and a splitter's or converger's turn. */
class SimNode(val kind: Kind, val id: Int, val succ: List<Int>, val pred: List<Int>) {
    val items = ArrayList<Item>()
    var rr = 0
    /** Marbles that have entered it, and (for a way out) left the build by it. */
    var pass = 0
    var sunk = 0
    /** The most marbles it has held at once. */
    var most = 0
}

/** Marble [id] moved from node [from] to node [to] this tick. */
class Hop(val id: Int, val from: Int, val to: Int)

/** A marble leaving the build this tick, for the fade-out animation. */
class Ghost(val id: Int, val from: Int, val to: Int, val item: Item?)

/** Counters a measuring window is taken from: [emittedBy] per input, [sunk] per node. */
class Snapshot(val tick: Int, val emitted: Int, val sunk: IntArray, val emittedBy: IntArray = IntArray(0))

/**
 * The tick simulation. Every tick every marble moves one cell on, and a cell holds any number of them, so nothing ever
 * waits: a splitter deals the marbles that reach it in strict turns (several at once when several arrive together), a
 * converger passes on all it gets, and marbles that meet travel on together. Rates are exact by construction; the
 * layout sets only the rhythm, where marbles meet and when they leave. Nodes run in board order, so results never
 * depend on placement order.
 */
class Sim(g: Graph, val rates: List<Frac>) {
    /** A single input sending one marble every [t] ticks. */
    constructor(g: Graph, t: Int) : this(g, listOf(Frac(1, t)))
    constructor(g: Graph, level: Level) : this(g, level.inputs)

    val n = g.nodes.map { SimNode(it.kind, if (it.kind == Kind.SRC) it.inputId else it.id, it.succ, it.pred) }
    /** The input nodes, in input order; [src] is the first, or -1. */
    val srcs = n.indices.filter { n[it].kind == Kind.SRC }.sortedBy { n[it].id }
    val src = srcs.firstOrNull() ?: -1
    var tick = 0
    var emitted = 0
    /** This tick: marbles leaving the build ([Ghost.item] null for one that went straight from an input). */
    var ghosts = listOf<Ghost>()
    /** This tick: marbles that moved from one node to the next, marbles appearing from an input included. */
    val hops = ArrayList<Hop>()
    /** Per input (by input number): marbles sent. */
    val emittedBy = IntArray(maxOf(rates.size, (srcs.maxOfOrNull { n[it].id } ?: -1) + 1))
    /** The most marbles one cell has held. */
    var deepest = 0
    private var nextId = 1

    /** Input [k] is due a marble this tick when its running total, rate × ticks, passes a whole number. */
    private fun due(k: Int, tk: Int): Boolean {
        val r = rates.getOrNull(k) ?: return false
        return (tk.toLong() * r.n) / r.d > ((tk - 1).toLong() * r.n) / r.d
    }

    fun step() {
        val tk = ++tick
        hops.clear()
        val gh = ArrayList<Ghost>()
        // where every marble goes: a splitter deals in turns, everything else has one way on
        val moves = ArrayList<Pair<Item, Int>>()
        n.forEachIndexed { i, s ->
            if (s.kind == Kind.OUT || s.succ.isEmpty()) return@forEachIndexed
            for (it in s.items) { it.pf = i; moves += it to if (s.kind == Kind.SPLIT) s.succ[s.rr++ % s.succ.size] else s.succ[0] }
        }
        n.forEach { if (it.kind != Kind.OUT && it.succ.isNotEmpty()) it.items.clear() }
        for ((it, j) in moves) {
            it.mt = tk
            val m = n[j]
            m.pass++
            if (m.kind == Kind.OUT) { gh += Ghost(it.id, it.pf, j, it); m.sunk++ }
            else { m.items += it; hops += Hop(it.id, it.pf, j) }
        }
        for (si in srcs) {
            val sn = n[si]
            val k = sn.id
            if (!due(k, tk) || sn.succ.isEmpty()) continue
            val j = sn.succ[0]
            val m = n[j]
            emitted++; emittedBy[k]++; m.pass++
            val id = nextId++
            if (m.kind == Kind.OUT) { m.sunk++; gh += Ghost(id, si, j, null) }
            else { m.items += Item(id, si, tk); hops += Hop(id, si, j) }
        }
        ghosts = gh
        for (s in n) { if (s.items.size > s.most) s.most = s.items.size; if (s.items.size > deepest) deepest = s.items.size }
    }

    /** The inputs' schedules repeat together every this many ticks. */
    private val schedule: Long = rates.fold(1L) { a, r -> lcm(a, r.d.toLong()) }

    /**
     * A 64-bit fingerprint of everything that decides the next ticks: how many marbles each cell holds, each
     * splitter's and converger's turn, and where the inputs' schedules stand. Marble numbers and animation don't count.
     */
    fun stateKey(): Long {
        var h = -0x340d631b7bdddcdbL
        fun mix(v: Long) { h = (h xor v) * 0x100000001b3L; h = h xor (h ushr 29) }
        mix(tick % schedule)
        n.forEach { s ->
            mix(s.items.size.toLong())
            if (s.kind == Kind.SPLIT && s.succ.isNotEmpty()) mix((s.rr % s.succ.size).toLong())
        }
        return h
    }

    fun snap() = Snapshot(tick, emitted, IntArray(n.size) { n[it].sunk }, emittedBy.copyOf())
}

/** A build's repeating loop: after settling for [start] ticks, the whole board repeats every [length] ticks. */
data class Cycle(val start: Int, val length: Int) {
    /** Where [tick] falls in the loop, from 1 to [length]; null while the build is still settling. */
    fun step(tick: Int): Int? = if (tick < start) null else (tick - start) % length + 1
}

/**
 * Watches a [Sim] tick by tick and finds its loop: the first time a whole board state comes round again. A state is
 * everything that decides what happens next (see [Sim.stateKey]); watching stops after [maxTicks].
 */
class CycleFinder(private val sim: Sim, private val maxTicks: Int = MAX_CYCLE_TICKS) {
    private val seen = HashMap<Long, Int>()
    var cycle: Cycle? = null; private set

    /** Call after each step (and once before the first). */
    fun observe() {
        if (cycle != null || sim.tick > maxTicks) return
        val prev = seen.put(sim.stateKey(), sim.tick)
        if (prev != null) { cycle = Cycle(prev, sim.tick - prev); seen.clear() }
    }
}

/** How long cycle finding watches before giving up. */
const val MAX_CYCLE_TICKS = 20_000

/** Runs [level]'s build until its loop shows, or [maxTicks] pass. */
fun findCycle(g: Graph, level: Level, maxTicks: Int = MAX_CYCLE_TICKS): Cycle? {
    val s = Sim(g, level)
    val f = CycleFinder(s, maxTicks)
    f.observe()
    while (f.cycle == null && s.tick <= maxTicks) { s.step(); f.observe() }
    return f.cycle
}

private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
private fun lcm(a: Long, b: Long) = a / gcd(a, b) * b
