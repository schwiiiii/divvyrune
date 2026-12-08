package com.schwii.divvyrune.game

import android.content.Context
import androidx.core.content.edit
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.MAX_PORTS
import com.schwii.divvyrune.engine.Q
import com.schwii.divvyrune.engine.Metrics
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.Tiles
import com.schwii.divvyrune.engine.MachineDef
import com.schwii.divvyrune.engine.MachineLib
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.encodeGrid
import com.schwii.divvyrune.engine.encodeLine
import com.schwii.divvyrune.engine.machineHash
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A level's best solves, each metric on its own (they can come from different builds): fewest [pieces], smallest
 * footprint [area]; -1 where none is known yet. [piecesBuild] and [areaBuild] are the builds that set them, by machine
 * name: the level's machines.
 */
@Serializable data class Best(
    val pieces: Int = -1, val area: Int = -1,
    val piecesBuild: String? = null, val areaBuild: String? = null,
) {
    /**
     * With a solve of metrics [m] by the build named [build]: each metric it betters or ties takes it, so the newest of
     * equally good builds is the level's machine.
     */
    fun with(m: Metrics, build: String? = null): Best {
        val p = pieces < 0 || m.pieces <= pieces
        val a = area < 0 || m.area <= area
        return Best(
            if (p) m.pieces else pieces, if (a) m.area else area,
            if (p) build ?: piecesBuild else piecesBuild, if (a) build ?: areaBuild else areaBuild,
        )
    }

    /** The level's machines with what each is best at, in order: fewest pieces, smallest area. */
    val machines: List<Pair<String, List<String>>> get() =
        listOf("fewest pieces" to piecesBuild, "smallest area" to areaBuild)
            .filter { it.second != null }.groupBy({ it.second!! }, { it.first }).toList()
}

/**
 * A machine in the player's collection: its one-line build, the level it solves (null when read in from a code) and
 * what it was best at when it solved it ("fewest pieces"…), which says what replaces it once it's outdated.
 */
@Serializable data class MachineSave(val code: String, val level: String? = null, val best: List<String> = emptyList())

/** The build's metrics at its last Check, solved or not. */
@Serializable data class Checked(val pieces: Int = -1, val area: Int = -1, val solved: Boolean = false)

/**
 * A level's build, as its text code; its best scores and the build that last solved it, once solved; and the
 * last Check's score.
 */
@Serializable data class LevelSave(
    val build: String = "",
    val best: Best? = null,
    val solution: String? = null,
    val checked: Checked? = null,
)

/**
 * A level a player designs in the builder. Every rate is in marbles per tick, as "p/q": each input's rate in
 * [inputs], each final output's target in [out]; [no3] turns 3-way splits off.
 */
@Serializable data class LevelDef(
    val inputs: List<String> = listOf("1/1"),
    val out: List<String> = listOf("1/4", "3/4"),
    val no3: Boolean = false,
) {
    val rates: List<Frac> get() = inputs.mapNotNull { parseFrac(it) }
    val targets: List<Frac> get() = out.mapNotNull { parseFrac(it) }
    fun toLevel(name: String) = Level(name, rates, targets, no3)

    /**
     * Why this design can't be a level, if it can't: the targets can't ask for more than the inputs send, it needs a
     * side of the build for every port, and one piece mustn't meet it.
     */
    fun problem(): String? {
        val level = toLevel("draft")
        val want = targets.fold(Q.ZERO) { a, f -> a + f.q }
        val have = rates.fold(Q.ZERO) { a, f -> a + f.q }
        return when {
            want > have -> "The targets add up to $want per tick, more than the inputs send ($have)."
            level.ports > MAX_PORTS -> "A build has $MAX_PORTS sides, one per input or output" +
                (if (level.rest > Q.ZERO) ", and one more for what the outputs leave over" else "") + ". This design needs ${level.ports}."
            level.onePiece -> "A single piece meets these targets. Make them harder."
            else -> null
        }
    }
}

fun parseFrac(s: String): Frac? = s.split('/').mapNotNull { it.trim().toIntOrNull() }
    .let { if (it.size == 1) it + 1 else it }   // "1" is a marble every tick
    .takeIf { it.size == 2 && it[1] > 0 && it[0] > 0 && it[0] <= it[1] }?.let { Frac(it[0], it[1]) }

/** A saved custom level: its definition and the build that proved it solvable. */
@Serializable data class CustomLevel(val id: Int, val def: LevelDef, val solution: String) {
    val name get() = "custom-$id"
}

/**
 * Everything saved: the name of the level last played and each level's save, by level name; the player's custom
 * levels and the builder's draft definition (the builder's build is saved like any level's, under [BUILDER]).
 */
@Serializable data class SaveData(
    val level: String? = null,
    val levels: Map<String, LevelSave> = emptyMap(),
    val custom: List<CustomLevel> = emptyList(),
    val nextCustom: Int = 1,
    val draft: LevelDef = LevelDef(),
    val machines: Map<String, MachineSave> = emptyMap(),
    /** How the game looks: "wood" or "wire". */
    val look: String = "wood",
    /** Whether the game plays its sound. */
    val sound: Boolean = true,
    /** Held runes, by level name: each held rune's name and where it's held (radians). */
    val runes: Map<String, Map<String, Double>> = emptyMap(),
    /** The sound lab: whether it's unlocked, and this device's tuning per look ("wood", "wire"; missing: the look's own). */
    val lab: Boolean = false,
    val recipes: Map<String, com.schwii.divvyrune.sound.Recipe> = emptyMap(),
    /** The sound lab's saved tunings, by the name each was saved under (either look can load any). */
    val tunings: Map<String, com.schwii.divvyrune.sound.Recipe> = emptyMap(),
    /** The one tuning both looks shared before each had its own, as saved then: read once into [recipes]. */
    val recipe: kotlinx.serialization.json.JsonObject? = null,
    /** This device's sound timing: milliseconds sounds go out early beyond the output delay it reports (negative: later). */
    val soundEarly: Int = 0,
)

/** The save name of the level builder. */
const val BUILDER = "builder"

/** Where the save JSON lives. */
interface SaveStore {
    fun read(): String?
    fun write(json: String)
}

class PrefsStore(context: Context) : SaveStore {
    private val prefs = context.getSharedPreferences("divvyrune", Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString(KEY, null)
    override fun write(json: String) { prefs.edit { putString(KEY, json) } }
    init { if (prefs.contains(OLD_KEY)) prefs.edit { remove(OLD_KEY) } }   // saves from before ports were the build's sides start over
    private companion object { const val KEY = "save.v2"; const val OLD_KEY = "save.v1" }
}

class MemoryStore(var json: String? = null) : SaveStore {
    override fun read() = json
    override fun write(json: String) { this.json = json }
}

/** Saves per level and best scores, by level name, written through to [store] on every change. */
class Saves(private val store: SaveStore) {
    private val json = Json { ignoreUnknownKeys = true }
    var data: SaveData = store.read()?.let { runCatching { withTunings(withMachines(json.decodeFromString<SaveData>(it))) }.getOrNull() } ?: SaveData()
        private set

    /** A tuning saved before each look had its own becomes both looks' (as the wireframe played it). */
    private fun withTunings(d: SaveData): SaveData {
        val old = d.recipe ?: return d
        val r = runCatching { json.decodeFromJsonElement(com.schwii.divvyrune.sound.Recipe.serializer(), com.schwii.divvyrune.sound.Recipe.fromOld(old)) }.getOrNull()
        val both = if (r == null || d.recipes.isNotEmpty()) d.recipes
            else listOf("wood", "wire").filter { r != com.schwii.divvyrune.sound.Recipe.defaultFor(it == "wire") }.associateWith { r }
        return d.copy(recipes = both, recipe = null)
    }

    /**
     * Bests saved before they kept their builds: their solving build stands in for every metric, so it's a machine
     * too.
     */
    private fun withMachines(d: SaveData): SaveData {
        var machines = d.machines
        val levels = d.levels.mapValues { (name, l) ->
            val b = l.best
            val sol = l.solution
            if (b == null || b.pieces < 0 || b.piecesBuild != null || sol.isNullOrBlank()) return@mapValues l
            val code = decodeGrid(sol).tiles?.let { encodeLine(it) } ?: return@mapValues l
            val h = machineHash(code)
            machines = machines + (h to MachineSave(code, name, listOf("fewest pieces", "smallest area")))
            l.copy(best = b.copy(piecesBuild = h, areaBuild = h))
        }
        return d.copy(levels = levels, machines = machines)
    }

    /** How the game looks: "wood" or "wire". */
    var look: String
        get() = data.look
        set(v) { if (v != data.look) put(data.copy(look = v)) }

    /** Whether the game plays its sound. */
    var sound: Boolean
        get() = data.sound
        set(v) { if (v != data.sound) put(data.copy(sound = v)) }

    /** Whether the sound lab is unlocked on this device. */
    var soundEarly: Int
        get() = data.soundEarly
        set(v) { if (v != data.soundEarly) put(data.copy(soundEarly = v)) }

    var lab: Boolean
        get() = data.lab
        set(v) { if (v != data.lab) put(data.copy(lab = v)) }

    /** This device's sound tuning for [look] ("wood" or "wire") from the sound lab; null for the look's own. */
    fun recipe(look: String): com.schwii.divvyrune.sound.Recipe? = data.recipes[look]

    fun putRecipe(look: String, r: com.schwii.divvyrune.sound.Recipe?) {
        if (r != data.recipes[look]) put(data.copy(recipes = if (r == null) data.recipes - look else data.recipes + (look to r)))
    }

    /** The sound lab's saved tunings, by name. */
    val tunings get() = data.tunings

    fun putTuning(name: String, r: com.schwii.divvyrune.sound.Recipe?) {
        put(data.copy(tunings = if (r == null) data.tunings - name else data.tunings + (name to r)))
    }

    /** Level [name]'s held runes and where each is held. */
    fun runes(name: String): Map<String, Double> = data.runes[name] ?: emptyMap()

    fun putRunes(name: String, held: Map<String, Double>) {
        put(data.copy(runes = if (held.isEmpty()) data.runes - name else data.runes + (name to held)))
    }

    private fun put(d: SaveData) { data = d; store.write(json.encodeToString(d)) }

    /** The name of the level last played, if any. */
    var cur: String?
        get() = data.level
        set(v) { if (v != data.level) put(data.copy(level = v)) }

    fun best(name: String): Best? = data.levels[name]?.best

    /** Everything saved for the named level. */
    fun level(name: String): LevelSave = data.levels[name] ?: LevelSave()

    /**
     * Records a Check of the named level's current build; returns the level's best afterwards. A solve that sets a
     * best joins the machines, named by its build.
     */
    fun recordCheck(name: String, m: Metrics, solved: Boolean, machine: Boolean = true): Best? {
        val l = level(name)
        val checked = Checked(m.pieces, m.area, solved)
        if (!solved) { put(data.copy(levels = data.levels + (name to l.copy(checked = checked)))); return l.best }
        val code = decodeGrid(l.build).tiles?.let { encodeLine(it) } ?: l.build
        val hash = machineHash(code)
        val best = (l.best ?: Best()).with(m, hash)
        val nl = l.copy(best = best, solution = l.build, checked = checked)
        val at = best.machines.firstOrNull { it.first == hash }?.second?.takeIf { machine }
        // the builder doesn't take back a machine that a saved custom level now owns
        val owner = data.machines[hash]?.level?.takeIf { name == BUILDER && it != BUILDER } ?: name
        put(data.copy(levels = data.levels + (name to nl), machines = if (at != null) data.machines + (hash to MachineSave(code, owner, at)) else data.machines))
        return nl.best
    }

    /** Every machine the player has: their levels' best builds, and any read in from codes. */
    val lib: MachineLib get() = MachineLib(data.machines.mapValues { (_, m) -> MachineDef(m.code, m.level) })

    fun machine(hash: String): MachineSave? = data.machines[hash]

    /** Adds machines read in from a code (by name, as one-line builds); ones already known keep their level. */
    fun addMachines(codes: Map<String, String>) {
        val new = codes.filterKeys { it !in data.machines }.mapValues { MachineSave(it.value) }
        if (new.isNotEmpty()) put(data.copy(machines = data.machines + new))
    }

    /** Forgets the named level's results, keeping its build (the builder's, when its definition changes). */
    fun clearResults(name: String) {
        data.levels[name]?.let { put(data.copy(levels = data.levels + (name to it.copy(best = null, solution = null, checked = null)))) }
    }

    /** The builder's draft definition. */
    var draft: LevelDef
        get() = data.draft
        set(v) { put(data.copy(draft = v)) }

    val custom: List<CustomLevel> get() = data.custom

    /**
     * Saves [def] as a custom level, proved by [solution]; returns it. The builder's results go with it: the new level
     * opens on its solution, solved, with the builder's bests and their machines; the builder keeps its build, its
     * results cleared.
     */
    fun addCustom(def: LevelDef, solution: String): CustomLevel {
        val c = CustomLevel(data.nextCustom, def, solution)
        val from = level(BUILDER)
        val mine = from.best?.machines?.map { it.first }.orEmpty()
        put(data.copy(
            custom = data.custom + c, nextCustom = data.nextCustom + 1,
            levels = data.levels + (c.name to from.copy(build = solution)) + (BUILDER to from.copy(best = null, solution = null, checked = null)),
            machines = data.machines.mapValues { (h, m) -> if (h in mine && m.level == BUILDER) m.copy(level = c.name) else m },
        ))
        return c
    }

    /** Deletes a custom level with everything saved for it. */
    fun deleteCustom(id: Int) {
        val c = data.custom.firstOrNull { it.id == id } ?: return
        put(data.copy(custom = data.custom - c, levels = data.levels - c.name))
    }

    /** The named level's saved build; empty when there is none or it no longer decodes. */
    fun build(name: String, settle: Boolean = true): Tiles =
        level(name).build.takeIf { it.isNotBlank() }?.let { decodeGrid(it, settle).tiles } ?: linkedMapOf<Cell, Tile>()

    fun putBuild(name: String, tiles: Map<Cell, Tile>) {
        val code = encodeGrid(tiles)
        if (code != level(name).build) put(data.copy(levels = data.levels + (name to level(name).copy(build = code))))
    }

}
