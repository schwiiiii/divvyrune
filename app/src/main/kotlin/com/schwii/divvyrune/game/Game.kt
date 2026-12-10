package com.schwii.divvyrune.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.schwii.divvyrune.board.BoardState
import com.schwii.divvyrune.board.Editor
import com.schwii.divvyrune.board.Haptic
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.findCycle
import com.schwii.divvyrune.engine.toFrac
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.LESSONS
import com.schwii.divvyrune.engine.Lesson
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.randomTarget
import com.schwii.divvyrune.engine.Metrics
import com.schwii.divvyrune.engine.Verdict
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.fitsLevel
import com.schwii.divvyrune.engine.judge
import com.schwii.divvyrune.engine.metricsOf
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.machinesUsed
import com.schwii.divvyrune.engine.keepsPinned
import com.schwii.divvyrune.engine.Move
import com.schwii.divvyrune.engine.MachineDef
import com.schwii.divvyrune.engine.MachineLib
import com.schwii.divvyrune.engine.machineOf
import com.schwii.divvyrune.wood.Look
import com.schwii.divvyrune.sound.Recipe
import com.schwii.divvyrune.sound.Score
import com.schwii.divvyrune.sound.SoundOut
import kotlin.math.max
import kotlin.math.roundToInt

/** Spare time (s) the sound works out ahead beyond the output's lag, for frames that come late. */
private const val SOUND_MARGIN = 0.06f

/** The sheet over the game, if any. */
sealed interface Sheet {
    /**
     * The stats: the verdict when the shares locked (or why the build can't run yet), with the build's score and the
     * level's best (updated if it solved it); [next] offers the next level.
     */
    class Result(val verdict: Verdict, val metrics: Metrics, val best: Best?, val next: Boolean) : Sheet
    data object Levels : Sheet
    data object Text : Sheet
    /** The builder's settings: input rate, targets, 3-way splits. */
    data object Builder : Sheet
    /** The machines to place: the best builds of solved levels. */
    data object Machines : Sheet
    /** The app's settings: the look and the sound. */
    data object Settings : Sheet
    /** The runes turning under the sound, to hold or let turn. */
    data object Runes : Sheet
    data object SoundLab : Sheet
}

/** The logo build, which runs on the home page; Brett's design, also the icon's. */
const val LOGO = "..,IB,../..,CB7,BL/BR,X,SL5/SR6,ST6,TR"

/** The level the logo runs as: one input sending a marble every other tick, three ways out. */
val LOGO_LEVEL = Level("logo", listOf(Frac(1, 2)), listOf(null, null, null))

/** The lists the home page opens: the lessons, the numbered levels, and the player's own levels with the builder. */
enum class Section(val title: String) { TUTORIAL("Tutorial"), PLAY("Play"), CREATE("Create") }

/** What fills the screen: the home page, one of its lists, or a level. */
sealed interface Screen {
    data object Home : Screen
    data class List(val section: Section) : Screen
    data object Level : Screen
}

/**
 * The game around the board: which level is open, its saved build and best scores, the lock and stats, the sheets, and the
 * level builder. The levels are the numbered ones, then the player's custom levels, then the builder.
 * Every change to the build is saved at once.
 */
class Game(
    private val saves: Saves, density: Float = 1f, haptic: (Haptic) -> Unit = {}, private val baselines: Baselines = Baselines(),
    private val out: SoundOut? = null,
    /** Open on the home page (the app does); otherwise on the level last played. */
    home: Boolean = false,
) {
    /** The home page, a list, or the level open. */
    var screen by mutableStateOf<Screen>(if (home) Screen.Home else Screen.Level); private set

    /** The list level [i] belongs to. */
    fun sectionOf(i: Int) = when {
        isLesson(i) -> Section.TUTORIAL
        i < firstCustom -> Section.PLAY
        else -> Section.CREATE
    }

    /** The levels list [s] shows, in order; Create's ends with the builder. */
    fun levelsIn(s: Section): kotlin.collections.List<Int> = when (s) {
        Section.TUTORIAL -> (0 until firstLevel).toList()
        Section.PLAY -> (firstLevel until firstCustom).toList()
        Section.CREATE -> (firstCustom..builderIndex).toList()
    }

    fun goHome() { sheet = null; show(Screen.Home) }

    fun openList(s: Section) { sheet = null; show(Screen.List(s)) }

    /** Shows [s]; notes still queued from the board left behind are dropped. */
    private fun show(s: Screen) {
        if (s != screen) out?.synth?.drop()
        screen = s
    }

    /** Back: from a level to its list, from a list to the home page. */
    fun back() {
        when (screen) {
            Screen.Level -> openList(sectionOf(levelIndex))
            is Screen.List -> goHome()
            Screen.Home -> Unit
        }
    }

    var customs by mutableStateOf(saves.custom); private set
    var draft by mutableStateOf(saves.draft); private set
    private val builderLevel get() = draft.toLevel(BUILDER)

    /**
     * The lessons first (T1…), then the numbered levels from [firstLevel] (01–17), then custom levels; the builder
     * comes after them all, at [builderIndex].
     */
    val firstLevel get() = LESSONS.size
    private val firstCustom get() = LESSONS.size + LEVELS.size
    val levelCount get() = firstCustom + customs.size
    val builderIndex get() = levelCount
    fun levelAt(i: Int): Level = when {
        i < firstLevel -> LESSONS[i].level
        i < firstCustom -> LEVELS[i - firstLevel]
        i < levelCount -> customs[i - firstCustom].def.toLevel(customs[i - firstCustom].name)
        else -> builderLevel
    }
    fun isLesson(i: Int) = i < firstLevel
    fun isCustom(i: Int) = i >= firstCustom && i < levelCount
    val inBuilder get() = levelIndex == builderIndex
    /** The lesson open, if it's one. */
    val lesson: Lesson? get() = LESSONS.getOrNull(levelIndex)

    /** The index of the level named [name], or -1. */
    fun indexOf(name: String) = (0 until levelCount).firstOrNull { levelAt(it).name == name } ?: -1

    /** A level's label: T1, T2… for lessons, 01–17, C1, C2… for custom levels. */
    fun label(i: Int) = when {
        i < firstLevel -> "T${i + 1}"
        i < firstCustom -> String.format(java.util.Locale.ROOT, "%02d", i - firstLevel + 1)
        i < levelCount -> "C${i - firstCustom + 1}"
        else -> "New level"
    }

    // a new player starts at the first lesson
    var levelIndex by mutableIntStateOf(
        when (saves.cur) {
            BUILDER -> LESSONS.size + LEVELS.size + saves.custom.size
            else -> (LESSONS.map { it.level.name } + LEVELS.map { it.name } + saves.custom.map { it.name }).indexOf(saves.cur).coerceAtLeast(0)
        },
    ); private set
    val level: Level get() = levelAt(levelIndex)

    /**
     * Level [i]'s build: what was saved, or a lesson's puzzle as it starts (also when the saved build no longer holds
     * its pinned pieces). Lessons keep their inputs where they are.
     */
    private fun buildOf(i: Int) = LESSONS.getOrNull(i)?.let { l ->
        val lib = libFor(i)
        saves.build(l.level.name, settle = false).takeIf {
            it.isNotEmpty() && keepsPinned(it, l.pinnedAt(it)) && it.values.all { t -> t.kind != Kind.MACHINE || lib[t.ref ?: ""] != null }
        } ?: l.startTiles
    } ?: saves.build(levelAt(i).name)

    /**
     * The machine lesson [l]'s tray offers ([Lesson.machineFrom]): the player's own solve of that lesson, or its
     * reference solve while they have none. Its hash and one-line code.
     */
    private fun lessonMachine(l: Lesson): Pair<String, String>? {
        val from = l.machineFrom ?: return null
        val own = saves.level(from).solution?.let { decodeGrid(it).tiles }?.takeIf { it.isNotEmpty() }
        return machineOf(own ?: LESSONS.first { it.level.name == from }.solved())
    }

    /** The machines level [i] can hold: the player's, and a lesson's own (its demo's, and the one its tray offers). */
    private fun libFor(i: Int): MachineLib {
        val l = LESSONS.getOrNull(i) ?: return saves.lib
        val own = lessonMachine(l)?.let { (h, code) -> mapOf(h to MachineDef(code, l.machineFrom)) } ?: emptyMap()
        return saves.lib.plus(l.lib.defs).plus(own)
    }

    val board = BoardState(level, buildOf(levelIndex), density, libFor(levelIndex)).also { b ->
        b.outdated = { outdated(it) }
        b.levelLabel = { h -> saves.machine(h)?.level?.let { name -> (0 until levelCount).firstOrNull { levelAt(it).name == name } }?.let { label(it) } }
        b.levelOf = { h -> saves.machine(h)?.level?.let { name -> (0 until levelCount).firstOrNull { levelAt(it).name == name } }?.let { levelAt(it) } }
    }
    val editor = Editor(board, haptic)

    /** The home page's board: the logo build, running and heard as any build is. */
    val logo = BoardState(LOGO_LEVEL, decodeGrid(LOGO).tiles!!, density)

    // ---------- a lesson's demo ----------

    /**
     * In a lesson, the demo screen showing (see [Lesson.screen]); null once the player's own puzzle is up. A lesson
     * opens on its demo every time.
     */
    var demo by mutableStateOf<Int?>(null); private set

    /** Shows demo screen [k]: its board, running, with the piece its move turns already selected. */
    fun showDemo(k: Int) {
        val l = lesson ?: return
        demo = k.coerceIn(0, l.screens - 1)
        sheet = null
        editor.reset()
        board.setBuild(l.demoLevel, l.screen(demo!!))
        when (val m = l.steps.getOrNull(demo!!)?.move) {
            is Move.Place -> m.ref?.let { editor.hold(it) }   // the machine it places waits in the tray
            is Move.Turn -> editor.select(listOf(m.at))
            is Move.TurnGroup -> editor.select(board.tiles.keys.filter { it.x in minOf(m.a.x, m.b.x)..maxOf(m.a.x, m.b.x) && it.y in minOf(m.a.y, m.b.y)..maxOf(m.a.y, m.b.y) })
            else -> Unit
        }
        board.refit()
    }

    /** The demo's next screen; after the last, the puzzle. */
    fun demoNext() { val k = demo ?: return; if (k + 1 < (lesson?.screens ?: 0)) showDemo(k + 1) else startPuzzle() }

    fun demoBack() { val k = demo ?: return; if (k > 0) showDemo(k - 1) }

    /** Leaves the demo for the lesson's puzzle, its pinned pieces fixed. */
    fun startPuzzle() {
        val l = lesson ?: return
        demo = null
        editor.reset()
        board.setBuild(level, buildOf(levelIndex))
        editor.pinned = l.pinnedAt(board.tiles)
        lessonMachine(l)?.let { editor.hold(it.first) }   // the machine this lesson is about, ready in the tray
        board.refit()
    }

    var sheet by mutableStateOf<Sheet?>(null); private set

    /** The sound: the live build's score, played while the app is in front and the sound is on. */
    val score = Score()
    private var resumed = false

    init {
        Look.wire = saves.look == "wire"
        editor.onChange = { if (demo == null) saves.putBuild(level.name, board.tiles) }
        editor.locked = { demo != null }
        board.onLock = { onLock(it) }
        score.setHolds(saves.runes(level.name))
        score.onHolds = { saves.putRunes(level.name, it) }
        // the level's board and the home page's logo both play through the one score, whichever is showing
        for (b in listOf(board, logo)) {
            b.onLiveTick = { tickSound(b) }
            // notes worked out ahead no longer fit: forget them; on a pause or a new speed, the sound goes on from the board's tick
            b.onHalt = { same -> out?.synth?.drop(); if (same) score.follow(b.soundSim) }
            b.pitchOf = { score.pitchOf(it) }
        }
    }

    // ---------- the sound lab ----------

    /** The sound's tuning on this device for the look showing: the look's own unless the sound lab changed it. */
    var recipe by mutableStateOf(tuningOf(Look.wire)); private set

    private fun lookName(wire: Boolean) = if (wire) "wire" else "wood"

    /** Look [wire]'s tuning on this device. */
    private fun tuningOf(wire: Boolean) = saves.recipe(lookName(wire)) ?: Recipe.defaultFor(wire)

    /** What the sound lab copies out: both looks' tunings, each as it differs from that look's own. */
    fun tuningChanges(): String = Recipe.changes(tuningOf(false), tuningOf(true))

    /** Every setting at random but the master volume (see [com.schwii.divvyrune.sound.Randomize]), kept. */
    fun randomizeTuning() = tune(com.schwii.divvyrune.sound.Randomize.roll(recipe))

    /** The sound lab's saved tunings, by name, in name order. */
    var savedTunings by mutableStateOf(saves.tunings.toSortedMap(String.CASE_INSENSITIVE_ORDER).toMap()); private set
    private fun refreshTunings() { savedTunings = saves.tunings.toSortedMap(String.CASE_INSENSITIVE_ORDER).toMap() }

    /** Saves the look's tuning as [name] (trimmed; an existing one of that name is replaced). */
    fun saveTuning(name: String) { val n = name.trim(); if (n.isEmpty()) return; saves.putTuning(n, recipe); refreshTunings(); editor.say("Saved “$n”") }

    /** Tunes the look showing to saved tuning [name]. */
    fun loadTuning(name: String) { saves.tunings[name]?.let { tune(it); editor.say("Loaded “$name”") } }

    fun deleteTuning(name: String) { saves.putTuning(name, null); refreshTunings() }

    /** Renames saved tuning [from] to [to] (trimmed; replaces one already called that). */
    fun renameTuning(from: String, to: String) {
        val r = saves.tunings[from] ?: return
        val n = to.trim()
        if (n.isEmpty() || n == from) return
        saves.putTuning(from, null); saves.putTuning(n, r); refreshTunings()
    }

    /**
     * Reads a tuning from [text]: Copy settings' (both looks: each look takes its part) or one look's (the look showing
     * takes it), each over that look's own sound. Says what it did, or that it couldn't read it.
     */
    fun pasteTuning(text: String): Boolean {
        val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text.trim()) as kotlinx.serialization.json.JsonObject }.getOrNull()
        val looks = listOf("wood", "wire")
        if (o != null && o.isNotEmpty() && o.keys.all { it in looks }) {
            val read = o.mapValues { (l, v) -> (v as? kotlinx.serialization.json.JsonObject)?.let { Recipe.fromChanges(it, Recipe.defaultFor(l == "wire")) } }
            if (read.values.all { it != null }) {
                for ((l, r) in read) saves.putRecipe(l, r!!.takeIf { it != Recipe.defaultFor(l == "wire") })
                recipe = tuningOf(Look.wire); applyRecipe()
                editor.say(if (read.size == 2) "Pasted both looks' tunings" else "Pasted the ${if (read.keys.first() == "wire") "wireframe" else "wood"} tuning")
                return true
            }
        } else if (o != null) Recipe.fromChanges(o, Recipe.defaultFor(Look.wire))?.let { tune(it); editor.say("Pasted the tuning"); return true }
        editor.say("Couldn't read that tuning")
        return false
    }

    /** Whether the sound lab shows in Settings. */
    var labUnlocked by mutableStateOf(saves.lab); private set
    private var versionTaps = 0

    /** A tap on the version line in Settings: the seventh unlocks the sound lab. */
    fun tapVersion() {
        if (labUnlocked) return
        if (++versionTaps >= 7) { labUnlocked = true; saves.lab = true; editor.say("Sound lab unlocked") }
    }

    /** Tunes the sound to [r] from the next tick; [keep] saves it on this device (a slider keeps it once let go). */
    fun tune(r: Recipe, keep: Boolean = true) {
        recipe = r
        applyRecipe()
        if (keep) keepTuning()
    }

    /** Saves the tuning on this device. */
    fun keepTuning() { saves.putRecipe(lookName(Look.wire), recipe.takeIf { it != Recipe.defaultFor(Look.wire) }) }

    private fun applyRecipe() {
        score.recipe = recipe
        for (b in listOf(board, logo)) { b.recipe = recipe; b.ticksPerSecond = recipe.tempo }
        out?.synth?.tune(recipe)
    }

    /** The sound lab's open tab. Not kept. */
    var labTab by mutableStateOf(0)

    /** The sound lab's pretence: every way out right (true), every one wrong (false), or as they are (null). Not kept. */
    var pretend by mutableStateOf<Boolean?>(null)

    /** The sound lab's phone speaker preview: cuts what a phone's speaker can't play. Not kept. */
    /**
     * Sound timing on this device: milliseconds sounds go out earlier than the output delay the phone reports
     * (negative: later), for outputs that report it wrong. Kept on the device, not part of the tuning.
     */
    var soundEarly by mutableStateOf(saves.soundEarly); private set
    fun setSoundEarly(ms: Int, keep: Boolean = true) { soundEarly = ms; if (keep) saves.soundEarly = ms; out?.synth?.extraDelay = ms / 1000f }
    /** The output delay the phone reports now (ms), or null without sound. */
    val outputDelayMs: Int? get() = out?.synth?.let { (it.outputDelay * 1000).roundToInt() }


    /** Plays [role]'s sound on its own, three notes up the chord. */
    fun hear(role: com.schwii.divvyrune.sound.Role) {
        val synth = out?.synth ?: return
        if (resumed && soundOn) synth.play(score.preview(role), score.mix)
    }

    init {
        applyRecipe(); out?.synth?.extraDelay = soundEarly / 1000f
        if (lesson != null) showDemo(0)   // a lesson opens on its demo
    }

    fun showSoundLab() { if (labUnlocked) sheet = Sheet.SoundLab }

    /**
     * One tick of live play, heard (silent past ×2, as tests fast-forward). The sound works out its ticks on its own
     * copy of the run, ahead of the board by more than the output lags, so every note can go out that much early and
     * still sound at its exact moment, however close together; flashes wait for the board to show their tick.
     * Stepping while paused works out just the tick shown (its notes as late as the output lags, spaced as they are).
     */
    private fun tickSound(b: BoardState) {
        val tickS = 1f / (b.ticksPerSecond * b.speed)
        val heard = soundOn && b.speed <= 2f
        val synth = out?.synth
        val lag = synth?.let { max(0f, it.outputDelay + it.extraDelay) } ?: 0f
        val ahead = if (b.playing) kotlin.math.ceil((lag + SOUND_MARGIN) / tickS).toInt().coerceIn(1, 64) else 0
        while (b.soundSim.tick < b.sim.tick + ahead) {
            b.stepSound()
            val k = b.soundSim.tick
            val notes = score.tick(b.soundSim, b.graph, b.level, b.soundCycles.cycle, if (b === logo) 1 else maxOf(1, levelIndex - firstLevel + 1), LEVELS.size,
                { pretend ?: b.rightAt(it, k) }, pretend != null || b.lockedAt(k),
                tickS, ahead = (k - b.sim.tick) * tickS - b.lateSeconds)
            if (heard) b.flashAt(k, score.flashes)   // only what's heard flashes
            if (synth != null) { if (heard) synth.play(notes, score.mix) else synth.steer(score.mix) }
        }
        b.warbleTo(if (heard) score.mix.flange / recipe.flangeMax.coerceAtLeast(0.01f) else 0f, score.mix.flangeRate)   // and only a heard warble ripples
    }

    /** Whether the game plays its sound; saved. */
    var soundOn by mutableStateOf(saves.sound); private set
    fun switchSound(on: Boolean) { soundOn = on; saves.sound = on; if (on && resumed) out?.start() else out?.stop() }

    /** The app came to the front: the sound starts, if it's on. */
    fun resume() { resumed = true; if (soundOn) out?.start() }
    /** The app went to the back: the sound stops. */
    fun pause() { resumed = false; out?.stop() }

    fun best(i: Int) = saves.best(levelAt(i).name)

    /** Many solutions' metrics for level [i], if the solver has measured it. */
    fun baseline(i: Int): LevelBaseline? = baselines[levelAt(i).name]

    /** Everything saved for level [i]. */
    fun saved(i: Int) = saves.level(levelAt(i).name)

    fun loadLevel(i: Int) {
        show(Screen.Level)
        levelIndex = i
        saves.cur = levelAt(i).name
        sheet = null
        editor.reset()
        score.setHolds(saves.runes(levelAt(i).name))
        board.lib = libFor(i)
        board.setBuild(levelAt(i), buildOf(i))
        updateMachines()
        board.refit()
        demo = null
        if (lesson != null) showDemo(0)
    }


    // ---------- builder ----------

    fun openBuilder() = loadLevel(builderIndex)

    /**
     * Changes the builder's definition. The build stays, except inputs the new definition no longer has; any earlier
     * pass no longer counts.
     */
    fun updateDraft(def: LevelDef) {
        draft = def
        saves.draft = def
        saves.clearResults(BUILDER)
        if (!inBuilder) return
        board.tiles.entries.removeAll { (_, t) -> t.kind == Kind.SRC && maxOf(t.id, 0) >= def.inputs.size }
        board.setBuild(builderLevel, board.tiles)
        saves.putBuild(BUILDER, board.tiles)
    }

    /** A random single target the builder can always meet, the rest leaving on a side of its own. */
    fun surpriseMe() {
        val f = randomTarget(not = draft.targets.singleOrNull())
        updateDraft(LevelDef(listOf("1/1"), listOf(f.toString())))
    }

    /** Whether the builder's design can be saved: its build on the board has locked right, and the design holds. */
    val canSave get() = inBuilder && board.exitsRight && draft.problem() == null

    /** Saves the builder's design as a custom level, once its build on the board has locked right. */
    fun saveCustom(): CustomLevel? {
        if (!canSave) return null
        val c = saves.addCustom(draft, saves.level(BUILDER).build)
        customs = saves.custom
        levelIndex = builderIndex   // the builder moves along one place as the list grows
        sheet = null
        editor.say("Saved as ${label(levelCount - 1)}")
        return c
    }

    /** Deletes custom level [i]; if it was open, level 01 opens. */
    fun deleteCustom(i: Int) {
        if (!isCustom(i)) return
        val wasOpen = i == levelIndex
        val builder = inBuilder
        saves.deleteCustom(customs[i - firstCustom].id)
        customs = saves.custom
        when {
            wasOpen -> { loadLevel(firstLevel); openList(Section.CREATE) }
            builder -> levelIndex = builderIndex
            levelIndex > i -> levelIndex--
        }
        sheet = if (sheet == Sheet.Levels) Sheet.Levels else sheet
    }

    // ---------- the lock and the stats ----------

    /** The stats from the last lock, for the Stats button. */
    private var lastStats: Sheet.Result? = null

    /** The build's shares locked: the result is recorded (a solve, a best, a machine) and kept for Stats. */
    private fun onLock(v: Verdict) {
        if (demo != null) { lastStats = null; return }   // the demo's build is no one's solve
        val m = metricsOf(board.tiles, board.lib)
        val best = saves.recordCheck(level.name, m, v.solved, machine = !level.lesson)
        if (v.solved) board.lib = libFor(levelIndex)
        lastStats = Sheet.Result(v, m, best, next = v.solved && levelIndex < firstCustom - 1)
    }

    /**
     * The Check / Stats button. Once the shares have locked, the stats; before, a build that can't run gets its
     * reasons, and one that can is listened to until it locks.
     */
    fun stats() {
        if (demo != null) return
        editor.cancel()
        if (board.lock != null) { lastStats?.let { sheet = it }; return }
        val pre = judge(board.graph, level, board.sol)
        if (pre.reasons.isNotEmpty() && (pre.rows.isEmpty() || !board.sol.ok)) {
            sheet = Sheet.Result(pre, metricsOf(board.tiles, board.lib), saves.best(level.name), next = false)
        } else editor.say("Listen: the ways out lock after one loop")
    }

    // ---------- sheets ----------

    fun showLevels() { sheet = Sheet.Levels }
    fun showText() { sheet = Sheet.Text }
    fun showBuilder() { if (inBuilder) sheet = Sheet.Builder }
    fun showMachines() { sheet = Sheet.Machines }
    fun showSettings() { sheet = Sheet.Settings }
    fun showRunes() { sheet = Sheet.Runes }

    /** Wireframe (white lines on dark) or wood; saved. */
    var wire: Boolean
        get() = Look.wire
        set(v) { Look.wire = v; saves.look = lookName(v); recipe = tuningOf(v); applyRecipe(); board.rebuild() }
    fun closeSheet() { sheet = null }

    /** Builds from a text code in place of this level's build; returns an error message, or null when built. */
    fun buildFromText(text: String): String? {
        val d = decodeGrid(text)
        val tiles = d.tiles ?: return d.error
        fitsLevel(tiles, level)?.let { return it }
        val known = libFor(levelIndex).defs.keys + d.machines.keys
        tiles.values.firstOrNull { it.kind == Kind.MACHINE && it.ref !in known }?.let { return "The text uses machine #${it.ref} without its build." }
        saves.addMachines(d.machines)
        board.lib = libFor(levelIndex)
        editor.replaceAll(tiles)
        board.refit()
        sheet = null
        editor.say("Built from text")
        return null
    }

    // ---------- machines ----------

    /** A machine to place: its name, the level it solves, what it's best at there, and its build. */
    class MachineChoice(val hash: String, val level: Int, val best: List<String>, val tiles: Map<Cell, Tile>)

    /**
     * The machines this level may use: each other solved level's best builds (one per metric, the same build once),
     * leaving out any that hold this level's own machine, and any whose ports don't line up across the middle.
     */
    fun machineChoices(): List<MachineChoice> {
        val lib = board.lib
        if (level.lesson) return emptyList()   // lessons are built piece by piece
        return (firstLevel until levelCount).filter { it != levelIndex }.flatMap { i ->
            val b = saves.best(levelAt(i).name) ?: return@flatMap emptyList()
            b.machines.mapNotNull { (h, what) ->
                val t = lib.tiles(h) ?: return@mapNotNull null
                if ((machinesUsed(t, lib) + h).any { lib[it]?.level == level.name }) return@mapNotNull null
                if (!com.schwii.divvyrune.engine.portsAligned(t, lib)) return@mapNotNull null   // its ports must line up
                MachineChoice(h, i, what, t)
            }
        }
    }

    /** Puts machine [hash] in the tray, ready to drag onto the board. */
    fun pickMachine(hash: String) {
        editor.hold(hash)
        sheet = null
        editor.say("Drag the machine onto the board")
    }

    /** Is machine [hash] an older build of its level, no longer one of its bests? */
    fun outdated(hash: String): Boolean {
        val m = saves.machine(hash) ?: return false
        val b = saves.best(m.level ?: return false) ?: return false
        return b.machines.none { it.first == hash }
    }

    /**
     * As a level opens, each outdated machine moves to the build that is now its level's best at what it was best at,
     * when that build has the same sides; one whose sides changed stays as it was.
     */
    private fun updateMachines() {
        val lib = board.lib
        fun sides(h: String) = lib.tiles(h)?.let { t ->
            buildGraph(t, Level("m", List(t.values.count { it.kind == Kind.SRC }) { Frac(1, 1) }, emptyList()), lib).ports
                .map { it.side to it.isInput }.toSet()
        }
        val swaps = board.tiles.filterValues { it.kind == Kind.MACHINE && it.ref != null && outdated(it.ref!!) }.mapNotNull { (c, t) ->
            val m = saves.machine(t.ref!!) ?: return@mapNotNull null
            val b = saves.best(m.level!!) ?: return@mapNotNull null
            // a machine best only at flow (no longer measured) moves to the fewest pieces
            val now = when (m.best.firstOrNull { it != "best flow" }) { "smallest area" -> b.areaBuild; else -> b.piecesBuild } ?: return@mapNotNull null
            if (sides(now) != sides(t.ref!!)) null else c to t.copy(ref = now)
        }
        if (swaps.isEmpty()) return
        editor.edit { swaps.forEach { (c, t) -> board.tiles[c] = t }; true }
        editor.say(if (swaps.size == 1) "A machine moved to its level's newer build" else "${swaps.size} machines moved to their levels' newer builds")
    }
}
