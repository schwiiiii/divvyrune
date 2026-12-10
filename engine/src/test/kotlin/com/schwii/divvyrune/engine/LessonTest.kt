package com.schwii.divvyrune.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A move made the way the editor makes it. */
fun applyMove(tiles: Tiles, m: Move): Boolean {
    when (m) {
        is Move.Place -> if (!placePiece(tiles, m.to, m.kind)) return false
        is Move.Draw -> {
            val side = edgeSide(tiles, m.path)
            when {
                side != NONE -> toggleSide(tiles, m.path[0], side)
                isRetrace(tiles, m.path) -> eraseRetrace(tiles, m.path)
                pathValid(tiles, m.path) -> commitPath(tiles, m.path)
                else -> return false
            }
        }
        is Move.Turn -> tiles[m.at] = turnPiece(tiles.getValue(m.at))
        is Move.TurnGroup -> {
            val cells = tiles.keys.filter { it.x in minOf(m.a.x, m.b.x)..maxOf(m.a.x, m.b.x) && it.y in minOf(m.a.y, m.b.y)..maxOf(m.a.y, m.b.y) }
            rotateGroup(tiles, cells) ?: return false
        }
    }
    tidyBridges(tiles)
    return true
}


class LessonTest {
    private fun solved(t: Map<Cell, Tile>, l: Lesson) = check(buildGraph(t, l.level), l.level)

    @Test fun `each demo move leads to its next board, and the demo ends solved`() {
        for (l in LESSONS) {
            for ((k, s) in l.steps.withIndex()) {
                val t = l.screen(k)
                s.move?.let { assertTrue(applyMove(t, it), "${l.level.name} step ${k + 1}: the move can't be made") }
                assertEquals(encodeGrid(l.after(k)), encodeGrid(t), "${l.level.name} step ${k + 1}")
            }
            val v = check(buildGraph(l.screen(l.steps.size), l.demoLevel), l.demoLevel)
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
        assertTrue(LESSONS.all { it.level.anyRate && it.level.lesson })
        val l = LESSONS.first { it.level.name == "Lesson split" }
        // a stray way out fails
        val t = l.startTiles.also { applyMove(it, Move.Place(Kind.SPLIT, Cell(1, 2))) }
        assertTrue(solved(t, l).solved)
        t.remove(Cell(1, 3))
        assertTrue(solved(t, l).reasons.any { "3 belts leave the build; this one takes 2" in it }, "${solved(t, l).reasons}")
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
