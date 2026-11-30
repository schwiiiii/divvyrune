package com.schwii.divvyrune.solver

import com.schwii.divvyrune.engine.CHECK_TICKS
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Sim
import com.schwii.divvyrune.engine.Tiles
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.check
import com.schwii.divvyrune.engine.encodeGrid
import com.schwii.divvyrune.engine.findCycle
import com.schwii.divvyrune.engine.flowOf
import com.schwii.divvyrune.engine.judge
import com.schwii.divvyrune.engine.metricsOf
import com.schwii.divvyrune.engine.solve
import java.io.File
import kotlin.random.Random

/**
 * The pulse lab's data (an experiment, not part of the app): for every level, many solver networks each laid out
 * several ways, run through today's cell sim and the pulse model ([PulseSim]) at a few splitter patiences, plus
 * tick-by-tick traces of a few builds for side-by-side playback. `gradle :solver:pulseLab` writes args[0].
 */
val VARIANTS = listOf(Pulse(buffered = false, patience = NEVER), Pulse(buffered = false, patience = NEVER, door = true), Pulse(buffered = true, patience = NEVER), Pulse(buffered = true, patience = 1))
/** The variants played back side by side with today's sim (indices into [VARIANTS]). */
val SHOWN = listOf(0, 1, 2)

class Run(val solved: Boolean, val skips: Int, val start: Int, val loop: Int, val flow: Int, val why: String)

class Cand(val net: Int, val tiles: Tiles, val code: String, val pieces: Int, val area: Int, val cell: Run, val pulse: List<Run>)

private fun cellRun(g: Graph, level: Level): Run {
    val v = check(g, level)
    val c = findCycle(g, level)
    return Run(v.solved && v.skips == 0, v.skips, c?.start ?: -1, c?.length ?: -1, c?.let { flowOf(g, level, it).score } ?: -1, v.reasons.firstOrNull() ?: "")
}

private fun pulseRun(g: Graph, level: Level, p: Pulse): Run {
    val v = pulseCheck(g, level, p)
    val c = pulseCycle(g, level, p)
    return Run(v.solved && v.skips == 0, v.skips, c?.start ?: -1, c?.length ?: -1, c?.let { pulseFlow(g, level, it, p).score } ?: -1, v.reasons.firstOrNull() ?: "")
}

/** Right shares exactly and no broken pieces: what Check judges before it runs anything. */
private fun sound(g: Graph, level: Level): Boolean {
    if (g.errCount > 0) return false
    val sol = solve(g, level)
    if (!sol.ok) return false
    return judge(g, level, sol).reasons.none { "measured" !in it }
}

fun candidates(level: Level, seed: Long, nets: Int = 30, layouts: Int = 4): List<Cand> {
    val rnd = Random(seed)
    val out = ArrayList<Cand>()
    val seen = HashSet<String>()
    var made = 0; var tries = 0
    while (made < nets && tries++ < 4000) {
        val net = synthesize(level, rnd) ?: continue
        val mine = ArrayList<Cand>()
        repeat(40) {
            if (mine.size >= layouts) return@repeat
            val tiles = layOut(net, rnd, spread = 1 + rnd.nextInt(3)) ?: return@repeat
            val code = encodeGrid(tiles)
            if (!seen.add(code)) return@repeat
            val g = buildGraph(tiles, level)
            if (!sound(g, level)) return@repeat
            val m = metricsOf(tiles)
            mine += Cand(made, tiles, code, m.pieces, m.area, cellRun(g, level), VARIANTS.map { pulseRun(g, level, it) })
        }
        if (mine.size >= 2) { out += mine; made++ }
    }
    return out
}

private fun StringBuilder.json(v: Any?): StringBuilder = when (v) {
    null -> append("null")
    is String -> append('"').append(v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")).append('"')
    is Number, is Boolean -> append(v.toString())
    is IntArray -> v.joinTo(this, ",", "[", "]")
    is Map<*, *> -> { append('{'); v.entries.forEachIndexed { i, (k, x) -> if (i > 0) append(','); json(k.toString()); append(':'); json(x) }; append('}') }
    is Iterable<*> -> { append('['); v.forEachIndexed { i, x -> if (i > 0) append(','); json(x) }; append(']') }
    else -> error("can't write $v")
}

private fun runMap(r: Run) = mapOf("ok" to r.solved, "skips" to r.skips, "start" to r.start, "loop" to r.loop, "flow" to r.flow, "why" to r.why)

/** Today's sim, tick by tick: marbles where they are, who waits, splitters that skipped, marbles leaving. */
private fun cellTrace(g: Graph, level: Level, ticks: Int): List<Map<String, Any>> {
    val s = Sim(g, level)
    val skips0 = IntArray(s.n.size)
    return List(ticks) {
        s.step()
        val m = ArrayList<Int>(); s.n.forEachIndexed { i, nd -> nd.item?.let { m += it.id; m += i } }
        val sk = s.n.indices.filter { s.n[it].skips != skips0[it] }.onEach { skips0[it] = s.n[it].skips }
        mapOf("m" to m, "w" to s.n.indices.filter { s.waiting[it] }, "s" to sk,
            "x" to s.ghosts.flatMap { listOf(it.id, it.from, it.to) })
    }
}

private fun pulseTrace(g: Graph, level: Level, p: Pulse, ticks: Int): Pair<List<List<Any>>, List<Map<String, Any>>> {
    val s = p.sim(g, level)
    val edges = s.edges.map { listOf(it.from, it.to, it.path, it.cap) }
    return edges to List(ticks) {
        s.step()
        mapOf("m" to s.moves.flatMap { it.toList() }, "w" to g.nodes.indices.filter { s.waiting[it] },
            "s" to g.nodes.indices.filter { s.skipped[it] })
    }
}

private fun traceLen(r: Run) = if (r.loop > 0) (r.start + 2 * r.loop).coerceIn(90, 480) else 240

private fun buildMap(level: Level, c: Cand, label: String): Map<String, Any> {
    val g = buildGraph(c.tiles, level)
    val n = g.nodes.indices.map { i ->
        val nd = g.nodes[i]
        val at = if (nd.kind == Kind.OUT) g.ports.first { it.node == i }.edge else nd.cell
        val k = when (nd.kind) { Kind.SRC -> "I"; Kind.OUT -> "O"; Kind.SPLIT -> "S"; Kind.MERGE -> "C"; else -> if (nd.bridge != null) "X" else "B" }
        listOf(k, at.x, at.y)
    }
    val links = g.nodes.indices.flatMap { a -> g.nodes[a].succ.map { listOf(a, it) } }
    val pulses = SHOWN.map { vi ->
        val (edges, ticks) = pulseTrace(g, level, VARIANTS[vi], traceLen(c.pulse[vi]))
        mapOf("edges" to edges, "run" to runMap(c.pulse[vi]), "ticks" to ticks)
    }
    return mapOf("label" to label, "net" to c.net, "code" to c.code, "pieces" to c.pieces, "area" to c.area,
        "nodes" to n, "links" to links, "cellRun" to runMap(c.cell), "cell" to cellTrace(g, level, traceLen(c.cell)), "pulse" to pulses)
}

fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "pulse-lab.json")
    val levels = ArrayList<Map<String, Any>>()
    LEVELS.forEachIndexed { li, level ->
        val t0 = System.currentTimeMillis()
        val cs = candidates(level, 7000L + li)
        val byNet = cs.groupBy { it.net }
        fun stats(run: (Cand) -> Run): Map<String, Any> {
            val ok = cs.filter { run(it).solved }
            // per network: do its layouts agree on passing, and how far apart are their flows?
            val agree = byNet.values.count { l -> l.map { run(it).solved }.distinct().size == 1 }
            val spreads = byNet.values.map { l -> l.map { run(it).flow } }.filter { f -> f.none { it < 0 } }.map { it.max() - it.min() }
            return mapOf("ok" to ok.size, "flows" to ok.map { run(it).flow }.sorted(), "loops" to ok.map { run(it).loop }.sorted(),
                "skipped" to cs.count { run(it).skips > 0 }, "agree" to agree, "spread" to spreads.sorted(),
                "why" to cs.filter { !run(it).solved }.groupingBy { run(it).why.replace(Regex("[0-9.]+"), "#") }.eachCount())
        }
        // showcase: the fewest-pieces build that passes today, and the two layouts of one network that today's sim
        // treats most differently (pass against fail first, then flow)
        val best = cs.filter { it.cell.solved }.minByOrNull { it.pieces * 1000 + it.area }
        val pair = byNet.values.flatMap { l -> l.flatMap { a -> l.filter { it !== a }.map { a to it } } }
            .maxByOrNull { (a, b) -> (if (a.cell.solved != b.cell.solved) 1000 else 0) + (a.cell.flow - b.cell.flow) }
        val builds = ArrayList<Map<String, Any>>()
        if (pair != null) {
            builds += buildMap(level, pair.first, "Layout A of one network")
            builds += buildMap(level, pair.second, "Layout B of the same network")
        }
        if (best != null && pair?.toList()?.none { it === best } != false) builds += buildMap(level, best, "Fewest pieces")
        levels += mapOf("num" to li + 1, "name" to level.name, "ratios" to level.ratios,
            "builds_tried" to cs.size, "nets" to byNet.size,
            "cell" to stats { it.cell }, "pulse" to VARIANTS.indices.map { i -> stats { it.pulse[i] } }, "builds" to builds)
        println("%2d %-18s %3d builds / %2d nets in %5d ms | pass cell %d, pulse %s".format(li + 1, level.name, cs.size, byNet.size,
            System.currentTimeMillis() - t0, cs.count { it.cell.solved }, VARIANTS.indices.map { i -> cs.count { it.pulse[i].solved } }))
    }
    val sb = StringBuilder()
    sb.json(mapOf("variants" to VARIANTS.map { mapOf("buffered" to it.buffered, "door" to it.door, "patience" to if (it.patience == NEVER) "never" else "${it.patience}") }, "shown" to SHOWN, "checkTicks" to CHECK_TICKS, "levels" to levels))
    out.writeText(sb.toString())
    println("wrote ${out.path} (${out.length() / 1024} KB)")
}
