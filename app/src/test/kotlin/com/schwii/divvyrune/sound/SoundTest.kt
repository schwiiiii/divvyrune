package com.schwii.divvyrune.sound

import com.schwii.divvyrune.engine.CycleFinder
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Sim
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.levelNamed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

class SoundTest {
    private val ninths = ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. .."
    private val seventeenth = ".. .. .. .. .. .. IB ..\n.. BR LR LR LR LB TB ..\n.. BT RB RL BL TB TB ..\n.. CT3 CL3 BL BT TB TB ..\nBR CT5 SB5 SL7 LT CR5 X LB\nRT RL SR7 CL5 RB SR7 TL TB\n.. RB ST6 RT X TL .. TB\n.. TB TR LR CR6 LR LR CR6\n.. TB .. .. .. .. .. .."

    /** A level's build, its sim, and a score, run a tick at a time. */
    private inner class Run(code: String, val level: Level, seed: Int = 1) {
        val graph: Graph = decodeGrid(code).let { d -> buildGraph(d.tiles!!, level, com.schwii.divvyrune.engine.MachineLib(d.machines.mapValues { com.schwii.divvyrune.engine.MachineDef(it.value) })) }
        val sim = Sim(graph, level)
        val cycles = CycleFinder(sim).also { it.observe() }
        val score = Score(Random(seed))
        val number = com.schwii.divvyrune.engine.LEVELS.indexOf(level) + 1
        fun tick(right: Boolean, ahead: Float = 0f, locked: Boolean = right): List<Note> {
            sim.step(); cycles.observe()
            return score.tick(sim, graph, level, cycles.cycle, number, 17, { right }, locked = locked, tickSeconds = 1 / 3f, ahead = ahead)
        }
    }

    /** The default parts with [on] switched on, each playing its instrument: tests of a mechanism don't hang on the tuning. */
    private fun parts(vararg on: Pair<Role, Inst>) = Recipe.PARTS + on.associate { (r, i) -> r to Recipe.PARTS.getValue(r).copy(on = true, inst = i) }

    /** The semitone above C a frequency sits on. */
    private fun pitchClass(f: Float): Int = Math.floorMod((12 * log2(f / 130.8128)).roundToInt(), 12)

    @Test fun `a build makes notes from what its marbles do`() {
        val r = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = Recipe(parts = parts(Role.SPLIT to Inst.GLASS, Role.VANISH to Inst.KALIMBA, Role.APPEAR to Inst.TICK)) }
        val notes = (1..200).flatMap { r.tick(true) }
        assertTrue(notes.isNotEmpty())
        assertTrue("splits ring glass", notes.any { it.inst == Inst.GLASS })
        assertTrue("ways out play kalimba", notes.any { it.inst == Inst.KALIMBA })
        assertTrue("inputs tick", notes.any { it.inst == Inst.TICK })
        notes.forEach { assertTrue(it.gain > 0 && it.gain < 1 && it.freq > 20 && it.freq < 20000 && abs(it.pan) <= 1) }
    }

    @Test fun `every marble leaving is heard, from the first`() {
        for ((code, name) in listOf(ninths to "Ninths", seventeenth to "Seventeenth")) {
            val r = Run(code, levelNamed(name))
            repeat(300) {
                r.tick(false)
                val leaving = r.sim.ghosts.map { it.id }.toSet()
                val heard = r.score.flashes.filter { it.role == Role.VANISH && it.marble >= 0 }.map { it.marble }.toSet()
                assertEquals("$name tick ${r.sim.tick}", leaving, heard)
            }
        }
    }

    @Test fun `notes stay in the level's key and mode, and nothing pitched falls under the floor`() {
        val level = levelNamed("Ninths")
        val r = Run(ninths, level)
        val number = r.number
        val key = Math.floorMod((number - 1) * 7, 12)
        val mode = Recipe.MODES[(number - 1) * 5 / 17]
        val notes = (1..300).flatMap { r.tick(true) }
        notes.forEach { assertTrue("${pitchClass(it.freq)} in the mode on $key", Math.floorMod(pitchClass(it.freq) - key, 12) in mode) }
        notes.filter { it.inst != Inst.TICK && it.inst != Inst.HAT }.forEach { assertTrue("${it.freq} Hz", it.freq >= Recipe().floor) }
    }

    @Test fun `each way out has its own chord, an unfinished one hangs on a sus, and right ones resolve on the loop's start`() {
        val r = Run(ninths, levelNamed("Ninths"))
        val labels = LinkedHashSet<String>()
        repeat(120) { r.tick(false); labels += r.score.chord!!.label }
        assertTrue(labels.toString(), labels.size >= 3 && labels.all { it.endsWith("sus") })
        assertTrue(!r.score.solved)
        val c = r.cycles.cycle!!
        var resolvedAt = -1
        var bloom = emptyList<Note>()
        repeat(c.length + 1) {
            val n = r.tick(true)
            if (r.score.solved && resolvedAt < 0) { resolvedAt = r.sim.tick; bloom = n.filter { it.inst == Inst.BELL && it.gain == 0.12f } }
        }
        assertEquals(0, (resolvedAt - c.start - 1) % c.length)
        assertEquals(4, bloom.size)
        assertTrue(r.score.chord!!.right && !r.score.chord!!.label.endsWith("sus"))
        assertTrue("the room opens", r.score.mix.reverb > 0.5f && r.score.mix.echo > 0.5f)
    }

    @Test fun `each board state has its chord colour`() {
        val r = Run(ninths, levelNamed("Ninths"))
        r.score.recipe = Recipe(chordSettle = ChordColour.SUS2, chordCount = ChordColour.FIFTH, chordRight = ChordColour.ADD9, chordWrong = ChordColour.SIXTH)
        r.tick(false)
        assertEquals(Mood.SETTLE, r.score.mood)
        assertTrue(r.score.chord!!.label, r.score.chord!!.label.endsWith("sus2"))
        while (r.cycles.cycle == null) r.tick(false)
        repeat(r.cycles.cycle!!.length) { r.tick(false) }
        assertEquals(Mood.COUNT, r.score.mood)
        assertTrue(r.score.chord!!.label, r.score.chord!!.label.endsWith("5") && r.score.chord!!.tones.size == 2)
        repeat(r.cycles.cycle!!.length) { r.tick(false, locked = true) }
        assertEquals(Mood.WRONG, r.score.mood)
        assertTrue(r.score.chord!!.label, r.score.chord!!.label.endsWith("6"))
        repeat(r.cycles.cycle!!.length) { r.tick(true) }
        assertEquals(Mood.RIGHT, r.score.mood)
        assertTrue(r.score.chord!!.label, r.score.chord!!.label.endsWith("add9"))
    }

    /** The marbles' way-out notes over [ticks] ticks of Ninths under [recipe]. */
    private fun exitNotes(recipe: Recipe, ticks: Int = 90): List<Int> {
        val r = Run(ninths, levelNamed("Ninths"))
        r.score.recipe = recipe.copy(humanize = 0f, velocity = 0f)
        return (1..ticks).flatMap { r.tick(false).filter { n -> n.inst == recipe.part(Role.VANISH).inst }.map { n -> (12 * log2(n.freq)).roundToInt() } }
    }

    @Test fun `corners, splitters and a marble's own values move its pitch`() {
        val plain = exitNotes(Recipe())
        assertTrue(plain.isNotEmpty())
        assertEquals("the default sound is unchanged by moves that are off", plain, exitNotes(Recipe(turns = PitchMove.OFF, pitchBy = Attr.FIXED)))
        for (r in listOf(Recipe(turns = PitchMove.STEP), Recipe(turns = PitchMove.OWN), Recipe(turns = PitchMove.SET), Recipe(splitter = PitchMove.OWN),
            Recipe(splitter = PitchMove.SET), Recipe(splitter = PitchMove.OFF), Recipe(pitchBy = Attr.PATH, pitchSpan = 5), Recipe(pitchBy = Attr.OWN))) {
            assertNotEquals(r.changes(), plain, exitNotes(r))
        }
        // with nothing moving pitch, every marble from the one input leaves on the same chord's note
        val still = exitNotes(Recipe(splitter = PitchMove.OFF, exitChords = false, chordNotes = false))
        assertEquals(still.toString(), 1, still.map { Math.floorMod(it, 12) }.distinct().size)
    }

    @Test fun `randomize sets every value on its knob's range, keeps the master volume, and still plays`() {
        // every number in the tuning has a range to roll in, or is kept: a new value needs one
        val d = Recipe.serializer().descriptor
        for (i in 0 until d.elementsCount) {
            val name = d.getElementName(i)
            val k = d.getElementDescriptor(i).kind
            if (k == kotlinx.serialization.descriptors.PrimitiveKind.FLOAT) assertTrue(name, name in Randomize.FLOATS || name in Randomize.KEEP)
            if (k == kotlinx.serialization.descriptors.PrimitiveKind.INT) assertTrue(name, name in Randomize.INTS || name in Randomize.KEEP)
        }
        val base = Recipe(master = 0.37f)
        val rolls = (1..20).map { Randomize.roll(base, Random(it)) }
        assertEquals(20, rolls.toSet().size)
        for ((n, r) in rolls.withIndex()) {
            assertEquals(0.37f, r.master)
            assertTrue(r.mode.sevenNote && r.pitchBy != Attr.PITCH)
            assertTrue(r.tempo in 1f..8f && r.root in 36..60 && r.parts.size == Role.entries.size)
            val run = Run(ninths, levelNamed("Ninths"), seed = n).also { it.score.recipe = r }
            repeat(120) { run.tick(it % 3 == 0).forEach { x -> assertTrue("roll $n: ${x.freq} Hz", x.freq.isFinite() && x.freq > 0f && x.gain.isFinite()) } }
        }
    }

    @Test fun `a tuning reads back from what copy settings writes`() {
        val r = Recipe(master = 0.3f, turns = PitchMove.OWN, parts = Recipe.PARTS + (Role.JOIN to Recipe.PARTS.getValue(Role.JOIN).copy(inst = Inst.BELL)))
        val o = kotlinx.serialization.json.Json.parseToJsonElement(r.changes()) as kotlinx.serialization.json.JsonObject
        assertEquals(r, Recipe.fromChanges(o, Recipe()))
        assertEquals(null, Recipe.fromChanges(kotlinx.serialization.json.Json.parseToJsonElement("""{"nothing":1}""") as kotlinx.serialization.json.JsonObject, Recipe()))
        assertEquals(null, Recipe.fromChanges(kotlinx.serialization.json.Json.parseToJsonElement("""{"master":"loud"}""") as kotlinx.serialization.json.JsonObject, Recipe()))
    }

    @Test fun `every sound can be turned off, the build's own included`() {
        val r = Run(ninths, levelNamed("Ninths"))
        r.score.recipe = Recipe(parts = Role.entries.associateWith { Recipe.PARTS.getValue(it).copy(on = false) })
        val notes = (1..300).flatMap { r.tick(it > 150) }
        assertTrue("$notes", notes.isEmpty())
        // and on again: the pad, the solved bells and the loop's mark each play
        val on = Run(ninths, levelNamed("Ninths"))
        on.score.recipe = Recipe(parts = Recipe.PARTS + (Role.BEAT to Recipe.PARTS.getValue(Role.BEAT).copy(on = true, inst = Inst.MARIMBA)) +
            (Role.PAD to Recipe.PARTS.getValue(Role.PAD).copy(inst = Inst.GLASS)) + (Role.BLOOM to Recipe.PARTS.getValue(Role.BLOOM).copy(inst = Inst.KNOCK)))
        val all = (1..300).flatMap { on.tick(it > 150) }
        for (i in listOf(Inst.MARIMBA, Inst.GLASS, Inst.KNOCK)) assertTrue("$i", all.any { it.inst == i })
    }

    @Test fun `piles, ways out coming right and the loop being found each sound when on`() {
        val heard = HashSet<Role>()
        val notes = ArrayList<Note>()
        // two inputs joined into a pile of two, which a 2-way splitter deals apart
        val dealt = ".. IB ..\nIR CB3 ..\n.. ST5 .."
        for ((code, name) in listOf(seventeenth to "Seventeenth", ninths to "Ninths", dealt to "Two streams")) {
            val run = Run(code, levelNamed(name))
            run.score.recipe = Recipe(buildUp = false, parts = Recipe.PARTS + listOf(Role.GROW, Role.SCATTER, Role.CARRY)
                .associateWith { Recipe.PARTS.getValue(it).copy(on = true) } + parts(Role.RIGHT to Inst.COWBELL, Role.FOUND to Inst.DRUM).filterKeys { it == Role.RIGHT || it == Role.FOUND })
            notes += (1..400).flatMap { t -> run.tick(t > 200).also { heard += run.score.flashes.map { it.role } } }
        }
        for (r in listOf(Role.GROW, Role.SCATTER, Role.CARRY)) assertTrue("$r in $heard", r in heard)
        assertTrue("a way out comes right", notes.any { it.inst == Inst.COWBELL })
        assertTrue("the loop is found", notes.any { it.inst == Inst.DRUM })
    }

    @Test fun `single-note pile pitches sound each meeting as one note, the others a note per marble`() {
        val most = HashMap<PilePitch, Int>()
        for (p in PilePitch.entries) {
            val run = Run(seventeenth, levelNamed("Seventeenth"))
            run.score.recipe = Recipe(buildUp = false, ensemble = false, pilePitch = p, parts = parts(Role.STACK to Inst.BELL))
            repeat(400) {
                val bells = run.tick(false).filter { it.inst == Inst.BELL }
                val piles = run.score.flashes.filter { it.role == Role.STACK && it.node >= 0 }.map { it.node }.distinct().size
                bells.forEach { assertTrue(it.freq.isFinite() && it.freq > 20f) }
                if (piles > 0) most[p] = maxOf(most[p] ?: 0, bells.size - piles)
            }
        }
        for (p in listOf(PilePitch.SUM, PilePitch.MOD, PilePitch.SIZE)) assertEquals("$p", 0, most[p])
        for (p in listOf(PilePitch.EACH, PilePitch.RISE)) assertTrue("$p ${most[p]}", (most[p] ?: 0) > 0)
    }

    @Test fun `notes go out early by the output's delay, never before now`() {
        val synth = Synth(48000)
        synth.outputDelay = 0.1f
        synth.extraDelay = 0.05f
        val buf = FloatArray(Synth.BLOCK * 2)
        // a note due in 0.4 s starts 0.15 s early
        synth.play(listOf(Note(Inst.BELL, 440f, 0.5f, 0f, 0.3f, 0.4f)), Mix(master = 0.5f))
        fun firstSound(): Int { var at = 0; while (at < 48000) { synth.render(buf, Synth.BLOCK); val i = buf.indexOfFirst { abs(it) > 1e-6f }; if (i >= 0) return at + i / 2; at += Synth.BLOCK }; return -1 }
        val start = firstSound()
        assertTrue("started at sample $start", start in 11990..12010)
    }

    @Test fun `notes due sooner than the output's delay keep their spacing, and dropped notes never sound`() {
        fun firstSound(notes: List<Note>, drop: Boolean = false): Int {
            val synth = Synth(48000)
            synth.outputDelay = 0.25f
            synth.play(notes, Mix(master = 0.5f))
            if (drop) synth.drop()
            val buf = FloatArray(Synth.BLOCK * 2)
            var at = 0
            while (at < 48000) { synth.render(buf, Synth.BLOCK); val i = buf.indexOfFirst { abs(it) > 1e-6f }; if (i >= 0) return at + i / 2; at += Synth.BLOCK }
            return -1
        }
        fun click(gain: Float, delay: Float) = Note(Inst.BELL, 440f, gain, 0f, 0.3f, delay)
        // two notes 0.1 s apart, both due sooner than the lag: they start late together, still 0.1 s apart
        val a = firstSound(listOf(click(0.5f, 0.05f), click(0.5f, 0.15f)))
        val b = firstSound(listOf(click(0f, 0.05f), click(0.5f, 0.15f)))
        assertTrue("the first starts at once ($a)", a in 0..10)
        assertTrue("the second 0.1 s later (${b - a})", b - a in 4790..4810)
        assertEquals("a dropped note never sounds", -1, firstSound(listOf(click(0.5f, 0.3f)), drop = true))
    }

    @Test fun `a way out's marble sounds at its way out`() {
        val r = Run(ninths, levelNamed("Ninths"))
        var vanished = 0
        repeat(200) {
            r.tick(true)
            for (f in r.score.flashes.filter { it.role == Role.VANISH && it.marble >= 0 }) {
                vanished++
                assertTrue("a way out's marble sounds at its way out", r.graph.nodes[f.place].kind == com.schwii.divvyrune.engine.Kind.OUT)
            }
        }
        assertTrue(vanished > 10)
    }

    @Test fun `every instrument renders a finite sound`() {
        val synth = Synth(48000)
        for (i in Inst.entries) synth.play(listOf(Note(i, 220f, 0.5f, 0f, 0.5f)), Mix(master = 0.5f))
        val buf = FloatArray(48000 * 2)
        synth.render(buf, 48000)
        assertTrue(buf.all { it.isFinite() } && buf.any { abs(it) > 0.01f })
    }

    @Test fun `the drums sound and die away, and the bass ones stay low whatever note they get`() {
        val rate = 48000
        fun voice(i: Inst, f: Float): FloatArray {
            val v = Voice.of(Note(i, f, 0.5f, 0f, 1f), rate, 0)
            val l = FloatArray(rate * 4); val r = FloatArray(rate * 4)
            assertTrue("$i dies away", !v.render(l, r, l.size))
            return l
        }
        val drums = listOf(Inst.KICK, Inst.BOOM, Inst.TOM, Inst.TAIKO, Inst.RIM, Inst.RIDE, Inst.CRASH, Inst.CONGA, Inst.BONGO, Inst.CAJON, Inst.LOG)
        for (i in drums) {
            val l = voice(i, 220f)
            assertTrue("$i is finite and heard", l.all { it.isFinite() } && l.any { abs(it) > 0.05f })
        }
        for (i in listOf(Inst.KICK, Inst.BOOM, Inst.TAIKO)) for (f in listOf(110f, 440f, 1760f)) {
            // its body's pitch, from zero crossings after the hit's sweep
            val l = voice(i, f)
            val a = rate / 10; val b = a + rate / 5
            val crossings = (a until b).count { (l[it] < 0f) != (l[it + 1] < 0f) }
            val hz = crossings / 2f / ((b - a).toFloat() / rate)
            assertTrue("$i at $f Hz plays $hz Hz", hz < 150f)
        }
    }

    @Test fun `a part's pitch follows the note as far as it's set to`() {
        val score = Score(Random(1))
        val kick = Part(Inst.KICK, 0.5f, -1, 0.3f, PitchFrom.MARBLE)
        score.recipe = Recipe(parts = Recipe.PARTS + (Role.SPLIT to kick.copy(follow = 0f)))
        score.preview(Role.SPLIT).forEach { assertEquals("the kick's own pitch, an octave down", 55f / 2, it.freq, 0.001f) }
        score.recipe = Recipe(parts = Recipe.PARTS + (Role.SPLIT to kick))
        val notes = score.preview(Role.SPLIT).map { it.freq }
        assertEquals(3, notes.distinct().size)
        score.recipe = Recipe(parts = Recipe.PARTS + (Role.SPLIT to kick.copy(follow = 0.5f)))
        val half = score.preview(Role.SPLIT).map { it.freq }
        for (k in 0..2) assertEquals(sqrt(27.5 * notes[k]).toFloat(), half[k], 0.01f)
        assertEquals("the default follows the note", 1f, Part(Inst.BELL, 1f, 0, 1f, PitchFrom.MARBLE).follow)
    }

    @Test(timeout = 10_000) fun `a build with more ways out than chords still plays`() {
        val r = Run("IB .. .. .. .. .. .. ..\nTB TB TB TB TB TB TB TB", levelNamed("Ninths"))
        assertTrue(r.graph.exits.size > Recipe.FUNC.size)
        repeat(20) { r.tick(false) }
    }

    @Test fun `the sound lab copies only what it changed`() {
        assertEquals("{}", Recipe().changes())
        val r = Recipe(master = 0.3f, splitEvery = false, parts = Recipe.PARTS + (Role.JOIN to Recipe.PARTS.getValue(Role.JOIN).copy(inst = Inst.BELL)))
        val c = kotlinx.serialization.json.Json.parseToJsonElement(r.changes()).let { it as kotlinx.serialization.json.JsonObject }
        assertEquals(setOf("master", "splitEvery", "parts"), c.keys)
        assertEquals(setOf("JOIN"), (c["parts"] as kotlinx.serialization.json.JsonObject).keys)
        // and the whole tuning reads back as it was
        assertEquals(r, kotlinx.serialization.json.Json.decodeFromString(Recipe.serializer(), kotlinx.serialization.json.Json.encodeToString(Recipe.serializer(), r)))
    }

    @Test fun `the lab's rhythm switches let every splitter pass and converger entry sound`() {
        fun heard(r: Recipe): Pair<Int, Int> {
            val run = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = r }
            var passes = 0; var sounded = 0
            repeat(300) { t ->
                run.tick(true)
                if (t < 100) return@repeat
                val ids = run.sim.hops.filter { run.sim.n[it.from].kind == com.schwii.divvyrune.engine.Kind.SPLIT }.map { it.id }
                passes += ids.size
                sounded += ids.count { id -> run.score.flashes.any { it.marble == id && it.role == Role.SPLIT } }
            }
            return sounded to passes
        }
        val (once, all) = heard(Recipe(splitEvery = false, parts = parts(Role.SPLIT to Inst.GLASS)))
        assertTrue("once a round: $once of $all", once in 1 until all)
        val (every, all2) = heard(Recipe(parts = parts(Role.SPLIT to Inst.GLASS)))
        assertEquals(all2, every)
    }

    @Test fun `every preset plays real notes through the engine`() {
        for ((name, recipe) in Presets.ALL) {
            val run = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = recipe }
            var notes = 0
            repeat(300) { notes += run.tick(true).onEach { n -> assertTrue("$name: ${n.freq} Hz", n.freq.isFinite() && n.freq > 20f && n.gain.isFinite()) }.size }
            assertTrue("$name plays", notes > 100)
        }
        assertEquals(setOf(PitchMove.STEP, PitchMove.DEPTH), Presets.ALL.map { it.second.splitter }.toSet())
    }

    @Test fun `without exit chords every pitched note is on the chosen scale, by every splitter mode`() {
        for (mode in PitchMove.entries) for (cn in listOf(true, false)) for (scale in listOf(Scale.HIRAJOSHI, Scale.MINOR_PENTATONIC, Scale.DORIAN)) {
            val recipe = Recipe(exitChords = false, keyWalk = false, scale = scale, unfinishedScale = scale, splitter = mode, chordNotes = cn, turns = PitchMove.STEP, floor = 0f)
            val run = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = recipe }
            repeat(300) { t ->
                val notes = run.tick(t % 2 == 0)
                if (t < 20) return@repeat
                for (n in notes) {
                    if (n.inst == Inst.TICK || n.inst == Inst.HAT || n.inst == Inst.KNOCK) continue
                    val semis = Math.floorMod((12 * log2(n.freq / 2 / 440.0) + 69 - recipe.root).roundToInt(), 12)
                    assertTrue("$mode $scale: ${n.freq} Hz is $semis semitones up", semis in scale.steps.toList())
                }
            }
        }
    }

    @Test fun `the splitter's flip sounds when it's on`() {
        fun flips(on: Boolean): Int {
            val run = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = Recipe(parts = Recipe.PARTS + (Role.FLIP to Recipe.PARTS.getValue(Role.FLIP).copy(on = on)), buildUp = false) }
            var n = 0
            repeat(200) { run.tick(true); n += run.score.flashes.count { it.role == Role.FLIP } }
            return n
        }
        assertEquals(0, flips(false))
        assertTrue(flips(true) > 0)
    }

    @Test fun `drive and crush keep the output finite`() {
        val synth = Synth(44100).apply { drive = 1f; crush = 1f }
        val run = Run(ninths, levelNamed("Ninths"))
        val buf = FloatArray(44100 / 3 * 2)
        repeat(60) { synth.play(run.tick(true), run.score.mix); synth.render(buf, 44100 / 3); assertTrue(buf.all { it.isFinite() && kotlin.math.abs(it) <= 1f }) }
    }

    @Test fun `a splitter sounds once a round, when asked`() {
        val r = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = Recipe(splitEvery = false, parts = parts(Role.SPLIT to Inst.GLASS)) }
        repeat(200) { r.tick(true) }
        var rounds = 0; var heard = 0
        repeat(90) {
            r.tick(true)
            r.sim.hops.forEach { h -> val from = r.sim.n[h.from]; if (from.kind == com.schwii.divvyrune.engine.Kind.SPLIT && from.succ.indexOf(h.to) == from.succ.size - 1) rounds++ }
            r.sim.ghosts.forEach { g -> val from = r.sim.n[g.from]; if (g.item != null && from.kind == com.schwii.divvyrune.engine.Kind.SPLIT && from.succ.indexOf(g.to) == from.succ.size - 1) rounds++ }
            heard += r.score.flashes.count { it.role == Role.SPLIT && it.marble >= 0 }
        }
        assertTrue(rounds > 0)
        assertEquals(rounds, heard)
    }

    /** Brett's build: two machines, one inside the other's reach, and the settings that hid most of its splitters. */
    private val machines = "IB,../#c4fba3.0,#750a6e.3/CB7,TL;#c4fba3=..,IB,../RB,ST7,LB/TR,CB7,ST5;#750a6e=..,IB,../..,CB7,BL/CL7,ST7,BT/RT,ST7,LT"

    @Test fun `every marble crossing out of a splitter sounds, accents only make beats louder, at any marble speed`() {
        for (speeds in listOf(null, com.schwii.divvyrune.engine.SpeedRule(1, -1, 16, 16))) {
            val run = Run(machines, levelNamed("Quarter back"))
            val sim = Sim(run.graph, run.level, speeds)
            val cycles = CycleFinder(sim).also { it.observe() }
            run.score.recipe = Recipe(buildUp = false, accents = true, accentGain = 2f, ensemble = false, settle = false, parts = parts(Role.SPLIT to Inst.GLASS))
            var crossed = 0; var heard = 0
            repeat(300) {
                sim.step(); cycles.observe()
                val notes = run.score.tick(sim, run.graph, run.level, cycles.cycle, 1, 17, { true }, locked = true, tickSeconds = 1 / 3f)
                notes.forEach { assertTrue(it.gain > 0f) }
                val out = sim.crossings.filter { sim.n[it.from].kind == com.schwii.divvyrune.engine.Kind.SPLIT }
                crossed += out.size
                heard += out.count { c -> run.score.flashes.any { it.marble == c.id && it.role == Role.SPLIT } }
            }
            assertTrue(crossed > 300)
            assertEquals("speeds $speeds", crossed, heard)
        }
    }

    @Test fun `sounds and flashes come as the marble crosses the edge, halfway through its move`() {
        val run = Run(ninths, levelNamed("Ninths")).also { it.score.recipe = Recipe(buildUp = false, humanize = 0f, strum = 0f, parts = Recipe.PARTS + listOf(Role.PAD, Role.BLOOM, Role.BEAT).associateWith { r -> Recipe.PARTS.getValue(r).copy(on = false) }) }
        repeat(100) {
            val notes = run.tick(true)
            notes.forEach { assertEquals(0.5f / 3f, it.delay, 1e-4f) }
            run.score.flashes.forEach { assertEquals(0.5f / 3f, it.delay, 1e-4f) }
        }
    }

    @Test fun `a block with a sound plays its own instrument on its own note as each marble passes, and pulses`() {
        // the line passes a silent block below (1,0), and a kick above and a log drum below (3,0)
        val level = Level("blocks", listOf(com.schwii.divvyrune.engine.Frac(1, 1)), listOf(null))
        fun notesOf(code: String): Pair<List<Note>, List<Flash>> {
            val run = Run(code, level)
            run.score.recipe = Recipe(buildUp = false, parts = Recipe.PARTS + (Role.BLOCK to Recipe.PARTS.getValue(Role.BLOCK).copy(on = false)))
            val notes = ArrayList<Note>(); val flashes = ArrayList<Flash>()
            repeat(30) { notes += run.tick(false); flashes += run.score.flashes.filter { it.role == Role.BLOCK } }
            return notes to flashes
        }
        val silent = notesOf(".. .. .. K ..\nIR LR LR LR LR\n.. K .. K ..")
        assertTrue("blocks without a sound are silent", silent.second.isEmpty())
        val code = ".. .. .. K:kick ..\nIR LR LR LR LR\n.. K .. K:log+2 .."
        val (notes, flashes) = notesOf(code)
        val run = Run(code, level)
        val sounding = run.graph.nodes.indices.filter { run.graph.nodes[it].tile.sound != null }.toSet()
        assertEquals("the pulse goes to the blocks with a sound", sounding, flashes.filter { it.marble < 0 }.map { it.node }.toSet())
        // the lab can't switch it off or change it: its part is fixed
        assertTrue(Recipe(parts = mapOf(Role.BLOCK to Recipe.PARTS.getValue(Role.BLOCK).copy(on = false))).part(Role.BLOCK).on)
        val kicks = notes.filter { it.inst == Inst.KICK }; val logs = notes.filter { it.inst == Inst.LOG }
        assertTrue(kicks.size >= 10 && kicks.size == logs.size)
        // each its own note: the log two scale steps above the kick's
        assertEquals(1, kicks.map { it.freq }.distinct().size); assertEquals(1, logs.map { it.freq }.distinct().size)
        assertTrue(logs[0].freq > kicks[0].freq)
        // two blocks beside one cell: one marble, two sounds
        assertTrue(flashes.filter { it.marble >= 0 }.groupingBy { it.marble }.eachCount().values.all { it == 2 })
    }

    @Test fun `entering and leaving splitters, convergers, bridges and machines each sound when on`() {
        val more = listOf(Role.SPLIT_IN, Role.JOIN_OUT, Role.BRIDGE_IN, Role.BRIDGE_OUT, Role.MACHINE_IN, Role.MACHINE_OUT)
        val heard = HashMap<Role, Int>()
        for ((code, name) in listOf(ninths to "Ninths", machines to "Quarter back")) {
            val run = Run(code, levelNamed(name))
            run.score.recipe = Recipe(buildUp = false, parts = Recipe.PARTS + more.associateWith { Recipe.PARTS.getValue(it).copy(on = true) })
            repeat(200) { run.tick(true); run.score.flashes.filter { it.marble >= 0 }.forEach { heard.merge(it.role, 1, Int::plus) } }
        }
        for (r in more) assertTrue("$r in $heard", (heard[r] ?: 0) > 0)
        // a machine's sides: one marble enters per marble the build's input sends, and as many leave
        val run = Run(machines, levelNamed("Quarter back"))
        run.score.recipe = Recipe(buildUp = false, parts = Recipe.PARTS + more.associateWith { Recipe.PARTS.getValue(it).copy(on = true) })
        var ins = 0; var crossings = 0
        repeat(200) {
            run.tick(true)
            crossings += run.sim.crossings.count { run.graph.nodes[it.to].inPort != com.schwii.divvyrune.engine.NONE }
            ins += run.score.flashes.count { it.marble >= 0 && it.role == Role.MACHINE_IN }
        }
        assertEquals(crossings, ins)
    }

    @Test fun `the rune comes from the build`() {
        val a = Run(seventeenth, levelNamed("Seventeenth")).apply { repeat(5) { tick(false) } }
        val b = Run(seventeenth, levelNamed("Seventeenth"), seed = 9).apply { repeat(5) { tick(false) } }
        val c = Run(ninths, levelNamed("Ninths")).apply { repeat(5) { tick(false) } }
        assertEquals(17, a.score.tides.first().prime)
        assertEquals(3, c.score.tides.first().prime)
        assertEquals(a.score.tides.map { it.key to it.period }, b.score.tides.map { it.key to it.period })
        assertNotEquals(a.score.tides.map { it.key }, c.score.tides.map { it.key })
        assertTrue(a.score.ensemble.isNotEmpty())
    }

    @Test fun `a held rune stays where it is, and stays held when the rune changes`() {
        val r = Run(ninths, levelNamed("Ninths"))
        repeat(30) { r.tick(false) }
        var saved = emptyMap<String, Double>()
        r.score.onHolds = { saved = it }
        r.score.toggle("filter")
        val at = r.score.tides.first { it.key == "filter" }.angle
        val swell = r.score.tides.first { it.key == "swell" }.angle
        repeat(50) { r.tick(false) }
        assertEquals(at, r.score.tides.first { it.key == "filter" }.angle, 0.0)
        assertNotEquals(swell, r.score.tides.first { it.key == "swell" }.angle)
        assertEquals(setOf("filter"), saved.keys)
        val again = Run(ninths, levelNamed("Ninths"))
        again.score.setHolds(saved)
        repeat(5) { again.tick(false) }
        val t = again.score.tides.first { it.key == "filter" }
        assertTrue(t.held)
        assertEquals(at, t.angle, 0.0)
        again.score.toggle("filter")
        repeat(5) { again.tick(false) }
        assertNotEquals(at, again.score.tides.first { it.key == "filter" }.angle)
    }

    @Test fun `every marble reaching a way out is its own note, even when several arrive together`() {
        val r = Run(seventeenth, levelNamed("Seventeenth"))
        var together = 0
        repeat(300) {
            r.tick(true)
            val out = r.sim.crossings.filter { r.graph.nodes[it.to].kind == com.schwii.divvyrune.engine.Kind.OUT }
            val sounded = r.score.flashes.filter { it.role == Role.VANISH && it.marble >= 0 }
            assertEquals(out.map { it.id }.sorted(), sounded.map { it.marble }.sorted())
            if (out.groupBy { it.at }.values.any { it.size > 1 }) together++
        }
        assertTrue("some marbles leave at the same moment", together > 0)
    }

    @Test fun `notes worked out ahead keep their moments, and flashes keep theirs from when the tick is drawn`() {
        val a = Run(ninths, levelNamed("Ninths"), seed = 3)
        val b = Run(ninths, levelNamed("Ninths"), seed = 3)
        repeat(120) {
            val now = a.tick(true); val early = b.tick(true, ahead = 0.5f)
            assertEquals(now.size, early.size)
            now.zip(early).forEach { (x, y) -> assertEquals(x.delay + 0.5f, y.delay, 1e-5f) }
            assertEquals(a.score.flashes.map { it.delay }, b.score.flashes.map { it.delay })
        }
    }

    @Test fun `every instrument renders clean and dies away`() {
        val s = Synth(48000)
        val notes = Inst.entries.mapIndexed { i, inst -> Note(inst, 261.6f * 2f.pow(i / 12f), 0.3f, (i - 4) / 5f, 0.8f, i * 0.05f) }
        s.play(notes, Mix(master = 0.75f, reverb = 0.5f, echo = 0.4f, flange = 0.3f))
        val out = FloatArray(48000 * 2 * 3)
        s.render(out, 48000 * 3)
        assertTrue(out.all { it.isFinite() && abs(it) <= 1f })
        val first = out.copyOfRange(0, 48000)
        assertTrue("audible", sqrt(first.map { it * it }.average()) > 0.01)
        val later = FloatArray(48000 * 2 * 12)
        s.render(later, 48000 * 12)
        assertTrue("asleep after the tails", later.copyOfRange(later.size - 4800, later.size).all { it == 0f })
    }

    /** Plays a build through the synth as the game would. With DIVVYRUNE_WAV set, writes it there to listen to. */
    @Test fun `a build plays through the synth without clipping`() {
        val rate = 48000
        val r = Run(ninths, levelNamed("Ninths"))
        val synth = Synth(rate)
        val tick = rate / 3   // ½ speed: 3 ticks a second
        val seconds = System.getenv("DIVVYRUNE_WAV")?.let { 90 } ?: 20
        val pcm = FloatArray(rate * seconds * 2)
        var at = 0
        var k = 0
        while (at + tick <= rate * seconds) {
            // unfinished for the first half, then right
            val notes = r.tick(right = k++ * tick > rate * seconds / 2)
            synth.play(notes, r.score.mix)
            val buf = FloatArray(tick * 2)
            synth.render(buf, tick)
            buf.copyInto(pcm, at * 2)
            at += tick
        }
        assertTrue(pcm.all { it.isFinite() && abs(it) <= 1f })
        val loud = pcm.count { abs(it) > 0.95f }
        assertTrue("barely clips: $loud", loud < pcm.size / 1000)
        val rms = sqrt(pcm.map { it * it }.average())
        println("rms ${"%.3f".format(rms)} peak ${"%.3f".format(pcm.maxOf { abs(it) })}")
        assertTrue(rms > 0.01)
        System.getenv("DIVVYRUNE_WAV")?.let { writeWav(File(it), pcm, rate) }
    }

    private fun writeWav(f: File, pcm: FloatArray, rate: Int) {
        DataOutputStream(f.outputStream().buffered()).use { o ->
            fun i32(v: Int) { o.writeByte(v); o.writeByte(v shr 8); o.writeByte(v shr 16); o.writeByte(v shr 24) }
            fun i16(v: Int) { o.writeByte(v); o.writeByte(v shr 8) }
            o.writeBytes("RIFF"); i32(36 + pcm.size * 2); o.writeBytes("WAVEfmt "); i32(16); i16(1); i16(2); i32(rate); i32(rate * 4); i16(4); i16(16)
            o.writeBytes("data"); i32(pcm.size * 2)
            for (x in pcm) i16((x.coerceIn(-1f, 1f) * 32767).roundToInt())
        }
    }
}
