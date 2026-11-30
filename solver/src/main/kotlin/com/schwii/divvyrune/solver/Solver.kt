package com.schwii.divvyrune.solver

import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Metrics
import com.schwii.divvyrune.engine.Tiles
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.check
import com.schwii.divvyrune.engine.encodeGrid
import com.schwii.divvyrune.engine.metricsOf
import kotlin.random.Random

/** A build the solver found, proved by the game's own Check, with its metrics. */
class Found(val tiles: Tiles, val code: String, val metrics: Metrics)

/**
 * Up to [want] different solutions of [level] within [attempts] tries. Each try synthesizes a random machine and lays
 * it out; only layouts that pass Check count.
 */
fun solveLevel(level: Level, seed: Long, want: Int = 100, attempts: Int = 60000): List<Found> {
    val rnd = Random(seed)
    val found = LinkedHashMap<String, Found>()
    repeat(attempts) {
        if (found.size >= want) return found.values.toList()
        val net = synthesize(level, rnd) ?: return@repeat
        val tiles = layOut(net, rnd, spread = 1 + rnd.nextInt(3)) ?: return@repeat
        val code = encodeGrid(tiles)
        if (code in found) return@repeat
        val g = buildGraph(tiles, level)
        if (g.errCount > 0) return@repeat
        val v = check(g, level)
        if (!v.solved) return@repeat
        found[code] = Found(tiles, code, metricsOf(tiles))
    }
    return found.values.toList()
}
