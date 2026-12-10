package com.schwii.divvyrune.board

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.CycleFinder
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.LETTERS
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.NONE
import com.schwii.divvyrune.engine.Sim
import com.schwii.divvyrune.engine.Cycle
import com.schwii.divvyrune.engine.Q
import com.schwii.divvyrune.engine.Verdict
import com.schwii.divvyrune.engine.exitRatios
import com.schwii.divvyrune.engine.judgeCount
import com.schwii.divvyrune.engine.Solution
import com.schwii.divvyrune.engine.Tiles
import com.schwii.divvyrune.engine.assignOutputs
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.MachineLib
import com.schwii.divvyrune.engine.dirTo
import com.schwii.divvyrune.engine.solve
import com.schwii.divvyrune.wood.ExitTone

/**
 * Everything the board shows: the level, its tiles and the derived graph, exact solution and live simulation,
 * plus the camera. [version] changes whenever the build changes; [frame] changes every animation frame.
 */
class BoardState(level: Level, tiles: Tiles, val density: Float = 1f, lib: MachineLib = MachineLib.EMPTY) {
    /** The machines builds here may use. */
    var lib = lib
        set(v) {
            val was = field; field = v
            // machines are named by their builds, so new ones change nothing already placed: only a machine that
            // was missing (or changed) means building again
            if (tiles.values.any { it.kind == Kind.MACHINE && it.ref != null && was.defs[it.ref] != v.defs[it.ref] }) rebuild()
        }
    /** Whether a machine is an older build of its level (shown on its block). */
    var outdated: (String) -> Boolean = { false }
    /** The label of the level a machine solves ("05", "C2"), if known. */
    var levelLabel: (String) -> String? = { null }
    /** The level a machine solves, if known: its rates are the machine's. */
    var levelOf: (String) -> Level? = { null }
    var level = level; private set
    var tiles = tiles; private set
    lateinit var graph: Graph; private set
    lateinit var sol: Solution; private set
    lateinit var sim: Sim; private set

    var version by mutableIntStateOf(0); private set
    var frame by mutableIntStateOf(0); private set

    /** Camera: screen position of cell (0, 0)'s corner, and the size of one cell, in pixels. */
    var ox = 0f; var oy = 0f; var z = 44f * density
    val minZ get() = 14f * density
    val maxZ get() = 96f * density
    var camVersion by mutableIntStateOf(0); private set

    /** Animation: ticks per second at speed 1, the speed multiplier, and how far between ticks this frame is. */
    var playing: Boolean
        get() = playingState
        set(v) { if (playingState && !v) halt(true); playingState = v }
    private var playingState by mutableStateOf(true)
    /** The speed multiplier: ¼, ½, 1 (the default) or 2. */
    var speed = 1f
        set(v) { if (field != v) { field = v; halt(true) } }
    var alpha = 1f; private set
    private var acc = 0f
    /** Each flipper's current angle, easing toward the channel it points at next. */
    val flipperAngles = HashMap<Int, Float>()

    /** Milliseconds into the animation of a single step, while paused. */
    private var stepMs = STEP_MS

    /** Node index of the way out each final output A, B, C takes, or -1 when none does (see [assignOutputs]). */
    var outNode = IntArray(0); private set
    /** Each final output's share of the marbles counted so far, sampled while the count runs: the readout sparklines. */
    var hist = List(0) { ArrayDeque<Float>() }; private set

    /**
     * The count. Nothing shows while the build settles; then every marble that leaves counts towards each way out's
     * share ("2/7": two of the seven marbles that left so far left here), for one whole loop, and then the shares lock
     * ([lock]): that's when a build is solved. Live, the loop is heard first ([CycleFinder] spots it as it comes round
     * again) and the next one is counted; with [com.schwii.divvyrune.sound.Recipe.countAhead] the loop is found
     * before play and its first pass counted. A build that doesn't repeat within
     * [com.schwii.divvyrune.sound.Recipe.lockWait] seconds (at ×1) locks on the exact solve instead.
     */
    class Lock(val tick: Int, val ratios: Map<Int, Q>, val verdict: Verdict, val seenAt: Float = 0f)
    var lock by mutableStateOf<Lock?>(null); private set
    /** Each node's marbles out when the count began, and the tick it began; null before. */
    private var base: IntArray? = null
    private var baseTick = -1
    /** Marbles that crossed out by each way out before this tick, and when the count began (crossings, as heard and seen). */
    private var outBefore = IntArray(0)
    private var outBase = IntArray(0)
    /** The loop found before play (with countAhead), or null. */
    private var aheadCycle: Cycle? = null
    /** Called when the shares lock, with the verdict. */
    var onLock: ((Verdict) -> Unit)? = null

    /** Called after every tick of live play (not Check's), for the sound. */
    var onLiveTick: (() -> Unit)? = null
    /**
     * Called when the sound's notes not yet heard no longer fit: play paused or changed speed ([same] true: the sound
     * goes on with [soundSim], now a copy of [sim]) or the run restarted (false: a new sim).
     */
    var onHalt: ((same: Boolean) -> Unit)? = null

    /**
     * The sound's own copy of the run, a few ticks ahead of [sim] while playing, so notes can go out as early as the
     * output lags and still each sound at its exact moment. The board shows [sim]; flashes wait for their tick.
     */
    lateinit var soundSim: Sim; private set
    lateinit var soundCycles: CycleFinder; private set
    fun stepSound() { soundSim.step(); soundCycles.observe() }
    private val laterFlashes = ArrayDeque<Pair<Int, List<com.schwii.divvyrune.sound.Flash>>>()
    /** Flashes [sounds] from tick [tick] of [soundSim] once the board shows that tick. */
    fun flashAt(tick: Int, sounds: List<com.schwii.divvyrune.sound.Flash>) { if (sounds.isNotEmpty()) laterFlashes += tick to sounds }
    /** How long ago (s) the tick just shown was due: frames come when they come. */
    val lateSeconds get() = if (playing) acc / 1000f else 0f

    private fun halt(same: Boolean) {
        if (!::sim.isInitialized) return
        soundSim = sim.copy(); soundCycles = cycles.copy(soundSim)
        laterFlashes.clear()
        onHalt?.invoke(same)
    }

    /** After a live tick: the sound catches up, then what it heard for this tick flashes. */
    private fun liveTick() {
        onLiveTick?.invoke()
        while (laterFlashes.isNotEmpty() && laterFlashes.first().first <= sim.tick) flash(laterFlashes.removeFirst().second, acc)
    }

    /** A sound that just played, for the board to flash: when (on [clockMs]), what made it, and how loud. */
    class Pulse(val at: Float, val role: com.schwii.divvyrune.sound.Role, val gain: Float)
    /** Recent sounds by the piece (node) that made them, and by the marble (item id). */
    val piecePulses = HashMap<Int, Pulse>()
    val marblePulses = HashMap<Int, Pulse>()
    /** A burst due to start at [at] (on [clockMs]) for [role]: from marble [marble] (-1: none), or else piece [place]. */
    class Burst(val at: Float, val role: com.schwii.divvyrune.sound.Role, val gain: Float, val marble: Int, val place: Int)
    /** Bursts heard but not yet drawn: the renderer starts each where its marble is when its time comes. */
    val bursts = ArrayList<Burst>()
    /** A marble's path to light at [at] (on [clockMs]), in its colour as it leaves ([path]: its routes, see `route`). */
    class Glow(val at: Float, val role: com.schwii.divvyrune.sound.Role, val gain: Float, val marble: Int, val path: LongArray)
    /** Paths heard but not yet lit: the renderer takes each when its time comes. */
    val glows = ArrayList<Glow>()
    /** Milliseconds of animation so far, for the flashes. */
    var clockMs = 0f; private set

    /** Flashes what just sounded. */
    fun flash(sounds: List<com.schwii.divvyrune.sound.Flash>, lateMs: Float = 0f) {
        for (f in sounds) {
            val p = Pulse(clockMs - lateMs + f.delay * 1000f, f.role, f.gain)   // as it's heard: when the marble crosses
            if (f.node >= 0) piecePulses[f.node] = p
            if (f.marble >= 0) marblePulses[f.marble] = p
            if ((f.marble >= 0 || f.lone) && recipe.part(f.role).shows.any { it in BURSTS }) bursts += Burst(p.at, f.role, f.gain, f.marble, f.place)
            if (f.path != null && com.schwii.divvyrune.sound.Visual.PATH in recipe.part(f.role).shows) glows += Glow(p.at, f.role, f.gain, f.marble, f.path)
        }
        if (bursts.size > 256) bursts.removeAll { clockMs - it.at > 1000f }
        if (glows.size > 256) glows.removeAll { clockMs - it.at > 1000f }
        if (marblePulses.size > 64) marblePulses.values.removeAll { clockMs - it.at > 1000f }
        if (piecePulses.size > 64) piecePulses.values.removeAll { clockMs - it.at > 1000f }
    }

    /**
     * The warble: how strongly the sound's flange sweeps now (0–1, gliding to its target like the synth's) and where
     * its slow sweep is (0–1, turning at the flange's rate). The board ripples gently with it.
     */
    var warble = 0f; private set
    var warblePhase = 0.0; private set
    private var warbleTarget = 0f
    private var warbleHz = 0.11f

    /** The flange heads for [amount] (0–1), sweeping at [hz]. */
    fun warbleTo(amount: Float, hz: Float) { warbleTarget = amount.coerceIn(0f, 1f); warbleHz = hz }

    /** The shares have locked right: every target has a way out meeting it, and the build is solved. */
    val exitsRight get() = lock?.verdict?.solved == true

    /** The view's size in pixels, once laid out. */
    var viewW = 0f; private set
    var viewH = 0f; private set

    /**
     * The sound's tuning, for the sound lab's experiments that change the board: marble speeds (live play only; a
     * change restarts the run) and piles drawn as one drop.
     */
    var recipe = com.schwii.divvyrune.sound.Recipe()
        set(v) {
            val was = field; field = v
            if ((speedRule(v) != speedRule(was) || v.countAhead != was.countAhead) && ::sim.isInitialized) restartSim()
        }

    private fun speedRule(r: com.schwii.divvyrune.sound.Recipe): com.schwii.divvyrune.engine.SpeedRule? {
        fun dir(s: com.schwii.divvyrune.sound.Speed) = when (s) { com.schwii.divvyrune.sound.Speed.SLOW -> -1; com.schwii.divvyrune.sound.Speed.FAST -> 1; else -> 0 }
        return com.schwii.divvyrune.engine.SpeedRule(dir(r.speedSplit), dir(r.speedJoin), r.slowest, r.fastest).takeIf { it.on }
    }

    /** Whether marbles move at their own speeds now (live play with the speed experiment on). */
    val speeding get() = sim.speeds?.on == true

    /** The scale degree a marble carries (from the sound), for bindings. */
    var pitchOf: (Int) -> Int? = { null }

    /**
     * Where marble [it] (travelling in a pile of [pile]) stands on [a], from 0 (least) to 1 (most): speed and pile on
     * a log scale (speed between the slowest and fastest the lab allows, pile from 1 to 16), pitch across the lowest to
     * highest degree, path over 40 cells, input by number, its own a value spread evenly by its number. FIXED is 1.
     */
    fun attr(a: com.schwii.divvyrune.sound.Attr, it: com.schwii.divvyrune.engine.Item?, pile: Int = 1): Float {
        if (it == null) return if (a == com.schwii.divvyrune.sound.Attr.FIXED) 1f else 0f
        return com.schwii.divvyrune.sound.attrValue(a, it, pile, recipe, level.inputs.size, if (a == com.schwii.divvyrune.sound.Attr.PITCH) pitchOf(it.id) else null)
    }

    init { rebuild() }

    fun setBuild(level: Level, tiles: Tiles) { this.level = level; this.tiles = tiles; rebuild() }

    /**
     * After a change to what the build sounds like, not what it does (a block's sound): the graph takes the new tiles,
     * the run goes on as it was.
     */
    fun retune() {
        graph = buildGraph(tiles, level, lib)
        version++
    }

    fun rebuild() {
        graph = buildGraph(tiles, level, lib)
        sol = solve(graph, level)
        restartSim()
        version++
    }

    /** Watches the live simulation for its loop, so steps can be counted from the loop's start. */
    lateinit var cycles: CycleFinder; private set

    private fun restartSim() {
        sim = Sim(graph, level, speedRule(recipe)).also { it.paths = true }
        cycles = CycleFinder(sim).also { it.observe() }
        flipperAngles.clear()
        acc = 0f
        outNode = assignOutputs(graph, level, sol)
        hist = List(level.out.size) { ArrayDeque() }
        piecePulses.clear(); marblePulses.clear(); bursts.clear(); glows.clear()
        stepMs = STEP_MS
        lock = null; base = null; baseTick = -1
        outBefore = IntArray(graph.nodes.size); outBase = IntArray(graph.nodes.size)
        aheadCycle = if (recipe.countAhead && countable) {
            val s = sim.copy(); val f = CycleFinder(s, waitTicks).also { it.observe() }
            while (f.cycle == null && s.tick < waitTicks) { s.step(); f.observe() }
            f.cycle
        } else null
        halt(false)
        countStep()
    }

    /** Whether the build can be counted: every input placed, nothing to fix, and an exact solve. */
    val countable get() = sol.ok && graph.errCount == 0 && level.inputs.indices.all { k -> graph.nodes.any { it.kind == Kind.SRC && it.inputId == k } }

    /** Whether everything the inputs send leaves the build (by the exact solve): no dead end piles marbles up. */
    private val nothingPiles get() = graph.exits.fold(Q.ZERO) { a, e -> a + sol.flow[e] } == level.totalInput

    /** How many ticks a build that never repeats plays before it locks on the exact solve. */
    private val waitTicks get() = (recipe.lockWait * recipe.tempo).toInt().coerceIn(1, com.schwii.divvyrune.engine.MAX_CYCLE_TICKS)

    /** The loop the count goes by: found before play, or heard by [finder]. */
    private fun loopFor(finder: CycleFinder?) = if (recipe.countAhead) aheadCycle else finder?.cycle

    /** The ticks the count starts and locks at, for loop [c]: its first pass known ahead, else the pass after it's heard. */
    private fun planOf(c: Cycle) = if (recipe.countAhead) c.start to c.start + c.length else c.start + c.length to c.start + 2 * c.length

    /** The tick the shares lock at, as far as [finder] (or the loop found ahead) can tell yet; null: not known yet. */
    private fun lockTickBy(finder: CycleFinder?, tick: Int): Int? = loopFor(finder)?.let { planOf(it).second } ?: waitTicks.takeIf { tick >= it }

    /** After a live tick: the count starts, or locks, when it's due. */
    private fun countStep() {
        if (lock != null || !countable) return
        val c = loopFor(cycles)
        if (c != null) {
            val (from, _) = planOf(c)
            if (base == null && sim.tick >= from) {
                base = IntArray(sim.n.size) { sim.n[it].sunk }; baseTick = sim.tick
                outBase = outBefore.copyOf().also { o -> for (x in sim.crossings) if (sim.n[x.to].kind == Kind.OUT) o[x.to]++ }
            }
            if (base != null && sim.tick >= baseTick + c.length) lockNow(IntArray(sim.n.size) { sim.n[it].sunk - base!![it] })
        } else if (sim.tick >= waitTicks) lockNow(null)
    }

    private fun lockNow(left: IntArray?) {
        val v = judgeCount(graph, level, sol, left)
        // the board shows the lock as the last marble it counts crosses out (partway through this tick)
        val last = sim.crossings.filter { sim.n[it.to].kind == Kind.OUT }.maxOfOrNull { it.at } ?: 0f
        lock = Lock(sim.tick, exitRatios(graph, level, sol, left), v, last)
        onLock?.invoke(v)
    }

    /** Runs the build silently until its shares lock (or [maxTicks] pass): for tests and previews. */
    fun runToLock(maxTicks: Int = com.schwii.divvyrune.engine.MAX_CYCLE_TICKS) {
        val end = sim.tick + maxTicks
        while (lock == null && countable && sim.tick < end) { step(); if (sim.tick % 8 == 0) sampleHist(); liveTick() }
        alpha = 1f; acc = 0f   // the tick it stopped at, shown whole (not where the last frame left off)
        frame++
    }

    /** Whether the shares have locked by tick [tick] of the sound's run (as far as can be told then). */
    fun lockedAt(tick: Int): Boolean {
        if (!countable) return false
        val due = lockTickBy(if (::soundCycles.isInitialized) soundCycles else cycles, tick) ?: return false
        return tick >= due
    }

    /**
     * Whether the way out at node [e] is right at tick [tick] of the sound's run: never before the shares lock, then
     * as the exact solve says (the count over a loop always agrees with it).
     */
    fun rightAt(e: Int, tick: Int): Boolean {
        if (!countable) return false
        val due = lockTickBy(if (::soundCycles.isInitialized) soundCycles else cycles, tick) ?: return false
        if (tick < due) return false
        if (loopFor(if (::soundCycles.isInitialized) soundCycles else cycles) == null && !nothingPiles) return false
        val r = exitRatios(graph, level, sol, null)[e] ?: return false
        return toneOf(e, r) != ExitTone.BAD
    }

    private fun sampleHist() {
        val b = base ?: return
        if (lock != null) return
        val total = graph.exits.sumOf { sim.n[it].sunk - b[it] }
        if (total == 0) return
        hist.forEachIndexed { id, h ->
            val i = outNode[id]
            h.addLast(if (i >= 0) (sim.n[i].sunk - b[i]).toFloat() / total else 0f)
            if (h.size > HIST) h.removeFirst()
        }
    }

    /** Remembers the view's size; the first time, centres the build in it. */
    fun setView(w: Float, h: Float) {
        val first = viewW == 0f
        viewW = w; viewH = h
        if (first) fit(w, h)
    }

    /** Centres the build in the view. */
    fun refit() { if (viewW > 0f) fit(viewW, viewH) }

    /** Centres the build in a [w] × [h] view. */
    fun fit(w: Float, h: Float) {
        val cx: Float; val cy: Float
        if (tiles.isEmpty()) { cx = 0.5f; cy = 0.5f } else {
            cx = (tiles.keys.minOf { it.x } + tiles.keys.maxOf { it.x } + 1) / 2f
            cy = (tiles.keys.minOf { it.y } + tiles.keys.maxOf { it.y } + 1) / 2f
        }
        ox = w / 2 - cx * z; oy = h / 2 - cy * z
        camVersion++
    }

    /** One-finger pan: shifts the view by (dx, dy) pixels. */
    fun pan(dx: Float, dy: Float) { ox += dx; oy += dy; camVersion++ }

    /** Two-finger pan and pinch: keeps the point under the fingers' centre fixed while zooming. */
    fun panZoom(cx: Float, cy: Float, zoom: Float, dx: Float, dy: Float) {
        val nz = (z * zoom).coerceIn(minZ, maxZ)
        val wx = (cx - ox) / z; val wy = (cy - oy) / z
        z = nz; ox = cx - wx * nz + dx; oy = cy - wy * nz + dy
        camVersion++
    }

    fun screenX(x: Int) = ox + (x + 0.5f) * z
    fun screenY(y: Int) = oy + (y + 0.5f) * z
    fun cellAt(sx: Float, sy: Float) = Cell(kotlin.math.floor((sx - ox) / z).toInt(), kotlin.math.floor((sy - oy) / z).toInt())

    /** Ticks a second at ×1 (the sound lab's tempo sets it). */
    var ticksPerSecond = TICKS_PER_SECOND

    /** Advances the simulation by [dtMs] of real time at [ticksPerSecond] times [speed]. */
    fun advance(dtMs: Float) {
        clockMs += dtMs.coerceAtMost(100f)
        val dt = dtMs.coerceAtMost(100f) / 1000f
        warble += (warbleTarget - warble) * (1 - kotlin.math.exp(-dt / 0.5f))
        warblePhase = (warblePhase + warbleHz * dt) % 1.0
        if (playing) {
            val tickMs = 1000f / (ticksPerSecond * speed)
            acc += dtMs.coerceAtMost(100f)
            while (acc >= tickMs) { acc -= tickMs; step(); if (sim.tick % 8 == 0) sampleHist(); liveTick() }
            alpha = acc / tickMs
        } else if (stepMs < STEP_MS) {
            stepMs += dtMs.coerceAtMost(100f)
            alpha = (stepMs / STEP_MS).coerceAtMost(1f)
        }
        frame++
    }

    /** While paused: one tick on, animated. */
    fun stepOnce() {
        if (playing) return
        acc = 0f
        step()
        if (sim.tick % 8 == 0) sampleHist()
        liveTick()
        stepMs = 0f; alpha = 0f
        frame++
    }

    /** One tick, then note the side each marble entered its cell from, so it can follow the right curve. */
    fun step() {
        for (x in sim.crossings) if (sim.n[x.to].kind == Kind.OUT) outBefore[x.to]++
        sim.step()
        cycles.observe()
        countStep()
        if (speeding) return   // marbles at their own speeds carry their own paths
        sim.n.forEachIndexed { i, sn ->
            for (it in sn.items) {
                if (it.pf == i || it.at == i) continue
                it.prevIn = if (sim.n[it.pf].kind == Kind.SRC) NONE else it.curIn
                it.curIn = sideTo(i, it.pf)
                it.at = i
            }
        }
    }

    fun sideTo(i: Int, j: Int) = sideBetween(graph, i, j)

    /** Where node [i] sends its [k]th marble next: a splitter deals its pile in turns from where its flipper points. */
    fun exitSide(i: Int, k: Int = 0): Int {
        val n = sim.n[i]
        if (n.kind == Kind.OUT || n.succ.isEmpty()) return NONE
        return sideTo(i, if (n.kind == Kind.SPLIT) n.succ[(n.rr + k) % n.succ.size] else n.succ[0])
    }


    /** The live step as players read it: "step 3 of 18" once the loop has shown, the tick until then. */
    fun stepLabel(): String {
        val c = cycles.cycle ?: return "tick ${sim.tick}"
        val k = c.step(sim.tick) ?: return "tick ${sim.tick}"
        return "step $k of ${c.length}"
    }

    /** Input [k]'s measured rate so far (marbles per tick), or null before the first tick. */
    fun inputRate(k: Int): Double? = if (sim.tick > 0) sim.emittedBy.getOrElse(k) { 0 }.toDouble() / sim.tick else null

    /** Final output [id]'s tag: its share counted so far, locked, or null while the build settles (see [exitTag]). */
    fun outTag(id: Int): Pair<String, ExitTone>? = outNode.getOrElse(id) { -1 }.takeIf { it >= 0 }?.let { exitTag(it) }

    /** The label burned onto an input block. */
    fun labelOf(i: Int): String? {
        val n = graph.nodes[i]
        if (n.kind != Kind.SRC) return null
        val r = level.inputs.getOrNull(n.inputId)
        return level.inputLabel(n.inputId) + if (r != null && z >= 34f * density && !level.anyRate) " $r" else ""
    }

    /** Which output way out [i] serves ("A"), or "rest" for what no output takes. */
    fun exitName(i: Int): String = outNode.indexOf(i).let { if (it < 0) "rest" else LETTERS[it].toString() }

    /**
     * The tag on way out [i]: nothing while the build settles; while the count runs, how many of the marbles that
     * left so far left here ("2/7"); once locked, its share ("1/4"), and whether that's right: it meets its output's
     * target share, or it's the one way out carrying exactly the rest. "?" for a build that can't run.
     */
    fun exitTag(i: Int): Pair<String, ExitTone>? {
        if (!countable) return "?" to ExitTone.BAD
        lock?.takeIf { sim.tick > it.tick || alpha >= it.seenAt }?.let { l ->
            val r = l.ratios[i] ?: Q.ZERO
            val tone = toneOf(i, r)
            return (if (level.anyRate) (if (tone == ExitTone.OK) "✓" else "✗") else r.toString()) to tone
        }
        if (base == null || level.anyRate) return null   // the early lessons show no numbers
        if (sim.tick <= baseTick) return "0/0" to ExitTone.COUNT
        return "${shownOut(i) - outBase[i]}/${graph.exits.sumOf { shownOut(it) - outBase[it] }}" to ExitTone.COUNT
    }

    /**
     * How many marbles have left by way out [i] as the board shows it: those leaving this tick count once they cross
     * the edge (at [alpha] = their crossing's moment, as their sounds and flashes come), so a count goes up by more
     * than one only when that many leave at once.
     */
    private fun shownOut(i: Int): Int = outBefore[i] + sim.crossings.count { it.to == i && it.at <= alpha }

    /** Whether share [r] at way out [i] is right: its output's target share, or exactly the rest's on the one way out left. */
    private fun toneOf(i: Int, r: Q): ExitTone {
        val total = level.totalInput
        val id = outNode.indexOf(i)
        return when {
            id >= 0 && level.anyRate -> if (r > Q.ZERO) ExitTone.OK else ExitTone.BAD
            id >= 0 -> if (level.out[id].let { it == null || it.q / total == r }) ExitTone.OK else ExitTone.BAD
            graph.exits.count { it !in outNode } == 1 && !level.rest.isZero && level.rest / total == r -> ExitTone.REST
            else -> ExitTone.BAD
        }
    }

    companion object {
        /** How many samples a sparkline holds. */
        const val HIST = 120
        /** How long a single step takes to play out. */
        const val STEP_MS = 280f
        /** Ticks a second at speed 1. */
        const val TICKS_PER_SECOND = 6f
    }
}

/**
 * The side of node [i] facing node [j], its neighbour in the graph. In one grid it's where [j]'s cell lies; across a
 * machine's edge it's the side the machine's input or way out is on.
 */
fun sideBetween(g: com.schwii.divvyrune.engine.Graph, i: Int, j: Int): Int {
    val a = g.nodes[i]; val b = g.nodes[j]
    return when {
        a.frame == b.frame -> dirTo(a.local, b.local)
        a.portView != null && a.portSide != NONE -> a.portSide
        b.portView != null && b.portSide != NONE -> com.schwii.divvyrune.engine.opp(b.portSide)
        else -> dirTo(a.cell, b.cell)
    }
}

/** The visuals drawn as bursts: they fly from where the marble was when its sound played. */
val BURSTS = setOf(com.schwii.divvyrune.sound.Visual.GLOW, com.schwii.divvyrune.sound.Visual.RING, com.schwii.divvyrune.sound.Visual.SHARDS,
    com.schwii.divvyrune.sound.Visual.SPLATTER, com.schwii.divvyrune.sound.Visual.SPARKS)
