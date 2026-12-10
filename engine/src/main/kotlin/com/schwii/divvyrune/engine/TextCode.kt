package com.schwii.divvyrune.engine

/*
 * Text grid: one code per cell, rows top to bottom.
 * I/C + the side it outputs to (I may end in 2 or 3 for inputs 2, 3) · S + the side its input comes from
 * S and C end in a digit 0–7 for their other sides, read as binary going clockwise from the marked side: the last bit
 * is the next side clockwise, then the opposite side, then the one before. 1 is open: ST3 takes in at the top and
 * sends out right and down, its left side closed; ST7 has every side open, and so has a plain ST.
 * a belt is two sides: fed from, feeding · X is a bridge, its lanes' directions taken from what joins it · ".." is an
 * empty cell · K is a block, K:kick+3 one that plays an instrument (kick) on a note (3 scale steps up). Sides: T R B L.
 * Inputs sit just outside the machine, in the row or column they feed; a code that puts one elsewhere moves it there.
 * One-line form: commas between cells, "/" between rows.
 * Codes from before outputs were the build's sides may hold O (bypass) and F (final output) cells: they read as empty,
 * so the belts that fed them lead out of the build.
 * A machine is # + its six-hex-digit name + . + quarter turns clockwise: #a1b2c3.1. A code that uses machines ends
 * with one line per machine (nested ones too), "#a1b2c3 = " + its build's one-line code; on one line they follow
 * the grid after ";" each ("…;#a1b2c3=…"). So a code builds anywhere.
 */

private const val SIDE = "RBLT"
private val SIDE_OF = mapOf('R' to 0, 'B' to 1, 'L' to 2, 'T' to 3)

/** The open sides other than [mark], clockwise from it, as a digit 0–7. */
private fun openDigit(t: Tile, mark: Int) = (0..2).sumOf { k -> if (t.isOpen((mark + 1 + k) % 4)) 1 shl k else 0 }

/** The closed-side mask for digit [v] read clockwise from [mark]. */
private fun closedMask(v: Int, mark: Int) = (0..2).sumOf { k -> if (v and (1 shl k) == 0) 1 shl ((mark + 1 + k) % 4) else 0 }

private fun gridRows(tiles: Map<Cell, Tile>): List<List<String>> {
    val x0 = tiles.keys.minOf { it.x }; val x1 = tiles.keys.maxOf { it.x }
    val y0 = tiles.keys.minOf { it.y }; val y1 = tiles.keys.maxOf { it.y }
    return (y0..y1).map { y ->
        (x0..x1).map { x ->
            val c = Cell(x, y)
            val t = tiles[c]
            when (t?.kind) {
                null -> ".."
                Kind.BELT -> "${SIDE[t.from]}${SIDE[t.out]}"
                Kind.SRC -> "I${SIDE[t.out]}${if (t.id > 0) t.id + 1 else ""}"
                Kind.SPLIT -> "S${SIDE[t.inSide]}${openDigit(t, t.inSide)}"
                Kind.MERGE -> "C${SIDE[t.out]}${openDigit(t, t.out)}"
                Kind.OUT -> ".."
                Kind.BRIDGE -> "X"
                Kind.MACHINE -> "#${t.ref}.${t.out}"
                Kind.BLOCK -> "K" + (t.sound?.let { ":$it" + if (t.note > 0) "+${t.note}" else if (t.note < 0) "${t.note}" else "" } ?: "")
            }
        }
    }
}

/** One row per line, cells separated by single spaces. */
fun encodeGrid(tiles: Map<Cell, Tile>) = if (tiles.isEmpty()) "" else gridRows(tiles).joinToString("\n") { it.joinToString(" ") }

/** The whole build on one line: commas between cells, "/" between rows. */
fun encodeLine(tiles: Map<Cell, Tile>) = if (tiles.isEmpty()) "" else gridRows(tiles).joinToString("/") { it.joinToString(",") }

/** The build with the machines it uses defined below it: the form to share. */
fun encodeShare(tiles: Map<Cell, Tile>, lib: MachineLib): String =
    encodeGrid(tiles) + machinesUsed(tiles, lib).mapNotNull { h -> lib[h]?.let { "\n#$h = ${it.code}" } }.joinToString("")

/** [encodeShare] on one line. */
fun encodeShareLine(tiles: Map<Cell, Tile>, lib: MachineLib): String =
    encodeLine(tiles) + machinesUsed(tiles, lib).mapNotNull { h -> lib[h]?.let { ";#$h=${it.code}" } }.joinToString("")

/** A decoded build, the machines its code defines (by name, as one-line codes), or why it couldn't be read. */
class Decoded(val tiles: Tiles?, val error: String?, val machines: Map<String, String> = emptyMap())

private val DEF_LINE = Regex("^#([0-9a-fA-F]{6})\\s*=\\s*(\\S+)$")
/** A block, and its sound: `K`, or `K:kick`, `K:tom+3`, `K:log-2` (the instrument and its note in scale steps). */
private val BLOCK_CODE = Regex("^K(?::([A-Z0-9]+)([+-]\\d+)?)?$")

/** The notes a block can play, in scale steps from the root. */
val BLOCK_NOTES = -7..14

private val MACHINE_CODE = Regex("^#([0-9A-F]{6})\\.([0-3])$")

private val BELT_CODE = Regex("^([TRBL])([TRBL])$")
private val PIECE_CODE = Regex("^([ISCOF])([TRBL])([0-7]?)$")

/** Reads a text code; inputs move to where they feed unless [settle] is off (lessons place them on purpose). */
fun decodeGrid(text: String, settle: Boolean = true): Decoded {
    // machine definitions: lines "#a1b2c3 = …", or ";#a1b2c3=…" after a one-line grid
    val machines = LinkedHashMap<String, String>()
    val parts = text.split(';')
    val gridLines = mutableListOf<String>()
    for ((k, part) in parts.withIndex()) for (line in part.split(Regex("\r?\n"))) {
        val m = DEF_LINE.find(line.trim())
        when {
            m != null -> {
                val (h, code) = m.destructured
                if (machineHash(code) != h.lowercase()) return Decoded(null, "Machine #${h.lowercase()} doesn't match its build.")
                machines[h.lowercase()] = code
            }
            k == 0 -> gridLines += line
            line.isNotBlank() -> return Decoded(null, "\"${line.trim()}\" isn't a machine definition.")
        }
    }
    val tiles: Tiles = linkedMapOf()
    val pendingIn = mutableListOf<Pair<Cell, Int>>()
    val bridges = mutableListOf<Cell>()
    val rows = gridLines.joinToString("\n").split(Regex("\r?\n|/")).map { it.trim() }.filter { it.isNotEmpty() }
    if (rows.isEmpty()) return Decoded(null, "The text is empty.")
    for ((y, row) in rows.withIndex()) {
        val cells = row.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        for ((x, raw) in cells.withIndex()) {
            val c = raw.uppercase()
            val at = Cell(x, y)
            val where = "Row ${y + 1}, cell ${x + 1}"
            if (c == "..") continue
            if (c == "X") { bridges += at; continue }
            BLOCK_CODE.find(c)?.let { m ->
                val sound = m.groupValues[1].lowercase().takeIf { it.isNotEmpty() }
                tiles[at] = Tile(Kind.BLOCK, sound = sound, note = if (sound == null) 0 else m.groupValues[2].ifEmpty { "0" }.toInt().coerceIn(BLOCK_NOTES))
                continue
            }
            MACHINE_CODE.find(c)?.let { m -> tiles[at] = Tile(Kind.MACHINE, ref = m.groupValues[1].lowercase(), out = m.groupValues[2].toInt()); continue }
            val belt = BELT_CODE.find(c)
            val piece = PIECE_CODE.find(c)
            if (belt != null) {
                val (f, o) = belt.destructured
                if (f == o) return Decoded(null, "$where: a belt can't be fed from and feed the same side (\"$raw\").")
                tiles[at] = Tile(Kind.BELT, from = SIDE_OF.getValue(f[0]), out = SIDE_OF.getValue(o[0]))
            } else if (piece != null && piece.groupValues[3].let { it.isEmpty() || it[0] in '1'..'3' || piece.groupValues[1] == "S" || piece.groupValues[1] == "C" }) {
                val (k, s, num) = piece.destructured
                val d = SIDE_OF.getValue(s[0])
                when (k) {
                    "I" -> if (num.isNotEmpty()) tiles[at] = Tile(Kind.SRC, out = d, id = num.toInt() - 1) else pendingIn += at to d
                    "S" -> tiles[at] = Tile(Kind.SPLIT, inSide = d, closed = if (num.isEmpty()) 0 else closedMask(num.toInt(), d))
                    "C" -> tiles[at] = Tile(Kind.MERGE, out = d, closed = if (num.isEmpty()) 0 else closedMask(num.toInt(), d))
                    else -> Unit   // an old bypass or final output: the build's sides take their place
                }
            } else {
                return Decoded(null, "$where: \"$raw\" isn't a cell code.")
            }
        }
    }
    // inputs number the same way: an unnumbered I takes the first free number
    val ins = tiles.values.filter { it.kind == Kind.SRC }
    val usedIn = ins.map { it.id }.toMutableSet()
    if (usedIn.size != ins.size) return Decoded(null, "Two inputs have the same number.")
    for ((at, d) in pendingIn) {
        var id = 0
        while (id in usedIn) id++
        usedIn += id
        tiles[at] = Tile(Kind.SRC, out = d, id = id)
    }
    inferBridges(tiles, bridges)
    if (settle) settleInputs(tiles)
    return Decoded(tiles, null, machines)
}

/** Can [level] hold these tiles? Returns an error message, or null. */
fun fitsLevel(tiles: Map<Cell, Tile>, level: Level): String? {
    val ins = tiles.values.filter { it.kind == Kind.SRC }
    fun plural(n: Int, w: String) = "$n $w${if (n == 1) "" else "s"}"
    if (ins.any { it.id >= level.inputs.size }) return "This level has ${plural(level.inputs.size, "input")}; the text uses ${ins.maxOf { it.id } + 1}."
    return null
}

/**
 * Gives each bridge at [cells] its lanes' directions from what joins it. On each axis a lane runs through any bridges
 * in a row to the first other cell at each end: it runs away from an end that sends into it, else toward an end that
 * takes from it; right and down when neither says.
 */
private fun inferBridges(tiles: Tiles, cells: List<Cell>) {
    val set = cells.toSet()
    fun lane(c: Cell, fwd: Int): Int {
        val back = opp(fwd)
        var f = c.step(fwd); while (f in set) f = f.step(fwd)
        var b = c.step(back); while (b in set) b = b.step(back)
        return when {
            sends(tiles[b], fwd) -> fwd
            sends(tiles[f], back) -> back
            accepts(tiles[f], back) -> fwd
            accepts(tiles[b], fwd) -> back
            else -> fwd
        }
    }
    val dirs = cells.associateWith { c -> lane(c, 0) to lane(c, 1) }
    for ((c, d) in dirs) tiles[c] = Tile(Kind.BRIDGE, out = d.first, inSide = d.second)
}
