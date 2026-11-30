package com.schwii.divvyrune.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StackSimTest {
    private fun graph(name: String) = levelNamed(name).let { buildGraph(tiles(textRefs.getValue(name)), it) }

    @Test fun `no marble is lost or made, in either variant`() {
        for (queue in listOf(false, true)) for (name in textRefs.keys) {
            val level = levelNamed(name)
            val s = StackSim(graph(name), level, queue)
            repeat(400) { s.step() }
            val inside = s.at.sumOf { q -> q.count { it > 0 } }
            assertEquals(s.emitted, s.g.exits.sumOf { s.sunk[it] } + inside, "$name queue=$queue")
        }
    }

    @Test fun `with every cell unlimited nothing waits and every reference solution passes`() {
        for (name in textRefs.keys) {
            val level = levelNamed(name)
            val g = graph(name)
            val s = StackSim(g, level)
            repeat(600) { s.step(); assertTrue(s.held.isEmpty(), name) }
            assertTrue(stackCheck(g, level, queue = false).solved, name)
            assertTrue(stackCycle(g, level, queue = false) != null, name)
        }
    }

    @Test fun `in the queue variant a piece holds at most one marble`() {
        for (name in textRefs.keys) {
            val level = levelNamed(name)
            val g = graph(name)
            val s = StackSim(g, level, queue = true)
            repeat(600) {
                s.step()
                g.nodes.indices.filter { g.nodes[it].kind == Kind.SPLIT || g.nodes[it].kind == Kind.MERGE }.forEach { assertTrue(s.at[it].size <= 1, name) }
            }
        }
    }
}
