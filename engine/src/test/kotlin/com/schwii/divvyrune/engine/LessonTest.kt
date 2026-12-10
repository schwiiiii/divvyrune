package com.schwii.divvyrune.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LessonTest {
    private fun solved(t: Map<Cell, Tile>, l: Lesson) = check(buildGraph(t, l.level, l.lib), l.level)

    @Test fun `each demo move leads to its next board, and the demo ends solved`() {
        for (l in LESSONS) {
            for ((k, s) in l.steps.withIndex()) {
                val t = l.screen(k)
                s.move?.let { assertTrue(applyMove(t, it), "${l.level.name} step ${k + 1}: the move can't be made") }
                assertEquals(encodeGrid(l.after(k)), encodeGrid(t), "${l.level.name} step ${k + 1}")
            }
            val v = check(buildGraph(l.screen(l.steps.size), l.demoLevel, l.lib), l.demoLevel)
            assertTrue(v.solved, "${l.level.name}: the demo ends ${v.reasons}")
        }
    }

    @Test fun `each puzzle starts unsolved and is solved without moving a pinned piece`() {
        for (l in LESSONS) {
            val t = l.startTiles
            assertFalse(solved(t, l).solved, "${l.level.name} starts solved")
            for (m in l.solution) assertTrue(applyMove(t, m), "${l.level.name}: $m")
            assertTrue(keepsPinned(t, l.pinnedAt(t)), "${l.level.name} moved a pinned piece")
            val v = solved(t, l)
            assertTrue(v.solved, "${l.level.name}: ${v.reasons}\n${encodeGrid(t)}")
        }
    }

    @Test fun `early lessons take any rate`() {
        val early = LESSONS.takeWhile { it.level.name != "Lesson shares" }
        assertEquals(11, early.size)
        assertTrue(early.all { it.level.anyRate && it.level.lesson })
        assertTrue(LESSONS.drop(early.size).none { it.level.anyRate })
        val l = LESSONS.first { it.level.name == "Lesson split" }
        // a stray way out fails
        val t = l.startTiles.also { applyMove(it, Move.Place(Kind.SPLIT, Cell(1, 2))) }
        assertTrue(solved(t, l).solved)
        t.remove(Cell(1, 3))
        assertTrue(solved(t, l).reasons.any { "3 belts leave the build; this one takes 2" in it }, "${solved(t, l).reasons}")
    }

    @Test fun `the line-up lesson asks the ports to line up, and its solve is the next lesson's machine`() {
        val l = LESSONS.first { it.level.name == "Lesson line up" }
        // halves out of the bottom and the right, a row below the input: the shares are right but the ports aren't lined up
        val t = l.startTiles.also { applyMove(it, Move.Place(Kind.SPLIT, Cell(2, 1))); applyMove(it, Move.Draw(listOf(Cell(2, 1), Cell(1, 1), Cell(0, 1)))) }
        assertEquals(listOf("Line the ways in and out up across the middle: left and right on one row, top and bottom in one column."), solved(t, l).reasons)
        assertTrue(solved(t, l).reasons.any { "Line the ways in and out up" in it }, "${solved(t, l).reasons}")
        assertTrue(portsAligned(l.solved()))
        val m = LESSONS.first { it.level.name == "Lesson machine" }
        assertEquals(l.level.name, m.machineFrom)
        assertEquals(setOf(machineOf(l.solved()).first), m.lib.defs.keys)
    }

    @Test fun `lessons are their own levels`() {
        assertEquals(LESSONS.size + LEVELS.size, (LESSONS.map { it.level.name } + LEVELS.map { it.name }).toSet().size)
        assertTrue(LEVELS.none { it.lesson })
    }
}

class BlockTest {
    @Test fun `a block stops a way out and a belt, and counts for nothing`() {
        val open = tiles("IR LR")
        assertEquals(1, buildGraph(open, Level("t", listOf(Frac(1, 1)), listOf(null))).exits.size)
        val blocked = tiles("IR LR K")
        val g = buildGraph(blocked, Level("t", listOf(Frac(1, 1)), listOf(null)))
        assertEquals(0, g.exits.size)
        assertTrue(g.nodes.any { "block" in it.errs.joinToString() })
        assertFalse(pathValid(blocked, listOf(Cell(1, 0), Cell(2, 0), Cell(3, 0))))
        val m = metricsOf(tiles("IR LR LR\n.. K .."))
        assertEquals(2, m.pieces); assertEquals(2, m.area)
        assertEquals("IR LR LR\n.. K ..", encodeGrid(decodeGrid("IR LR LR\n.. K ..").tiles!!))
    }

    @Test fun `a block's sound and note go in the code, and a pinned block may take any sound`() {
        val code = "IR LR LR\nK:kick+3 K:tom-2 K\nK:log .. .."
        val t = decodeGrid(code, settle = false).tiles!!
        assertEquals(Tile(Kind.BLOCK, sound = "kick", note = 3), t[Cell(0, 1)])
        assertEquals(Tile(Kind.BLOCK, sound = "tom", note = -2), t[Cell(1, 1)])
        assertEquals(Tile(Kind.BLOCK), t[Cell(2, 1)])
        assertEquals(Tile(Kind.BLOCK, sound = "log"), t[Cell(0, 2)])
        assertEquals(code, encodeGrid(t))
        assertEquals(t, decodeGrid(encodeLine(t), settle = false).tiles)
        assertEquals(14, decodeGrid("K:bell+99").tiles!!.values.single().note)
        assertTrue(keepsPinned(mapOf(Cell(0, 0) to Tile(Kind.BLOCK, sound = "kick")), mapOf(Cell(0, 0) to Tile(Kind.BLOCK))))
        // the sound changes nothing the marbles do
        val lv = Level("t", listOf(Frac(1, 1)), listOf(null))
        val (a, b) = metricsOf(tiles("IR LR LR\n.. K ..")) to metricsOf(tiles("IR LR LR\n.. K:kick .."))
        assertEquals(a.pieces to a.area, b.pieces to b.area)
        assertEquals(check(buildGraph(tiles("IR LR LR\n.. K .."), lv), lv).rows.map { it.exact }, check(buildGraph(tiles("IR LR LR\n.. K:kick+2 .."), lv), lv).rows.map { it.exact })
    }

    @Test fun `a bridge one of whose lanes joins nothing goes back to a belt`() {
        val t = tiles(".. IB2 ..\nIR X LR\n.. TB ..")
        tidyBridges(t)
        assertEquals(Kind.BRIDGE, t.getValue(Cell(1, 1)).kind)
        t.remove(Cell(2, 1))   // the across lane now runs into nothing beyond; it's still fed from the left
        tidyBridges(t)
        assertEquals(Kind.BRIDGE, t.getValue(Cell(1, 1)).kind)
        t.remove(Cell(0, 1))   // now nothing feeds it and nothing takes from it
        tidyBridges(t)
        assertEquals(Tile(Kind.BELT, from = 3, out = 1), t.getValue(Cell(1, 1)))
    }

    @Test fun `a pinned belt may become a bridge lane, nothing else changes`() {
        val pinned = tiles("IR LR LR").let { p -> mapOf(Cell(1, 0) to p.getValue(Cell(1, 0))) }
        assertTrue(keepsPinned(mapOf(Cell(1, 0) to Tile(Kind.BRIDGE, out = 0, inSide = 1)), pinned))
        assertFalse(keepsPinned(mapOf(Cell(1, 0) to Tile(Kind.BRIDGE, out = 2, inSide = 1)), pinned))
        assertFalse(keepsPinned(emptyMap(), pinned))
    }
}
