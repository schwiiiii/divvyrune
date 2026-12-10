package com.schwii.divvyrune.engine

/** A move a lesson's demo shows, on the demo's cells. */
sealed interface Move {
    /** Drag a tray chip ([kind]; a machine names its [ref]) onto cell [to]. */
    data class Place(val kind: Kind, val to: Cell, val ref: String? = null) : Move
    /** Drag a finger through [path], cell by cell: a belt, a bridge across a belt, a side opened or closed, a retrace. */
    data class Draw(val path: List<Cell>) : Move
    /** Tap the piece at [at], then its Rotate button. */
    data class Turn(val at: Cell) : Move
    /** Tap Select, drag a box from [a] to [b], then tap Rotate. */
    data class TurnGroup(val a: Cell, val b: Cell) : Move
}

/** Makes move [m] on [tiles] the way the editor makes it; false when it can't be made. */
fun applyMove(tiles: Tiles, m: Move): Boolean {
    when (m) {
        is Move.Place -> if (m.kind == Kind.MACHINE) {
            if (tiles[m.to]?.kind.let { it != null && it != Kind.BELT }) return false
            tiles[m.to] = Tile(Kind.MACHINE, ref = m.ref, out = 0)
        } else if (!placePiece(tiles, m.to, m.kind)) return false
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

/**
 * One screen of a lesson's demo: a [caption] on how the pieces behave, the board it starts from ([from], a text code;
 * null: where the screen before left it), the [move] shown on it (none: the board just runs), and the board the move
 * leads to ([goal]; null: the same).
 */
class Step(val caption: String, val move: Move?, val goal: String? = null, val from: String? = null)

/**
 * A tutorial level: a demo to click through ([demo], the board it starts from, and its [steps]), then a puzzle of the
 * same kind to solve any way that works. The puzzle starts from [pinned], pieces fixed in place that push towards
 * the lesson's move without saying where it goes, and [given], pieces the player may change. Codes are read as
 * written: inputs stay where they are.
 */
class Lesson(
    val level: Level, val demo: String, val steps: List<Step>, val pinned: String, val given: String = "", demoLevel: Level? = null,
    /** One way to solve the puzzle, on its own cells (the tests make it). */
    val solution: List<Move> = emptyList(),
    /** The machines the demo and the reference [solution] place. */
    val lib: MachineLib = MachineLib.EMPTY,
    /** The lesson whose solve this one's tray offers as a machine (the player's own, or else its reference solve). */
    val machineFrom: String? = null,
) {
    /** The level the demo runs as: the lesson's own, unless its demo has fewer lines. */
    val demoLevel: Level = demoLevel ?: level

    /** The board demo screen [k] shows: [steps].size screens with a move, then the finished demo. */
    fun screen(k: Int): Tiles = when {
        k >= steps.size -> code(steps.last().goal ?: before(steps.size - 1))
        else -> code(before(k))
    }

    /** The board after screen [k]'s move. */
    fun after(k: Int): Tiles = code(steps[k].goal ?: before(k))

    /** How many screens the demo has: one per step, then the finished build. */
    val screens get() = steps.size + 1

    private fun before(k: Int): String = steps[k].from ?: if (k == 0) demo else steps[k - 1].goal ?: before(k - 1)

    val pinnedTiles: Tiles get() = code(pinned)

    /** The puzzle's starting build: the pinned pieces and the given ones. */
    val startTiles: Tiles get() = code(pinned).also { t -> if (given.isNotBlank()) t.putAll(code(given)) }

    /**
     * Where the puzzle's cells sit on a board holding [tiles]: they shift with the first input, wherever it is (a saved
     * build comes back with its corner at the origin).
     */
    fun offset(tiles: Map<Cell, Tile>): Cell {
        val here = tiles.entries.firstOrNull { it.value.kind == Kind.SRC && maxOf(it.value.id, 0) == 0 }?.key ?: return Cell(0, 0)
        val there = pinnedTiles.entries.first { it.value.kind == Kind.SRC && maxOf(it.value.id, 0) == 0 }.key
        return Cell(here.x - there.x, here.y - there.y)
    }

    /** The pinned pieces where they sit on a board holding [tiles]. */
    fun pinnedAt(tiles: Map<Cell, Tile>): Map<Cell, Tile> {
        val at = offset(tiles)
        return pinnedTiles.mapKeys { (c, _) -> Cell(c.x + at.x, c.y + at.y) }
    }

    /** The puzzle solved the reference way. */
    fun solved(): Tiles = startTiles.also { t -> solution.forEach { check(applyMove(t, it)) { "${level.name}: $it" } } }

    private fun code(s: String): Tiles = decodeGrid(s, settle = false).let { it.tiles ?: error("${level.name}: ${it.error}") }
}

private fun lesson(name: String, ins: Int, outs: Int, demo: String, steps: List<Step>, pinned: String, given: String = "", demoLines: Pair<Int, Int>? = null) =
    Lesson(Level(name, List(ins) { Frac(1, 1) }, List(outs) { null }, lesson = true), demo.trimIndent(), steps, pinned.trimIndent(), given.trimIndent(),
        demoLines?.let { (i, o) -> Level(name, List(i) { Frac(1, 1) }, List(o) { null }, lesson = true) }, SOLUTIONS.getValue(name))

/** A lesson with exact targets ([outs], shares of one input), from the ratio lessons on. */
private fun exact(
    name: String, outs: List<Frac>, demo: String, steps: List<Step>, pinned: String, given: String = "", demoOuts: List<Frac>? = null,
    lineUp: Boolean = false, lib: MachineLib = MachineLib.EMPTY, machineFrom: String? = null, solution: List<Move> = SOLUTIONS.getValue(name),
) = Lesson(Level(name, listOf(Frac(1, 1)), outs, lesson = true, lineUp = lineUp), demo.trimIndent(), steps, pinned.trimIndent(), given.trimIndent(),
    demoOuts?.let { Level(name, listOf(Frac(1, 1)), it, lesson = true, lineUp = lineUp) }, solution, lib, machineFrom)

/** One way to solve each lesson's puzzle. */
private val SOLUTIONS: Map<String, List<Move>> = mapOf(
    "Lesson belt" to listOf(Move.Draw(listOf(Cell(0, 1), Cell(0, 2), Cell(1, 2)))),
    "Lesson path" to listOf(Move.Draw(listOf(Cell(0, 1), Cell(0, 2), Cell(0, 3), Cell(1, 3), Cell(2, 3), Cell(2, 2), Cell(3, 2)))),
    "Lesson bridge" to listOf(Move.Draw(listOf(Cell(2, 1), Cell(2, 2), Cell(2, 3), Cell(2, 4)))),
    "Lesson group" to listOf(Move.TurnGroup(Cell(1, 1), Cell(3, 3)), Move.TurnGroup(Cell(1, 1), Cell(3, 3))),
    "Lesson split" to listOf(Move.Place(Kind.SPLIT, Cell(1, 2))),
    "Lesson turn" to listOf(Move.Turn(Cell(1, 1))),
    "Lesson close" to listOf(Move.Draw(listOf(Cell(1, 2), Cell(2, 2))), Move.Draw(listOf(Cell(1, 2), Cell(0, 2)))),
    "Lesson join" to listOf(Move.Place(Kind.MERGE, Cell(1, 1))),
    "Lesson turn join" to listOf(Move.Draw(listOf(Cell(1, 1), Cell(1, 0)))),
    "Lesson join sides" to listOf(Move.Draw(listOf(Cell(0, 1), Cell(1, 1)))),
    "Lesson sides" to listOf(Move.Draw(listOf(Cell(1, 1), Cell(2, 1), Cell(2, 2)))),
    "Lesson shares" to listOf(Move.Place(Kind.SPLIT, Cell(1, 1)), Move.Draw(cells(1, 1, 2, 1, 2, 2, 1, 2, 1, 3)), Move.Place(Kind.MERGE, Cell(1, 2))),
    "Lesson loop" to listOf(
        Move.Place(Kind.SPLIT, Cell(1, 2)), Move.Draw(cells(1, 2, 0, 2, 0, 1, 1, 1)), Move.Place(Kind.SPLIT, Cell(0, 2)),
        Move.Draw(cells(0, 2, 0, 3)), Move.Draw(cells(1, 2, 2, 2, 2, 3, 1, 3, 1, 4)), Move.Place(Kind.MERGE, Cell(1, 3)),
    ),
    "Lesson line up" to listOf(Move.Place(Kind.SPLIT, Cell(2, 1)), Move.Draw(cells(2, 1, 1, 1, 0, 1)), Move.Draw(cells(2, 1, 3, 1, 3, 0, 4, 0))),
)

private fun cells(vararg xy: Int) = xy.toList().chunked(2).map { Cell(it[0], it[1]) }

private val HALF = Frac(1, 2)

/** T14: a build whose ports line up, so it can be a machine. */
private val LINE_UP = exact("Lesson line up", listOf(HALF, HALF),
    """
    .. BT  .. ..
    IR SL3 LB ..
    .. ..  TR LR
    """,
    listOf(
        Step("A solved build can become a machine only if its ways in and out line up across the middle: left and right on one row, top and bottom in one column. Here the way out on the right is a row too low.", null),
        Step("Leading it out straight lines it up.", Move.Draw(cells(2, 1, 2, 2, 3, 2)),
            """
            .. BT  ..
            IR SL3 ..
            """),
    ),
    """
    IR LR LB
    """,
    lineUp = true)

/** T14's reference solve as a machine: its hash and one-line code. */
private val LINE_UP_MACHINE: Pair<String, String> = machineOf(LINE_UP.solved())

/** T15: T14's solve placed as one piece. */
private val MACHINE_LESSON = LINE_UP_MACHINE.let { (h, code) ->
    exact("Lesson machine", listOf(HALF, Frac(1, 4), Frac(1, 4)),
        "IR .. LR",
        listOf(Step("Your solve from the last lesson is in the tray as a machine: one piece that does what the whole build did. Rotate turns it.",
            Move.Place(Kind.MACHINE, Cell(1, 0), h), "IR #$h.0 LR")),
        """
        .. IB
        """,
        demoOuts = listOf(HALF, HALF),
        lib = MachineLib(mapOf(h to MachineDef(code, LINE_UP.level.name))), machineFrom = LINE_UP.level.name,
        solution = listOf(
            Move.Place(Kind.MACHINE, Cell(1, 1), h), Move.Turn(Cell(1, 1)), Move.Place(Kind.MACHINE, Cell(2, 2), h),
            Move.Draw(cells(1, 1, 1, 2, 2, 2)),
        ))
}

/**
 * The tutorial. Each lesson shows one idea on a demo build, then asks for it on a puzzle of its own, where any build
 * that works passes: until the ratio lessons (from "Lesson shares" on), every output just has to get marbles.
 */
val LESSONS = listOf(
    lesson("Lesson belt", 1, 1,
        "IR LR .. LR",
        listOf(Step("Belts carry marbles the way they point. Drawing from a belt lays more.", Move.Draw(cells(1, 0, 2, 0)), "IR LR LR LR")),
        """
        IB ..
        TB ..
        .. LR
        """),
    lesson("Lesson path", 1, 1,
        """
        .. .. .. .. ..
        IR LR K  .. LR
        """,
        listOf(Step("One drag lays a whole line of belts, around anything in the way.", Move.Draw(cells(1, 1, 1, 0, 2, 0, 3, 0, 3, 1, 4, 1)),
            """
            .. BR LR LB ..
            IR LT K  TR LR
            """)),
        """
        IB .. .. ..
        TB K  .. ..
        .. K  .. LR
        """),
    lesson("Lesson bridge", 2, 2,
        """
        .. .. IB2 .. ..
        IR LR TB  .. LR
        .. .. TB  .. ..
        """,
        listOf(Step("Drawing straight across a belt makes a bridge: the two lines cross without meeting.", Move.Draw(cells(1, 1, 2, 1, 3, 1, 4, 1)),
            """
            .. .. IB2 .. ..
            IR LR X   LR LR
            .. .. TB  .. ..
            """)),
        """
        .. .. IB2 .. ..
        .. .. TB  .. ..
        IR LR LR  LR LR
        .. .. ..  .. ..
        .. .. TB  .. ..
        """),
    lesson("Lesson group", 2, 2,
        """
        .. .. ..
        IR BR LR
        .. BT ..
        """,
        listOf(Step("Select gathers several pieces; Rotate turns them together.", Move.TurnGroup(Cell(1, 1), Cell(2, 2)),
            """
            .. .. ..
            IR LR LB
            .. .. TB
            """)),
        """
        .. .. IB2 .. ..
        .. .. ..  .. ..
        IR .. ..  .. ..
        """,
        """
        .. .. .. .. ..
        .. .. BT .. ..
        .. RL X  RL ..
        .. .. BT .. ..
        """,
        demoLines = 1 to 1),
    lesson("Lesson split", 1, 2,
        """
        .. .. BT
        IR LR .. K
        .. .. TB
        """,
        listOf(Step("A splitter deals the marbles reaching it out of its other sides, one side after another.", Move.Place(Kind.SPLIT, Cell(2, 1)),
            """
            .. .. BT
            IR LR SL7 K
            .. .. TB
            """)),
        """
        .. IB ..
        .. TB ..
        RL .. LR
        .. K  ..
        """),
    lesson("Lesson turn", 1, 2,
        """
        .. .. BT
        IR LR SB7 K
        .. .. TB
        """,
        listOf(
            Step("Rotate turns a piece a quarter turn.", Move.Turn(Cell(2, 1)),
                """
                .. .. BT
                IR LR SL7 K
                .. .. TB
                """),
            Step("Drawing a belt into a splitter turns it to take marbles from that belt.", Move.Draw(cells(1, 1, 2, 1)),
                """
                .. .. BT
                IR LR SL7 K
                .. .. TB
                """,
                from = """
                .. .. BT
                IR LR SB7 K
                .. .. TB
                """),
        ),
        """
        .. BT .. ..
        K  .. RL IL
        .. TB .. ..
        """,
        """
        .. ..
        .. ST7
        """),
    lesson("Lesson close", 1, 2,
        """
        .. .. BT
        IR LR SL6
        .. .. TB
        """,
        listOf(
            Step("A splitter's open side that faces nothing leads out of the build. Dragging from it past the edge closes it.", Move.Draw(cells(2, 1, 3, 1)),
                """
                .. .. BT
                IR LR SL4
                .. .. TB
                """),
            Step("Drawing a belt out of a closed side opens it.", Move.Draw(cells(2, 1, 2, 0)),
                """
                .. .. BT
                IR LR SL5
                .. .. TB
                """),
        ),
        """
        .. IB ..
        .. TB ..
        RL .. ..
        .. TB ..
        """,
        """
        .. ..
        .. ..
        .. ST3
        """),
    lesson("Lesson join", 2, 1,
        """
        .. IB2 ..
        IR ..  LR
        """,
        listOf(Step("A converger joins whatever comes in on its other sides into one line.", Move.Place(Kind.MERGE, Cell(1, 1)),
            """
            .. IB2 ..
            IR CR7 LR
            """)),
        """
        .. IB .. ..
        RL .. RL IL2
        """),
    lesson("Lesson turn join", 2, 1,
        """
        .. IB2 ..
        IR CT7 LR
        """,
        listOf(
            Step("Rotate turns a converger's way out a quarter turn.", Move.Turn(Cell(1, 1)),
                """
                .. IB2 ..
                IR CR7 LR
                """),
            Step("Drawing a belt out of a converger turns its way out toward the belt.", Move.Draw(cells(1, 1, 2, 1)),
                """
                .. IB2 ..
                IR CR7 LR
                """,
                from = """
                .. IB2 ..
                IR CT7 LR
                """),
        ),
        """
        .. BT  ..
        IR ..  ..
        .. IT2 ..
        """,
        """
        .. ..
        .. CR7
        """),
    lesson("Lesson join sides", 2, 1,
        """
        .. BT  ..  ..
        IR SL7 CR7 LR
        .. K   IT2 ..
        """,
        listOf(
            Step("Retracing the join between two pieces closes it: nothing passes there.", Move.Draw(cells(1, 1, 2, 1)),
                """
                .. BT  ..  ..
                IR SL5 CR5 LR
                .. K   IT2 ..
                """),
            Step("Drawing from one piece into the other opens it again.", Move.Draw(cells(1, 1, 2, 1)),
                """
                .. BT  ..  ..
                IR SL7 CR7 LR
                .. K   IT2 ..
                """),
            Step("A belt drawn into a closed side of a converger opens it.", Move.Draw(cells(2, 2, 2, 1)),
                """
                .. BT  ..  ..
                IR SL7 CR7 LR
                .. K   IT2 ..
                """,
                from = """
                .. BT  ..  ..
                IR SL7 CR6 LR
                .. K   IT2 ..
                """),
        ),
        """
        .. IB ..
        IR .. ..
        .. TB ..
        """,
        """
        .. ..
        .. CB6
        """,
        demoLines = 2 to 2),
    lesson("Lesson sides", 1, 2,
        """
        .. .. BR  LR
        IR LR SL3 LR
        """,
        listOf(
            Step("Each side of the build lets one line in or out.", null),
            Step("Drawing back along a belt removes it.", Move.Draw(cells(2, 1, 2, 0, 3, 0)),
                """
                .. .. ..  ..
                IR LR SL3 LR
                """),
        ),
        """
        .. IB  ..
        .. ST5 ..
        """,
        """
        .. ..  ..
        RB ..  LB
        TB ..  TB
        """),
    exact("Lesson shares", listOf(Frac(1, 3), Frac(2, 3)),
        """
        .. BT  .. .. ..
        IR SL3 LR LR LR
        """,
        listOf(
            Step("From here on each output asks for its share of the marbles. A splitter after a splitter halves a half.", Move.Place(Kind.SPLIT, Cell(3, 1)),
                """
                .. BT  .. ..  ..
                IR SL3 LR SL7 LR
                """),
            Step("Close the side that would share the top. Once the marbles come round, the count shows each way out's share: 1/2, 1/4 and 1/4.", Move.Draw(cells(3, 1, 3, 0, 3, -1)),
                """
                .. BT  .. ..  ..
                IR SL3 LR SL6 LR
                """),
        ),
        """
        .. IB
        """,
        demoOuts = listOf(HALF, Frac(1, 4), Frac(1, 4))),
    exact("Lesson loop", listOf(Frac(1, 5), Frac(4, 5)),
        """
        .. RB SB3 ..
        IR LR SL3 LR
        """,
        listOf(
            Step("This belt brings a quarter of the marbles back, but a belt can't run into the side of another.", null),
            Step("A converger lets them in. Marbles go round again and again, and the shares come out in thirds: 2/3 and 1/3.", Move.Place(Kind.MERGE, Cell(1, 1)),
                """
                .. RB  SB3 ..
                IR CR7 SL3 LR
                """),
        ),
        """
        .. IB
        .. CB7
        """,
        demoOuts = listOf(Frac(2, 3), Frac(1, 3))),
    LINE_UP,
    MACHINE_LESSON,
)
