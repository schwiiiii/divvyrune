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
    /**
     * With a [SpeedRule]: how many cells a tick it moves, how far it is from the centre of its cell toward the centre
     * of [next] (0 to 1; the next node, -1 at a dead end), the node it came from, and this tick's path for drawing.
     */
    var speed: Q = Q.ONE
    var f: Q = Q.ZERO
    var next = -1
    var prev = -1
    /** With a [SpeedRule]: where it goes after [next], as far as can be told (a splitter deals in arrival order). */
    var then = -1
    /** The input it came from, and how many cells it has moved since. */
    var src = 0
    var steps = 0
    internal var since: Q = Q.ZERO
    val track = ArrayList<Seg>()
    /** When the sim traces paths ([Sim.paths]): every route it has taken through a cell ([route]), once each, in order. */
    val path = LinkedHashSet<Long>()
    /** The node it came into its current cell from (-1: it started there). */
    internal var came = -1
    internal fun went(paths: Boolean, a: Int, b: Int, out: Boolean) {
        if (paths) { path += route(came, a, b); if (out) path += route(a, b, -1) }
        came = a
    }
}

/** A marble's way through [node]: in from [prev], out to [next] (-1 for none: it started there, or left the build there). */
fun route(prev: Int, node: Int, next: Int): Long = ((prev + 1L) shl 42) or (node.toLong() shl 21) or (next + 1L)
fun routePrev(r: Long) = (r ushr 42).toInt() - 1
fun routeNode(r: Long) = ((r ushr 21) and 0x1fffff).toInt()
fun routeNext(r: Long) = (r and 0x1fffff).toInt() - 1

/**
 * Part of a marble's path this tick: from time [t] (0 to 1 through the tick) it heads from [node] (having come from
 * [prev], -1 for none) toward [next] (-1: it rests; [Kind.OUT]: it leaves), [f] of the way there, at [speed] cells a
 * tick. A marble that left the build ends with a part whose [next] is -2.
 */
class Seg(val t: Float, val prev: Int, val node: Int, val next: Int, val f: Float, val speed: Float) {
    /** How far along at time [at]. */
    fun along(at: Float) = (f + speed * (at - t)).coerceIn(0f, 1f)
}

/**
 * A sound lab experiment: marbles change speed leaving splitters and convergers by the piece's ratio. [split] and
 * [join] are -1 (slower: × 1/exits, × 1/inputs), 1 (faster: × exits, × inputs) or 0 (no change); speeds multiply
 * along the path, held between 1/[slowest] and [fastest] cells a tick. A marble moves [Item.speed] cells a tick, so
 * it may cross several cells in one tick or take several ticks over one.
 */
data class SpeedRule(val split: Int, val join: Int, val slowest: Int = 8, val fastest: Int = 8) {
    val on get() = split != 0 || join != 0
    internal val min = Q.of(1, slowest.toLong().coerceAtLeast(1))
    internal val max = Q.of(fastest.toLong().coerceAtLeast(1))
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

private val HALF = Q.of(1, 2)

/** Marble [id] moved from node [from] to node [to] this tick, setting off [at] of the way through it (with a [SpeedRule]). */
class Hop(val id: Int, val from: Int, val to: Int, val at: Float = 0f)

/** A marble leaving the build this tick, for the fade-out animation. */
class Ghost(val id: Int, val from: Int, val to: Int, val item: Item?, val at: Float = 0f)

/**
 * Marble [id] crossing from node [from]'s cell into node [to]'s this tick, [at] of the way through it: the moment it
 * leaves one piece and enters the next (halfway between their centres, where the drawn marble passes the edge).
 * [item] is null for a marble that went straight from an input to a way out.
 */
class Cross(val id: Int, val from: Int, val to: Int, val at: Float, val item: Item?)

/** Counters a measuring window is taken from: [emittedBy] per input, [sunk] per node. */
class Snapshot(val tick: Int, val emitted: Int, val sunk: IntArray, val emittedBy: IntArray = IntArray(0))

/**
 * The tick simulation. Every tick every marble moves one cell on, and a cell holds any number of them, so nothing ever
 * waits: a splitter deals the marbles that reach it in strict turns (several at once when several arrive together), a
 * converger passes on all it gets, and marbles that meet travel on together. Rates are exact by construction; the
 * layout sets only the rhythm, where marbles meet and when they leave. Nodes run in board order, so results never
 * depend on placement order.
 */
class Sim(private val g: Graph, val rates: List<Frac>, val speeds: SpeedRule? = null) {
    /** A single input sending one marble every [t] ticks. */
    constructor(g: Graph, t: Int) : this(g, listOf(Frac(1, t)))
    constructor(g: Graph, level: Level, speeds: SpeedRule? = null) : this(g, level.inputs, speeds)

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
    /** This tick: marbles crossing from one cell into the next, in time order (ties in board order). */
    val crossings = ArrayList<Cross>()
    /** Per input (by input number): marbles sent. */
    val emittedBy = IntArray(maxOf(rates.size, (srcs.maxOfOrNull { n[it].id } ?: -1) + 1))
    /** The most marbles one cell has held. */
    var deepest = 0
    /** Whether marbles keep their paths ([Item.path]), for drawing: live play, not Check. */
    var paths = false
    private var nextId = 1

    /** Input [k] is due a marble this tick when its running total, rate × ticks, passes a whole number. */
    private fun due(k: Int, tk: Int): Boolean {
        val r = rates.getOrNull(k) ?: return false
        return (tk.toLong() * r.n) / r.d > ((tk - 1).toLong() * r.n) / r.d
    }

    /** With a [SpeedRule]: marbles that reached a way out this tick (their paths, for drawing). */
    val gone = ArrayList<Item>()

    fun step() {
        val r = speeds
        if (r != null && r.on) { speedStep(r); return }
        val tk = ++tick
        hops.clear(); crossings.clear()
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
            it.steps++
            val m = n[j]
            it.went(paths, it.pf, j, m.kind == Kind.OUT)
            m.pass++
            crossings += Cross(it.id, it.pf, j, 0.5f, it)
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
            if (m.kind == Kind.OUT) { m.sunk++; gh += Ghost(id, si, j, null); crossings += Cross(id, si, j, 0.5f, null) }
            else { val it = Item(id, si, tk).also { it.src = k; it.steps = 1; it.went(paths, si, j, false) }; m.items += it; hops += Hop(id, si, j); crossings += Cross(id, si, j, 0.5f, it) }
        }
        ghosts = gh
        for (s in n) { if (s.items.size > s.most) s.most = s.items.size; if (s.items.size > deepest) deepest = s.items.size }
    }

    /**
     * One tick with marbles at their own speeds. Every marble moves on through the tick; each reaching a cell's centre
     * at the same moment is taken in board order of where it came from. A marble picks its way on as it reaches a
     * centre (a splitter deals in turns, in the order they arrive) and takes its new speed there.
     */
    private fun speedStep(r: SpeedRule) {
        val tk = ++tick
        hops.clear(); gone.clear(); crossings.clear()
        val gh = ArrayList<Ghost>()
        val cross = ArrayList<Pair<Q, Cross>>()
        // passing the edge between [from] and its next cell at [t], if that's within this tick
        fun edge(it: Item, from: Int, t: Q) { if (t <= Q.ONE) cross += t to Cross(it.id, from, it.next, t.toDouble().toFloat(), it) }
        fun setOff(it: Item, from: Int, t: Q) {
            val to = it.next
            it.went(paths, from, to, n[to].kind == Kind.OUT)   // as it sets off, so a marble leaving has its whole path when it crosses out
            if (n[to].kind == Kind.OUT) gh += Ghost(it.id, from, to, it, t.toDouble().toFloat())
            else hops += Hop(it.id, from, to, t.toDouble().toFloat())
            edge(it, from, t + HALF / it.speed)
        }
        for (si in srcs) {
            val sn = n[si]
            val k = sn.id
            if (!due(k, tk) || sn.succ.isEmpty()) continue
            emitted++; emittedBy[k]++
            sn.items += Item(nextId++, si, tk).also { it.next = sn.succ[0]; it.src = k }
        }
        class Ev(val t: Q, val from: Int, val seq: Int, val item: Item)
        val queue = java.util.PriorityQueue(compareBy<Ev>({ it.t }, { it.from }, { it.seq }))
        var seq = 0
        n.forEachIndexed { i, s ->
            for (it in s.items) {
                it.since = Q.ZERO
                it.track.clear(); it.track += Seg(0f, it.prev, i, it.next, it.f.toDouble().toFloat(), it.speed.toDouble().toFloat())
                if (it.next < 0) continue
                if (it.f.isZero) setOff(it, i, Q.ZERO)
                else if (it.f < HALF) edge(it, i, (HALF - it.f) / it.speed)
                queue += Ev((Q.ONE - it.f) / it.speed, i, seq++, it)
            }
        }
        while (queue.isNotEmpty() && queue.peek().t <= Q.ONE) {
            val e = queue.poll()
            val it = e.item
            val a = e.from
            val b = it.next
            n[a].items.remove(it)
            val m = n[b]
            m.pass++
            it.mt = tk
            it.steps++
            val tf = e.t.toDouble().toFloat()
            if (m.kind == Kind.OUT) { m.sunk++; gone += it; it.track += Seg(tf, a, b, -2, 0f, 0f); continue }
            it.prev = a; it.pf = a; it.f = Q.ZERO; it.since = e.t
            m.items += it
            if (m.succ.isEmpty()) it.next = -1 else {
                it.next = if (m.kind == Kind.SPLIT) m.succ[m.rr++ % m.succ.size] else m.succ[0]
                val ways = when (m.kind) { Kind.SPLIT -> m.succ.size; Kind.MERGE -> m.pred.size; else -> 1 }
                val dir = when (m.kind) { Kind.SPLIT -> r.split; Kind.MERGE -> r.join; else -> 0 }
                if (ways > 1 && dir != 0) {
                    val v = if (dir > 0) it.speed * Q.of(ways.toLong()) else it.speed / Q.of(ways.toLong())
                    it.speed = if (v < r.min) r.min else if (v > r.max) r.max else v
                }
            }
            it.track += Seg(tf, a, b, it.next, 0f, it.speed.toDouble().toFloat())
            if (it.next >= 0 && e.t < Q.ONE) { setOff(it, b, e.t); queue += Ev(e.t + Q.ONE / it.speed, b, seq++, it) }
        }
        for (s in n) for (it in s.items) if (it.next >= 0) it.f = it.f + it.speed * (Q.ONE - it.since)
        // where each marble on its way goes after: a splitter deals in the order they'll arrive (ties in board order)
        val heading = HashMap<Int, MutableList<Triple<Q, Int, Item>>>()
        n.forEachIndexed { i, s -> for (it in s.items) if (it.next >= 0) heading.getOrPut(it.next) { ArrayList() } += Triple((Q.ONE - it.f) / it.speed, i, it) }
        for ((j, list) in heading) {
            val m = n[j]
            if (m.kind == Kind.OUT || m.succ.isEmpty()) { list.forEach { it.third.then = -1 }; continue }
            if (m.kind != Kind.SPLIT) { list.forEach { it.third.then = m.succ[0] }; continue }
            list.sortedWith(compareBy({ it.first }, { it.second })).forEachIndexed { r, (_, _, it) -> it.then = m.succ[(m.rr + r) % m.succ.size] }
        }
        ghosts = gh
        cross.sortedWith(compareBy({ it.first }, { it.second.from })).mapTo(crossings) { it.second }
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
            if (speeds?.on == true) for (it in s.items) { mix(it.speed.hashCode().toLong()); mix(it.f.hashCode().toLong()); mix(it.next.toLong()) }
            if (s.kind == Kind.SPLIT && s.succ.isNotEmpty()) mix((s.rr % s.succ.size).toLong())
        }
        return h
    }

    fun snap() = Snapshot(tick, emitted, IntArray(n.size) { n[it].sunk }, emittedBy.copyOf())

    /** A copy that goes on exactly as this one would: the same marbles (same numbers) in the same places and turns. */
    fun copy(): Sim = Sim(g, rates, speeds).also { c ->
        c.tick = tick; c.emitted = emitted; c.deepest = deepest; c.nextId = nextId; c.paths = paths
        emittedBy.copyInto(c.emittedBy)
        val made = HashMap<Item, Item>()
        fun dup(it: Item): Item = made.getOrPut(it) {
            Item(it.id, it.pf, it.mt).also { d ->
                d.curIn = it.curIn; d.prevIn = it.prevIn; d.at = it.at; d.speed = it.speed; d.f = it.f; d.next = it.next
                d.prev = it.prev; d.then = it.then; d.src = it.src; d.steps = it.steps; d.since = it.since; d.track += it.track
                d.came = it.came; d.path += it.path
            }
        }
        n.forEachIndexed { i, s -> val d = c.n[i]; d.rr = s.rr; d.pass = s.pass; d.sunk = s.sunk; d.most = s.most; s.items.mapTo(d.items, ::dup) }
        c.ghosts = ghosts.map { Ghost(it.id, it.from, it.to, it.item?.let(::dup), it.at) }
        c.hops += hops
        crossings.mapTo(c.crossings) { Cross(it.id, it.from, it.to, it.at, it.item?.let(::dup)) }
        gone.mapTo(c.gone, ::dup)
    }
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

    /** This finder as it stands, watching [other] (a [Sim.copy] of its sim) from here on. */
    fun copy(other: Sim) = CycleFinder(other, maxTicks).also { it.seen += seen; it.cycle = cycle }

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
