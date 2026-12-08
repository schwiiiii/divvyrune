package com.schwii.divvyrune.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CountTest {
    /** The marbles each node lets out over one whole loop of [level]'s build [g], run with [rule]. */
    private fun leftOverLoop(g: Graph, level: Level, rule: SpeedRule?): IntArray {
        val s = Sim(g, level, rule)
        val f = CycleFinder(s); f.observe()
        while (f.cycle == null) { s.step(); f.observe() }
        val before = IntArray(s.n.size) { s.n[it].sunk }
        repeat(f.cycle!!.length) { s.step() }
        return IntArray(s.n.size) { s.n[it].sunk - before[it] }
    }

    @Test fun `every level's reference solution locks solved, counted over one loop, at any speed`() {
        for ((name, code) in textRefs) for (rule in listOf(null, SpeedRule(1, -1, 16, 16), SpeedRule(-1, 1))) {
            val level = levelNamed(name)
            val g = buildGraph(tiles(code), level)
            val sol = solve(g, level)
            val left = leftOverLoop(g, level, rule)
            val v = judgeCount(g, level, sol, left)
            assertTrue(v.solved, "$name $rule: ${v.reasons}")
            // the count agrees with the exact solve, as shares of what the inputs send
            assertEquals(exitRatios(g, level, sol, null), exitRatios(g, level, sol, left), "$name $rule")
        }
    }

    @Test fun `shares are of the marbles leaving, whatever the inputs' rates`() {
        // two inputs, a marble a tick and one every other tick: each way out takes half of what leaves
        val level = levelNamed("Two streams")
        val g = buildGraph(tiles(textRefs.getValue("Two streams")), level)
        val sol = solve(g, level)
        val v = judgeCount(g, level, sol, leftOverLoop(g, level, null))
        assertTrue(v.solved, v.reasons.toString())
        assertEquals(listOf(Q.of(1, 2), Q.of(1, 2)), v.rows.map { it.exact })
        assertEquals(listOf(Q.of(1, 2), Q.of(1, 2)), v.rows.map { it.target })
    }

    @Test fun `a wrong build locks with what each output gets`() {
        val level = levelNamed("Quarter back")
        val g = buildGraph(tiles("IR LR SL5"), level)
        val v = judgeCount(g, level, solve(g, level), leftOverLoop(g, level, null))
        assertFalse(v.solved)
        assertEquals("Output A gets 1/2 of the marbles. It needs 1/4.", v.reasons.first())
    }
}
