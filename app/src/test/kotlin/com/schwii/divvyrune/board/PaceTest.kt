package com.schwii.divvyrune.board

import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.levelNamed
import com.schwii.divvyrune.sound.Recipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaceTest {
    private val ninths = ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. .."

    /** Plays Ninths' build for [ticks] at 60 frames a second, noting every marble's shown lag on every frame. */
    private fun lags(recipe: Recipe, ticks: Int): List<Float> {
        val b = BoardState(levelNamed("Ninths"), decodeGrid(ninths).tiles!!)
        b.recipe = recipe
        val out = ArrayList<Float>()
        while (b.sim.tick < ticks) {
            b.advance(1000f / 60)
            for (sn in b.sim.n) for (it in sn.items) out += b.lagOf(it.id)
        }
        return out
    }

    @Test fun `marbles keep their tick without pace`() {
        assertTrue(lags(Recipe(), 200).all { it == 0f })
    }

    @Test fun `pace slows marbles after splitters and speeds them after convergers, within half a tick`() {
        val slow = lags(Recipe(paceSplit = 1f), 200)
        assertTrue(slow.any { it > 0.2f })
        assertTrue(slow.all { it >= 0f && it <= BoardState.MAX_LAG })
        val fast = lags(Recipe(paceJoin = 1f), 200)
        assertTrue(fast.any { it < -0.2f })
        assertTrue(fast.all { it <= 0f && it >= -BoardState.MAX_LAG })
        val both = lags(Recipe(paceSplit = 1f, paceJoin = 1f, paceKeep = true), 200)
        assertTrue(both.all { kotlin.math.abs(it) <= BoardState.MAX_LAG })
        assertEquals(true, both.any { it != 0f })
    }

    @Test fun `droplets shrink through splitters and grow through convergers`() {
        val b = BoardState(levelNamed("Ninths"), decodeGrid(ninths).tiles!!)
        b.recipe = Recipe(drops = true)
        val seen = ArrayList<Pair<com.schwii.divvyrune.engine.Kind, Float>>()
        while (b.sim.tick < 200) {
            b.advance(1000f / 60)
            b.sim.n.forEach { sn -> for (it in sn.items) seen += sn.kind to b.volumeOf(it.id) }
        }
        assertTrue("some drops shrink", seen.any { it.second < 0.6f })
        assertTrue(seen.all { it.second > 0f && it.second <= 4f })
        // without droplets every marble is a whole one
        val plain = BoardState(levelNamed("Ninths"), decodeGrid(ninths).tiles!!)
        repeat(50) { plain.step() }
        assertTrue(plain.sim.n.all { sn -> sn.items.all { plain.volumeOf(it.id) == 1f } })
    }
}
