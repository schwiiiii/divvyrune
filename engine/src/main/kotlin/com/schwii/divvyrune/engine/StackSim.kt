package com.schwii.divvyrune.engine

/**
 * An experiment, for the belt lab: marbles still move one cell per tick, but a cell holds any number of them.
 *
 * Without [queue], nothing ever waits: every marble moves on every tick, a splitter deals the marbles that reach it in
 * strict turns (several at once if several arrive together), and a converger passes on all it gets. Marbles that meet
 * travel together from then on, so collisions become chords instead of jams.
 *
 * With [queue], belts still hold any number, but a splitter or converger takes one marble a tick: the rest wait,
 * stacked on the belt cell in front of it, and a converger takes from its inputs in fair turns. A piece that can't pass
 * its marble on (only into another piece) keeps it. Inputs hold any number of marbles they couldn't send yet.
 *
 * Marbles in a cell keep their arrival order. Nodes are the graph's, in board order, so results never depend on
 * placement order.
 */
class StackSim(val g: Graph, val rates: List<Frac>, val queue: Boolean = false) : Traffic {
    constructor(g: Graph, level: Level, queue: Boolean = false) : this(g, level.inputs, queue)

    private val nodes = g.nodes
    /** The marbles in each node, first arrived first. An input's are the ones it couldn't send yet. */
    val at = Array(nodes.size) { ArrayDeque<Int>() }
    val rr = IntArray(nodes.size)
    val srcs = nodes.indices.filter { nodes[it].kind == Kind.SRC }.sortedBy { nodes[it].inputId }
    override var tick = 0
    var emitted = 0
    var blocked = 0
    val sunk = IntArray(nodes.size)
    val emittedBy = IntArray(maxOf(rates.size, (srcs.maxOfOrNull { nodes[it].inputId } ?: -1) + 1))
    /** The most marbles any one cell has held. */
    var deepest = 0
    private var nextId = 1

    override val hops = ArrayList<Hop>()
    override var ghosts = listOf<Ghost>()
    override val held = ArrayList<Pair<Int, Int>>()
    val waiting = BooleanArray(nodes.size)

    private fun piece(i: Int) = nodes[i].kind == Kind.SPLIT || nodes[i].kind == Kind.MERGE
    private fun isOut(i: Int) = nodes[i].kind == Kind.OUT

    private fun due(k: Int, tk: Int): Boolean {
        val r = rates.getOrNull(k) ?: return false
        return (tk.toLong() * r.n) / r.d > ((tk - 1).toLong() * r.n) / r.d
    }

    fun step() {
        val tk = ++tick
        hops.clear(); held.clear(); waiting.fill(false)
        val gh = ArrayList<Ghost>()
        for (si in srcs) if (due(nodes[si].inputId, tk)) at[si].addLast(-(nextId++))   // not sent yet: negative ids
        // each move: marble, from, to
        val moves = ArrayList<IntArray>()
        if (!queue) {
            for (i in nodes.indices) {
                if (isOut(i) || at[i].isEmpty() || nodes[i].succ.isEmpty()) continue
                val s = nodes[i].succ
                for (id in at[i]) moves += intArrayOf(id, i, if (nodes[i].kind == Kind.SPLIT) s[rr[i]++ % s.size] else s[0])
            }
        } else {
            // the marble each node offers a piece: belts and inputs their first, pieces theirs (at most one)
            val target = IntArray(nodes.size) { -1 }
            for (i in nodes.indices) {
                if (isOut(i) || at[i].isEmpty() || nodes[i].succ.isEmpty()) continue
                val s = nodes[i].succ
                target[i] = if (nodes[i].kind == Kind.SPLIT) s[rr[i] % s.size] else s[0]
            }
            // each piece takes one: a converger in fair turns
            val chosen = IntArray(nodes.size) { -1 }
            for (p in nodes.indices) {
                if (!piece(p)) continue
                val pr = nodes[p].pred
                for (d in pr.indices) { val q = pr[(rr[p] + d) % pr.size]; if (target[q] == p) { chosen[p] = q; break } }
            }
            // a piece can take one in only if it's empty or its own marble moves on; settle from everyone moving
            val goes = BooleanArray(nodes.size) { target[it] >= 0 }
            var changed = true
            while (changed) {
                changed = false
                for (i in nodes.indices) if (goes[i] && piece(target[i])) {
                    val p = target[i]
                    val ok = chosen[p] == i && (at[p].isEmpty() || goes[p])
                    if (!ok) {
                        // a belt or input still moves its other marbles on; only the first waits
                        goes[i] = false; changed = true
                    }
                }
            }
            for (i in nodes.indices) {
                if (target[i] < 0) continue
                val first = at[i].first()
                if (piece(target[i])) {
                    if (goes[i]) moves += intArrayOf(first, i, target[i])
                    else { waiting[i] = true; held += i to first }
                    // the others in a belt cell or input can't move on either: a piece takes one a tick
                    if (!piece(i)) for (id in at[i].drop(1)) { waiting[i] = true; held += i to id }
                } else {
                    // into a belt or out: everything in a belt cell or input moves; a piece's one marble moves
                    for (id in at[i]) moves += intArrayOf(id, i, target[i])
                }
            }
            for (m in moves) { val i = m[1]; if (nodes[i].kind == Kind.SPLIT) rr[i] = nodes[i].succ.indexOf(m[2]) + 1 }
            for (m in moves) { val p = m[2]; if (nodes[p].kind == Kind.MERGE) rr[p] = nodes[p].pred.indexOf(m[1]) + 1 }
        }
        // apply all at once
        for (m in moves) at[m[1]].remove(m[0])
        for (m in moves) {
            val (raw, from, to) = Triple(m[0], m[1], m[2])
            val fromInput = nodes[from].kind == Kind.SRC
            val id = if (raw < 0) -raw else raw
            if (fromInput) { emitted++; emittedBy[nodes[from].inputId]++ }
            if (isOut(to)) {
                sunk[to]++
                gh += Ghost(id, from, to, if (fromInput) null else Item(id, from, tk))
            } else {
                at[to].addLast(id)
                hops += Hop(id, from, to)
            }
        }
        for (si in srcs) if (at[si].isNotEmpty()) { blocked++; if (si !in held.map { it.first }) { waiting[si] = true; held += si to -1 } }
        for (q in at) if (q.size > deepest) deepest = q.size
        ghosts = gh
    }

    fun snap() = Snapshot(tick, emitted, blocked, 0, sunk.copyOf(), emittedBy.copyOf())

    private val schedule: Long = rates.fold(1L) { a, r -> lcm(a, r.d.toLong()) }

    /** Everything that decides the next ticks: how many marbles each cell holds, each piece's turn, the schedule. */
    fun stateKey(): Long {
        var h = -0x340d631b7bdddcdbL
        fun mix(v: Long) { h = (h xor v) * 0x100000001b3L; h = h xor (h ushr 29) }
        mix(tick % schedule)
        for (i in nodes.indices) {
            mix(at[i].size.toLong())
            val k = when (nodes[i].kind) { Kind.SPLIT -> nodes[i].succ.size; Kind.MERGE -> nodes[i].pred.size; else -> 0 }
            if (k > 0) mix((rr[i] % k).toLong())
        }
        return h
    }
}

/** A pile this deep means marbles arrive faster than a piece takes them: it only grows, and never loops. */
const val OVERFLOW = 200

/** [StackSim]'s loop, as [findCycle] finds today's; null if it doesn't show in [maxTicks] or a pile overflows. */
fun stackCycle(g: Graph, level: Level, queue: Boolean, maxTicks: Int = MAX_CYCLE_TICKS): Cycle? {
    val s = StackSim(g, level, queue)
    val seen = HashMap<Long, Int>()
    seen[s.stateKey()] = 0
    while (s.tick <= maxTicks && s.deepest <= OVERFLOW) {
        s.step()
        val prev = seen.put(s.stateKey(), s.tick)
        if (prev != null) return Cycle(prev, s.tick - prev)
    }
    return null
}

/** Check under [StackSim]: the exact solve plus CHECK_TICKS measured after WARM_TICKS, as [check]. */
fun stackCheck(g: Graph, level: Level, queue: Boolean): Verdict {
    val sol = solve(g, level)
    val pre = judge(g, level, sol)
    if (pre.reasons.isNotEmpty() && (pre.rows.isEmpty() || !sol.ok)) return pre
    val s = StackSim(g, level, queue)
    var w0: Snapshot? = null
    for (t in 1..CHECK_TICKS) { s.step(); if (t == WARM_TICKS) w0 = s.snap() }
    return judge(g, level, sol, w0, s.snap())
}

private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
private fun lcm(a: Long, b: Long) = a / gcd(a, b) * b
