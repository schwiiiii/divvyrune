package com.schwii.divvyrune.engine

import java.util.Locale
import kotlin.math.abs

class Row(val id: Int, val exact: Q, val target: Q?, val measured: Double, val ok: Boolean)

class Verdict(val solved: Boolean, val reasons: List<String>, val rows: List<Row>)

private fun f3(x: Double) = String.format(Locale.ROOT, "%.3f", x)

/**
 * Which way out each final output takes: a node index per output, -1 where none fits. Outputs ask for rates, not
 * sides, so the ways out are matched to them: as many exact rates as possible, then as many outputs served as
 * possible, then the nearest rates; ties go to the ways out in board order. Without an exact solve they're taken in
 * order. Ways out left over carry the rest.
 */
fun assignOutputs(g: Graph, level: Level, sol: Solution): IntArray {
    val exits = g.exits
    val ids = level.out.indices.toList()
    val best = IntArray(level.out.size) { -1 }
    if (exits.isEmpty()) return best
    if (!sol.ok || exits.size > 6) { ids.zip(exits).forEach { (id, e) -> best[id] = e }; return best }
    var bestKey: Triple<Int, Int, Double>? = null
    val cur = IntArray(level.out.size) { -1 }
    fun score(): Triple<Int, Int, Double> {
        var exact = 0; var served = 0; var off = 0.0
        ids.forEach { id ->
            val e = cur[id]; if (e < 0) return@forEach
            served++
            val tg = level.out[id]
            if (tg == null || sol.flow[e] == tg.q) exact++ else off += kotlin.math.abs(sol.flow[e].toDouble() - tg.q.toDouble())
        }
        return Triple(exact, served, -off)
    }
    fun better(a: Triple<Int, Int, Double>, b: Triple<Int, Int, Double>?) = b == null ||
        a.first > b.first || (a.first == b.first && (a.second > b.second || (a.second == b.second && a.third > b.third + 1e-12)))
    fun search(k: Int, used: Set<Int>) {
        if (k == ids.size) { val sc = score(); if (better(sc, bestKey)) { bestKey = sc; cur.copyInto(best) }; return }
        for (e in exits) if (e !in used) { cur[k] = e; search(k + 1, used + e) }
        cur[k] = -1; search(k + 1, used)
    }
    search(0, emptySet())
    return best
}

/** The Check verdict. [w0] / [w1] bound the measuring window; without them only the structure is judged. */
fun judge(g: Graph, level: Level, sol: Solution, w0: Snapshot? = null, w1: Snapshot? = null): Verdict {
    val reasons = mutableListOf<String>()
    val rows = mutableListOf<Row>()
    val n = g.nodes
    level.inputs.indices.forEach { k ->
        if (n.none { it.kind == Kind.SRC && it.inputId == k }) reasons += if (level.inputs.size == 1) "Place the input." else "Place input ${k + 1}."
    }
    if (g.errCount > 0) reasons += "${g.errCount} ${if (g.errCount == 1) "piece needs" else "pieces need"} fixing (outlined in red). Tap one to see why."
    if (reasons.isNotEmpty()) return Verdict(false, reasons, rows)
    if (!sol.ok) return Verdict(false, listOf(sol.why), rows)
    val window = if (w1 != null && w0 != null) w1.tick - w0.tick else 0
    // measured shares may stray this far from their targets: a hundredth of what the inputs send
    val tolerance = 0.01 * level.totalInput.toDouble()
    val assigned = assignOutputs(g, level, sol)
    level.out.forEachIndexed { id, tg ->
        val i = assigned[id]
        if (i < 0) {
            if (tg != null || level.anyRate) reasons += "Output ${LETTERS[id]} has no belt leaving the build. Lead one out to a free side."
            return@forEachIndexed
        }
        val exact = sol.flow[i]
        val target = tg?.q
        val measured = if (window > 0) (w1!!.sunk[i] - w0!!.sunk[i]).toDouble() / window else Double.NaN
        val exactOk = if (level.anyRate) exact > Q.ZERO else target == null || exact == target
        val measOk = target == null || abs(measured - target.toDouble()) <= tolerance
        rows += Row(id, exact, target, measured, exactOk && measOk)
        if (!exactOk && level.anyRate) reasons += "Output ${LETTERS[id]} gets no marbles."
        else if (target != null && !exactOk) reasons += "Output ${LETTERS[id]} gets $exact per tick. It needs $target."
        else if (target != null && !measOk) reasons += "Output ${LETTERS[id]} measured ${f3(measured)} against $target."
    }
    val rest = g.exits.count { it !in assigned }
    if (level.anyRate && rest > 0) reasons += "${g.exits.size} belts leave the build; this one takes ${level.out.size}. Close the other ${if (rest == 1) "way" else "ways"} out."
    else if (rest > 1) reasons += "$rest belts leave the build with what no output needs. Join them with a converger: the rest leaves on one side."
    if (!level.lesson && n.filter { it.kind != Kind.SRC && it.kind != Kind.OUT && it.kind != Kind.BLOCK }.map { it.cell }.distinct().size == 1) reasons += "A machine needs at least two pieces."
    lineUpReason(g, level)?.let { reasons += it }
    return Verdict(reasons.isEmpty(), reasons, rows)
}

/**
 * Each way out's share of the marbles leaving the build: from [left], the marbles each node let out over one whole
 * loop, or, without it (a build that never repeats), from the exact solve, as a share of what the inputs send.
 */
fun exitRatios(g: Graph, level: Level, sol: Solution, left: IntArray?): Map<Int, Q> {
    if (left != null) {
        val total = g.exits.sumOf { left[it].toLong() }
        return g.exits.associateWith { if (total == 0L) Q.ZERO else Q.of(left[it].toLong(), total) }
    }
    if (!sol.ok || level.totalInput.isZero) return g.exits.associateWith { Q.ZERO }
    return g.exits.associateWith { sol.flow[it] / level.totalInput }
}

/**
 * The verdict when a build's shares lock: each output's counted share ([left]: the marbles each node let out over one
 * whole loop; null for a build that never repeats, judged on the exact solve) against its target's share of what
 * the inputs send. Rows carry shares, not rates.
 */
fun judgeCount(g: Graph, level: Level, sol: Solution, left: IntArray?): Verdict {
    val pre = judge(g, level, sol)
    if (pre.reasons.isNotEmpty() && (pre.rows.isEmpty() || !sol.ok)) return pre
    val reasons = mutableListOf<String>()
    val rows = mutableListOf<Row>()
    val total = level.totalInput
    val ratio = exitRatios(g, level, sol, left)
    val assigned = assignOutputs(g, level, sol)
    level.out.forEachIndexed { id, tg ->
        val i = assigned[id]
        if (i < 0) {
            if (tg != null || level.anyRate) reasons += "Output ${LETTERS[id]} has no belt leaving the build. Lead one out to a free side."
            return@forEachIndexed
        }
        val got = ratio[i] ?: Q.ZERO
        val want = tg?.q?.div(total)
        val ok = if (level.anyRate) got > Q.ZERO else want == null || got == want
        rows += Row(id, got, want, got.toDouble(), ok)
        if (!ok) reasons += if (level.anyRate) "Output ${LETTERS[id]} gets no marbles." else "Output ${LETTERS[id]} gets $got of the marbles. It needs $want."
    }
    if (left == null && g.exits.fold(Q.ZERO) { a, e -> a + sol.flow[e] } != total) reasons += "Marbles pile up inside the build: some never leave."
    val rest = g.exits.count { it !in assigned }
    if (level.anyRate && rest > 0) reasons += "${g.exits.size} belts leave the build; this one takes ${level.out.size}. Close the other ${if (rest == 1) "way" else "ways"} out."
    else if (rest > 1) reasons += "$rest belts leave the build with what no output needs. Join them with a converger: the rest leaves on one side."
    if (!level.lesson && g.nodes.filter { it.kind != Kind.SRC && it.kind != Kind.OUT && it.kind != Kind.BLOCK }.map { it.cell }.distinct().size == 1) reasons += "A machine needs at least two pieces."
    lineUpReason(g, level)?.let { reasons += it }
    return Verdict(reasons.isEmpty(), reasons, rows)
}

/** For a level that asks its ports to line up ([Level.lineUp]): why they don't, or null. */
private fun lineUpReason(g: Graph, level: Level): String? =
    if (level.lineUp && portAxes(g) == null) "Line the ways in and out up across the middle: left and right on one row, top and bottom in one column." else null

/** Runs the full Check: exact solve plus CHECK_TICKS of simulation measured after WARM_TICKS. */
fun check(g: Graph, level: Level): Verdict {
    val sol = solve(g, level)
    val pre = judge(g, level, sol)
    if (pre.reasons.isNotEmpty() && (pre.rows.isEmpty() || !sol.ok)) return pre
    val s = Sim(g, level)
    var w0: Snapshot? = null
    for (t in 1..CHECK_TICKS) { s.step(); if (t == WARM_TICKS) w0 = s.snap() }
    return judge(g, level, sol, w0, s.snap())
}
