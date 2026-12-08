package com.schwii.divvyrune.engine

/** A move a lesson's guide shows, on the lesson's cells. */
sealed interface Move {
    /** Drag a tray chip ([kind]; for an input, input [id]) onto cell [to]. */
    data class Place(val kind: Kind, val to: Cell, val id: Int = -1) : Move
    /** Drag a finger through [path], cell by cell: a belt, a bridge across a belt, or a side opened or closed. */
    data class Draw(val path: List<Cell>) : Move
    /** Tap the piece at [at], then its Rotate button. */
    data class Turn(val at: Cell) : Move
}

/** One step of a lesson: the [move] to make, and the build it leads to ([goal], a text code on the lesson's cells). */
class Step(val move: Move, val goal: String) {
    val tiles: Tiles by lazy { decodeGrid(goal, settle = false).tiles!! }
}

/**
 * A tutorial level: a [level] to solve from a [start] build, one move at a time. The guide shows the first step whose
 * goal isn't on the board yet; once every goal is there, the build is ready for Check.
 */
class Lesson(val level: Level, val start: String, val steps: List<Step>) {
    val startTiles: Tiles get() = decodeGrid(start, settle = false).tiles!!

    /**
     * Where the lesson's cells sit on a board holding [tiles]: the lesson's cells shift with the first input, wherever
     * it is now (a saved build comes back with its corner at the origin, and inputs can be moved).
     */
    fun offset(tiles: Map<Cell, Tile>): Cell {
        val here = tiles.entries.firstOrNull { it.value.kind == Kind.SRC && maxOf(it.value.id, 0) == 0 }?.key ?: return Cell(0, 0)
        val there = startTiles.entries.first { it.value.kind == Kind.SRC && maxOf(it.value.id, 0) == 0 }.key
        return Cell(here.x - there.x, here.y - there.y)
    }

    /** The first step whose goal [tiles] doesn't hold yet (on the lesson's cells shifted by [at]); null once they all are. */
    fun next(tiles: Map<Cell, Tile>, at: Cell = offset(tiles)): Step? =
        steps.firstOrNull { s -> s.tiles.any { (c, t) -> tiles[Cell(c.x + at.x, c.y + at.y)] != t } }
}

private fun lesson(name: String, inputs: List<Frac>, out: List<Frac>, start: String, vararg steps: Step) =
    Lesson(Level(name, inputs, out, lesson = true), start, steps.toList())

private fun cells(vararg xy: Int) = xy.toList().chunked(2).map { Cell(it[0], it[1]) }

/**
 * The tutorial, one gesture at a time: draw a belt, place a splitter, turn a piece, close a splitter's side, join two
 * inputs with a converger, cross two lines with a bridge. Their solves are never machines.
 */
val LESSONS = listOf(
    lesson("Lesson belt", listOf(Frac(1, 1)), listOf(Frac(1, 1)),
        "IB ..\n.. ..\n.. ..",
        Step(Move.Draw(cells(0, 0, 0, 1, 0, 2, 1, 2)), "IB ..\nTB ..\nTR LR")),
    lesson("Lesson split", listOf(Frac(1, 1)), listOf(Frac(1, 3), Frac(1, 3), Frac(1, 3)),
        "IB\n..",
        Step(Move.Place(Kind.SPLIT, Cell(0, 1)), "IB\nST7")),
    lesson("Lesson turn", listOf(Frac(1, 2)), listOf(Frac(1, 6), Frac(1, 6), Frac(1, 6)),
        "IB\nSL7",
        Step(Move.Turn(Cell(0, 1)), "IB\nST7")),
    lesson("Lesson close", listOf(Frac(1, 1)), listOf(Frac(1, 2), Frac(1, 2)),
        "IB\nST7\n..",
        Step(Move.Draw(cells(0, 1, 0, 2)), "IB\nST5\n..")),
    lesson("Lesson join", listOf(Frac(1, 2), Frac(1, 4)), listOf(Frac(3, 4)),
        ".. IB2\nIR ..\n.. ..",
        Step(Move.Place(Kind.MERGE, Cell(1, 1)), ".. IB2\nIR CR7\n.. ..")),
    lesson("Lesson bridge", listOf(Frac(1, 2), Frac(1, 4)), listOf(Frac(1, 2), Frac(1, 4)),
        ".. IB2 ..\nIR TB ..\n.. TB ..",
        Step(Move.Draw(cells(0, 1, 1, 1, 2, 1)), ".. IB2 ..\nIR X LR\n.. TB ..")),
)
