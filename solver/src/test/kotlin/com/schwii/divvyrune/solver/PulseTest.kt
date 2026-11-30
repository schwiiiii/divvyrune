package com.schwii.divvyrune.solver

import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.levelNamed
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PulseTest {
    private val level = levelNamed("Quarter back")
    private val g = buildGraph(decodeGrid(".. BT .. .. ..\n.. RT SB5 LB ..\nIR LR SL5 TB ..\n.. .. CB6 TL ..\n.. .. TR LR LR").tiles!!, level)

    @Test fun `no marble is lost or made, sent equals left plus still inside`() {
        for (p in VARIANTS) {
            val s = p.sim(g, level)
            repeat(500) { s.step() }
            val inside = s.hold.count { it != 0 } + s.edges.sumOf { it.queue.size }
            assertEquals(s.emitted, g.exits.sumOf { s.sunk[it] } + inside, "$p")
        }
    }

    @Test fun `bare wires jam where hop counts collide, a door slot clears it`() {
        assertFalse(pulseCheck(g, level, Pulse(buffered = false, patience = NEVER)).solved)
        assertTrue(pulseCheck(g, level, Pulse(buffered = false, patience = NEVER, door = true)).solved)
    }
}
