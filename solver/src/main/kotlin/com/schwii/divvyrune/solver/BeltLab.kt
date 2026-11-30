package com.schwii.divvyrune.solver

import com.schwii.divvyrune.engine.CHECK_TICKS
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.OVERFLOW
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Sim
import com.schwii.divvyrune.engine.StackSim
import com.schwii.divvyrune.engine.Tiles
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.check
import com.schwii.divvyrune.engine.encodeGrid
import com.schwii.divvyrune.engine.findCycle
import com.schwii.divvyrune.engine.judge
import com.schwii.divvyrune.engine.metricsOf
import com.schwii.divvyrune.engine.solve
import com.schwii.divvyrune.engine.stackCheck
import com.schwii.divvyrune.engine.stackCycle
import java.io.File
import kotlin.random.Random

/**
 * The belt lab's data (an experiment, not part of the app): for every level, many solver networks each laid out
 * several ways, run through today's sim and [StackSim] (belts holding any number of marbles; pieces passing every
 * marble, or taking one a tick), plus tick-by-tick traces of two layouts of one network per level for playback. The
 * app's `LabSound` test then renders each trace's sound with the game's own Score and Synth.
 * `gradle :solver:beltLab -PlabOut=…` writes the JSON.
 */
enum class Model(val key: String) { TODAY("today"), STACK("stack"), QUEUE("queue") }

class Run(val solved: Boolean, val start: Int, val loop: Int, val deepest: Int, val together: Double, val waits: Int, val why: String,
    val overflow: Boolean = false, val rhythm: String = "")

/** A loop's rhythm: which ways out marbles leave by, tick by tick, from wherever it starts (its least rotation). */
private fun rhythmOf(ticks: List<String>): String =
    if (ticks.isEmpty()) "" else ticks.indices.minOf { r -> (ticks.drop(r) + ticks.take(r)).joinToString("|") }

class Cand(val net: Int, val tiles: Tiles, val code: String, val pieces: Int, val area: Int, val runs: List<Run>)

/** Runs [m] for [ticks]; per tick: marbles (id, node), nodes waiting, marbles leaving (id, from, to). */
private fun trace(g: Graph, level: Level, m: Model, ticks: Int): List<Map<String, Any>> {
    val today = if (m == Model.TODAY) Sim(g, level) else null
    val stack = if (m != Model.TODAY) StackSim(g, level, queue = m == Model.QUEUE) else null
    return List(ticks) {
        today?.step(); stack?.step()
        val ms = ArrayList<Int>()
        if (today != null) today.n.forEachIndexed { i, nd -> nd.item?.let { ms += it.id; ms += i } }
        else stack!!.at.forEachIndexed { i, q -> for (id in q) if (id > 0) { ms += id; ms += i } }
        val t = today ?: stack!!
        mapOf("m" to ms, "w" to t.held.map { it.first }.distinct(), "x" to t.ghosts.flatMap { listOf(it.id, it.from, it.to) })
    }
}

private fun run(g: Graph, level: Level, m: Model): Run {
    val c0 = when (m) { Model.TODAY -> findCycle(g, level); else -> stackCycle(g, level, m == Model.QUEUE) }
    val v = when (m) { Model.TODAY -> check(g, level); else -> stackCheck(g, level, m == Model.QUEUE) }
    val c = c0
    // over one loop: the most marbles in one cell, how many marbles leave on a tick another leaves too, ticks waited
    var deepest = 0; var leaving = 0; var paired = 0; var waits = 0
    val beats = ArrayList<String>()
    if (c == null && m == Model.QUEUE) {
        val s = StackSim(g, level, queue = true)
        repeat(CHECK_TICKS) { if (s.deepest <= OVERFLOW) s.step() }
        if (s.deepest > OVERFLOW) return Run(false, -1, -1, s.deepest, 0.0, 0, "A pile grows without end: marbles reach a piece faster than it can take them.", true)
    }
    if (c != null) {
        val today = if (m == Model.TODAY) Sim(g, level) else null
        val stack = if (m != Model.TODAY) StackSim(g, level, queue = m == Model.QUEUE) else null
        repeat(c.start + c.length) { t ->
            today?.step(); stack?.step()
            if (t < c.start) return@repeat
            val tr = today ?: stack!!
            val n = tr.ghosts.size
            leaving += n; if (n > 1) paired += n
            beats += tr.ghosts.map { g.exits.indexOf(it.to) }.sorted().joinToString("")
            waits += tr.held.size
            deepest = maxOf(deepest, stack?.at?.maxOf { q -> q.count { it > 0 } } ?: 1)
        }
    }
    val ok = v.solved && v.skips == 0
    return Run(ok, c?.start ?: -1, c?.length ?: -1, deepest, if (leaving > 0) paired.toDouble() / leaving else 0.0, waits,
        v.reasons.firstOrNull() ?: "", rhythm = rhythmOf(beats))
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
            mine += Cand(made, tiles, code, m.pieces, m.area, Model.entries.map { run(g, level, it) })
        }
        if (mine.size >= 2) { out += mine; made++ }
    }
    return out
}

private fun StringBuilder.json(v: Any?): StringBuilder = when (v) {
    null -> append("null")
    is String -> append('"').append(v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")).append('"')
    is Double -> append(String.format(java.util.Locale.ROOT, "%.3f", v))
    is Number, is Boolean -> append(v.toString())
    is Map<*, *> -> { append('{'); v.entries.forEachIndexed { i, (k, x) -> if (i > 0) append(','); json(k.toString()); append(':'); json(x) }; append('}') }
    is Iterable<*> -> { append('['); v.forEachIndexed { i, x -> if (i > 0) append(','); json(x) }; append(']') }
    else -> error("can't write $v")
}

private fun runMap(r: Run) = mapOf("ok" to r.solved, "start" to r.start, "loop" to r.loop, "deepest" to r.deepest,
    "together" to r.together, "waits" to r.waits, "why" to r.why, "overflow" to r.overflow, "rhythm" to r.rhythm.take(400))

/** How long each playback runs, in ticks: settling and two loops, from 24 to 40 seconds at 3 ticks a second. */
fun clipTicks(r: Run) = if (r.loop > 0) (r.start + 2 * r.loop).coerceIn(72, 120) else 96

private fun buildMap(li: Int, bi: Int, level: Level, c: Cand, label: String): Map<String, Any> {
    val g = buildGraph(c.tiles, level)
    val n = g.nodes.indices.map { i ->
        val nd = g.nodes[i]
        val at = if (nd.kind == Kind.OUT) g.ports.first { it.node == i }.edge else nd.cell
        val k = when (nd.kind) { Kind.SRC -> "I"; Kind.OUT -> "O"; Kind.SPLIT -> "S"; Kind.MERGE -> "C"; else -> if (nd.bridge != null) "X" else "B" }
        listOf(k, at.x, at.y)
    }
    val links = g.nodes.indices.flatMap { a -> g.nodes[a].succ.map { listOf(a, it) } }
    val models = Model.entries.associate { m ->
        val r = c.runs[m.ordinal]
        m.key to mapOf("run" to runMap(r), "ticks" to trace(g, level, m, clipTicks(r)), "audio" to "audio/${li + 1}-$bi-${m.key}.mp3")
    }
    return mapOf("label" to label, "net" to c.net, "code" to c.code, "pieces" to c.pieces, "area" to c.area,
        "nodes" to n, "links" to links, "models" to models)
}

fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "belt-lab.json")
    val levels = ArrayList<Map<String, Any>>()
    LEVELS.forEachIndexed { li, level ->
        val t0 = System.currentTimeMillis()
        val cs = candidates(level, 7000L + li)
        val byNet = cs.groupBy { it.net }
        fun stats(m: Model): Map<String, Any> {
            val r = { c: Cand -> c.runs[m.ordinal] }
            return mapOf("ok" to cs.count { r(it).solved },
                "agree" to byNet.values.count { l -> l.map { r(it).solved }.distinct().size == 1 },
                // networks whose layouts play different rhythms: the layout changes the music
                "rhythms" to byNet.values.count { l -> l.map { r(it).rhythm }.filter { it.isNotEmpty() }.distinct().size > 1 },
                // how many different rhythms the layouts of a network play, summed over networks
                "variety" to byNet.values.sumOf { l -> l.map { r(it).rhythm }.filter { it.isNotEmpty() }.distinct().size },
                "loops" to cs.map { r(it).loop }.filter { it > 0 }.sorted(),
                "deepest" to cs.maxOf { r(it).deepest },
                "together" to cs.map { r(it).together }.average(),
                "waits" to cs.map { r(it).waits }.average(),
                "overflow" to cs.count { r(it).overflow })
        }
        // showcase: two layouts of one network, the pair today treats most differently (verdict, then rhythm under Stack)
        val pair = byNet.values.flatMap { l -> l.flatMap { a -> l.filter { it !== a }.map { a to it } } }
            .maxByOrNull { (a, b) -> (if (a.runs[0].solved && !b.runs[0].solved) 1000 else 0) + (if (a.runs[1].rhythm != b.runs[1].rhythm) 500 else 0) - a.pieces - b.pieces }
        val builds = if (pair == null) emptyList() else listOf(
            buildMap(li, 0, level, pair.first, "Layout A"), buildMap(li, 1, level, pair.second, "Layout B"))
        levels += mapOf("num" to li + 1, "name" to level.name, "ratios" to level.ratios, "builds_tried" to cs.size, "nets" to byNet.size,
            "stats" to Model.entries.associate { it.key to stats(it) }, "builds" to builds)
        println("%2d %-18s %3d builds / %2d nets in %5d ms | pass %s".format(li + 1, level.name, cs.size, byNet.size,
            System.currentTimeMillis() - t0, Model.entries.map { m -> "${m.key} ${cs.count { it.runs[m.ordinal].solved }}" }))
    }
    val sb = StringBuilder()
    sb.json(mapOf("models" to Model.entries.map { it.key }, "ticksPerSecond" to 3, "levels" to levels))
    out.parentFile?.mkdirs()
    out.writeText(sb.toString())
    println("wrote ${out.path} (${out.length() / 1024} KB)")
}
