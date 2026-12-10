package com.schwii.divvyrune.sound

import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Cross
import com.schwii.divvyrune.engine.DX
import com.schwii.divvyrune.engine.DY
import com.schwii.divvyrune.engine.Cycle
import com.schwii.divvyrune.engine.Graph
import com.schwii.divvyrune.engine.Item
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.NONE
import com.schwii.divvyrune.engine.Sim
import com.schwii.divvyrune.engine.route
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.serialization.Serializable

/**
 * The instruments the synth plays: melodic ones, then percussion. Unpitched and bass ones ([pitched] false) ignore the
 * floor. [home] is the instrument's own pitch (Hz), where a part that doesn't follow the note ([Part.follow] 0) plays.
 * The drums fold any pitch they're given into their own range by octaves, so a kick stays a kick.
 */
enum class Inst(val pitched: Boolean = true, val home: Float = 220f) {
    PLUCK, TICK(false), BELL, KALIMBA, MARIMBA, GLASS, FELT, HAT(false), KNOCK,
    SHAKER(false), CLAP(false), SNARE(false), DRUM, BLOCK, COWBELL,
    KICK(false, 55f), BOOM(false, 45f), TOM(true, 150f), TAIKO(false, 70f), RIM(false, 1700f), RIDE(false, 400f), CRASH(false, 400f),
    CONGA(true, 260f), BONGO(true, 420f), CAJON(false, 80f), LOG(true, 300f),
}

/** One sound to start, [delay] seconds after its tick: [gain] before the mix, [pan] from -1 (left) to 1 (right). */
class Note(val inst: Inst, val freq: Float, val gain: Float, val pan: Float, val decay: Float, val delay: Float = 0f)

/**
 * Where the effects are heading: overall level, the lowpass cutoff (Hz), how much goes to the room and the echo, the
 * echo's feedback and time (s), the flange's mix and sweep rate (Hz), and the low lift (overtones that let a phone's
 * small speaker suggest the bass). The synth glides to each.
 */
data class Mix(
    val master: Float = 0f, val cutoff: Float = 18000f, val reverb: Float = 0f, val echo: Float = 0f,
    val echoFeedback: Float = 0.3f, val echoTime: Float = 0.5f, val flange: Float = 0f, val flangeRate: Float = 0.11f,
    val lift: Float = 0f,
)

/**
 * What sets off a sound. The marbles, each as it crosses the edge between two cells: leaving an input ([APPEAR]),
 * leaving a splitter ([SPLIT], every marble or once a round) or entering one ([SPLIT_IN]), entering a converger
 * ([JOIN], every marble or only from its first input) or leaving one ([JOIN_OUT]), entering or leaving a bridge
 * ([BRIDGE_IN], [BRIDGE_OUT]) or a machine through its sides ([MACHINE_IN], [MACHINE_OUT]), entering a cell beside a
 * block that has a sound of its own (once for each such block, [BLOCK]: the block's instrument on the block's note),
 * leaving the build
 * ([VANISH]), marbles meeting in one cell, a splitter's turn moving on to its next exit,
 * a marble joining a pile already there ([GROW]), a pile dealt apart into different cells ([SCATTER]), a pile moving on
 * together ([CARRY]). The build's own ([marble] false, no pitch source: they play the chord): the chord held under
 * each bar ([PAD]), the bells when every way out comes right ([BLOOM]), a low note on each loop's first step
 * ([BEAT]), one way out coming right ([RIGHT], its chord's root), the build finding its loop ([FOUND]).
 */
enum class Role(val marble: Boolean = true) {
    APPEAR, SPLIT, JOIN, VANISH, STACK, FLIP, PAD(false), BLOOM(false), BEAT(false), GROW, SCATTER, CARRY, RIGHT(false), FOUND(false),
    SPLIT_IN, JOIN_OUT, BRIDGE_IN, BRIDGE_OUT, MACHINE_IN, MACHINE_OUT, BLOCK,
}

/** A scale or mode: its steps in semitones from the root. Chords need the seven-note ones. */
enum class Scale(val label: String, val steps: IntArray) {
    LYDIAN("Lydian", intArrayOf(0, 2, 4, 6, 7, 9, 11)),
    IONIAN("Ionian", intArrayOf(0, 2, 4, 5, 7, 9, 11)),
    MIXOLYDIAN("Mixolydian", intArrayOf(0, 2, 4, 5, 7, 9, 10)),
    DORIAN("Dorian", intArrayOf(0, 2, 3, 5, 7, 9, 10)),
    AEOLIAN("Aeolian", intArrayOf(0, 2, 3, 5, 7, 8, 10)),
    MAJOR_PENTATONIC("Major pentatonic", intArrayOf(0, 2, 4, 7, 9)),
    MINOR_PENTATONIC("Minor pentatonic", intArrayOf(0, 3, 5, 7, 10)),
    HIRAJOSHI("Hirajoshi", intArrayOf(0, 2, 3, 7, 8));
    val sevenNote get() = steps.size == 7
}

/**
 * How a piece moves the pitch of a marble passing through it, by the piece's step s, counted in what marbles carry
 * (chord notes or scale steps, [Recipe.chordNotes]). A splitter's branches: STEP: a 2-way keeps or goes up 2s, a 3-way
 * goes down s, keeps or goes up s. FAN: up s or down s (a 3-way's middle keeps). DEPTH: a 2-way keeps or goes up, a
 * 3-way down, keeps or up, by a step that grows with how many splitters deep it is (× s). OWN: the same, each splitter
 * by its own step (s × its number in board order), so two seldom undo each other. SET: the pitch becomes the
 * splitter's own note (s × its number) plus the branch. A belt corner: STEP up s on a left turn, down s on a right;
 * DEPTH and OWN the same by their steps; SET its own note. OFF: no change.
 */
enum class PitchMove { OFF, STEP, FAN, DEPTH, OWN, SET }

/** A chord's colour: a triad (with a 7th where convergers and [Recipe.sevenths] add one), sus2, sus4, 7th, add9, 6th, or a bare fifth. */
enum class ChordColour(val label: String) { PLAIN(""), SUS2("sus2"), SUS4("sus"), SEVENTH("7"), ADD9("add9"), SIXTH("6"), FIFTH("5") }

/** Where the build is: settling, counting its loop, its shares locked right, or locked wrong. Each has its chord colour. */
enum class Mood { SETTLE, COUNT, RIGHT, WRONG }

/** Where a role's pitch comes from: the marble's own, which input / branch / converger side / way out, height on the board, or the root. */
enum class PitchFrom { MARBLE, WHICH, BOARD, ROOT }

/**
 * How a pile's marbles (several sounding the same role from one cell in one tick) are pitched. EACH: every marble its
 * own note, together. STRUM: their own notes, strummed up from the lowest. RISE: up the chord from the lowest, a chord
 * note per marble, strummed. SUM: one note, their degrees added. MOD: one note, that sum within the first octave.
 * SIZE: one note, the lowest moved up a chord note per marble past the first.
 */
enum class PilePitch { EACH, STRUM, RISE, SUM, MOD, SIZE }

/**
 * Something about a marble a value can follow (a binding): nothing ([FIXED]), its speed, how many marbles travel with
 * it, the note it carries, how many cells it has come, which input it came from, or a value of its own.
 */
enum class Attr { FIXED, SPEED, PILE, PITCH, PATH, INPUT, OWN }

/** What a piece does to the speed of a marble leaving it (a sound lab experiment). */
enum class Speed { OFF, SLOW, FAST }

/**
 * What the board shows when a sound plays: the piece pulsing ([PULSE]), a ring rippling out from the marble like a
 * drop ([RIPPLE]), a soft light ([GLOW]), a thin shockwave ring ([RING]), glass shards flying out ([SHARDS]), paint
 * thrown out in drops that land and fade ([SPLATTER]), electric sparks crackling out ([SPARKS]). Bursts fly the way
 * the marble was going. [PATH] (way out only) lights the whole way the marble came, in its colour, fading.
 */
enum class Visual { PULSE, RIPPLE, GLOW, RING, SHARDS, SPLATTER, SPARKS, PATH }

/** What colour a sound's visuals are: its sound's own, its marble's, or white. */
enum class FlashColour { SOUND, MARBLE, WHITE }

/** How one role sounds: its own instrument, level, octave, ring (s) and pitch source, and what it shows. */
@Serializable data class Part(
    val inst: Inst, val vol: Float, val oct: Int, val decay: Float, val from: PitchFrom, val on: Boolean = true,
    val shows: List<Visual> = listOf(Visual.PULSE, Visual.RIPPLE),
    /** How far its pitch follows the note: 1 the note's own, 0 the instrument's own ([Inst.home]), between the two. */
    val follow: Float = 1f,
)

/**
 * A sound that played this tick, for the board to show: the piece that made it, the marble (if any), how loud, how
 * many seconds into the tick, the piece its marble was at ([place]), and whether it came from a piece alone, with no
 * marble ([lone]), and for a marble leaving the build, the way it came ([path]: its routes, see [route]).
 */
class Flash(
    val node: Int, val marble: Int, val role: Role, val gain: Float, val delay: Float = 0f, val place: Int = node, val lone: Boolean = false,
    val path: LongArray? = null,
)

/** The chord playing: its notes as scale degrees, whether its way out is right yet, and a name ("IV", "Vsus"). */
class Chord(val tones: IntArray, val right: Boolean, val label: String)

/**
 * The sound's tuning, as tuned in the sound lab ("Brett's chords"); the defaults are the game's sound, and the in-app
 * sound lab changes them live. Degrees count notes of the level's mode from its root; marbles carry an index into the
 * chord's notes, kept within [low]..[high] scale degrees' worth.
 */
@Serializable data class Recipe(
    /** The key's root (MIDI note, sounding an octave up); each level moves it round the circle of fifths. */
    val root: Int = 48,
    val low: Int = -16,
    val high: Int = 8,
    val reverb: Float = 1f,
    val softness: Float = 0.21249302f,
    /** The most notes ringing at once in the synth; past it the oldest is cut. */
    val synthVoices: Int = 52,
    /** A chord lasts at least this many ticks: a short loop plays each chord for several passes. */
    val minChordTicks: Int = 8,
    /** While the spread tide is wide, a round of chords adds the first chord's relative. */
    val relativeChord: Boolean = true,
    /** Between the notes of a pile's strum, seconds. */
    val strum: Float = 0.10030422f,
    val humanize: Float = 0.0018617881f,
    val master: Float = 1f,
    /** How far the tides swing (0: they hold still). */
    val drift: Float = 1f,
    /** How slowly the tides turn: their periods scale by 10^tide. */
    val tide: Float = 1f,
    val space: Float = 0.55473155f,
    val weight: Float = 0.683754f,
    val lift: Float = 0.29512408f,
    /** Pitched notes below this many Hz move up an octave at a time, so a phone's speaker can play them. */
    val floor: Float = 0f,
    /** A splitter sounds for every marble it passes (off: once a round, as its turn wraps). */
    val splitEvery: Boolean = true,
    /** A converger sounds for every marble entering it (off: only for marbles from its first input). */
    val joinEvery: Boolean = true,
    /** Sounds come in one at a time as a build starts (a marble leaving always sounds). */
    val buildUp: Boolean = false,
    /** Each way out owns a chord (off: plain scales, [scale] once solved and [unfinishedScale] before). */
    val exitChords: Boolean = true,
    /** Each level moves the key round the circle of fifths. */
    val keyWalk: Boolean = true,
    /** The mode darkens across the levels, Lydian to Aeolian (off: [mode]). */
    val modeWalk: Boolean = true,
    val mode: Scale = Scale.IONIAN,
    val scale: Scale = Scale.MAJOR_PENTATONIC,
    val unfinishedScale: Scale = Scale.HIRAJOSHI,
    /** Marbles carry chord notes (off: scale steps): what pitch moves count in. */
    val chordNotes: Boolean = true,
    /** How splitters move a marble's pitch, and their step (see [PitchMove]). */
    val splitter: PitchMove = PitchMove.STEP,
    val splitStep: Int = 1,
    /** How belt corners move a marble's pitch, and their step. */
    val turns: PitchMove = PitchMove.OFF,
    val turnStep: Int = 1,
    /** A marble's notes bend by up to [pitchSpan] steps as [pitchBy] goes from least to most (FIXED: no bend). */
    val pitchBy: Attr = Attr.FIXED,
    val pitchSpan: Int = 4,
    /** How far apart the inputs' pitches start (chord notes or scale steps). */
    val inputSpacing: Int = 1,
    /** Accents spread evenly through the loop play louder, by [accentGain] (off: every beat alike). Nothing goes quiet. */
    val accents: Boolean = false,
    /** A marble that has come a long way rings longer. */
    val pathRing: Boolean = true,
    /** Darker and quieter while the build settles; the sound opens once it finds its loop. */
    val settle: Boolean = false,
    /** Sounds sit left or right by where they are on the board (off: centred). */
    val pan: Boolean = true,
    /** Sounds show on the board, each as its [Part.shows] picks (off: nothing shows). */
    val marbleFlash: Boolean = true,
    /** Ticks a second at the default speed. */
    val tempo: Float = 2.4525967f,
    /**
     * The count (not the sound, but tried here): off, the loop is heard come round before the next pass is counted;
     * on, it's found before play, so the count runs over the first pass as soon as the build settles.
     */
    val countAhead: Boolean = false,
    /** Seconds (at ×1) a build that never repeats plays before its shares lock on the exact solve. */
    val lockWait: Float = 300f,
    /** Saturation and bit crush on the way out, 0 to 1. */
    val drive: Float = 0f,
    val crush: Float = 0f,
    /** How loud a beat on the loop's accents plays, with [accents], against every other beat. */
    val accentGain: Float = 1.0039014f,
    /** How much each note's loudness varies at random, either way. */
    val velocity: Float = 0.21541218f,
    /** With [buildUp], a new kind of sound comes in every this many ticks (or every loop, if shorter). */
    val buildStep: Int = 16,
    /** How much louder a pile sounding as one note ([pilePitch] SUM, MOD, SIZE) gets each time its count doubles. */
    val repeatBoost: Float = 0.25f,
    /** The rune's ensemble: more voices doubling splits, joins and inputs, each fading in and out on its own tide. */
    val ensemble: Boolean = true,
    val ensembleVol: Float = 0.8f,
    /** With [settle]: how loud, and how open the filter is, while the build settles. */
    val settleVol: Float = 0.29593852f,
    val settleOpen: Float = 0.1837684f,
    /** How far left and right sounds sit, with [pan]. */
    val panWidth: Float = 1f,
    /** Convergers colour the chords with a 7th. */
    val sevenths: Boolean = true,
    /** The chords' colour while the build settles, while its loop is counted, once it locks right, once it locks wrong. */
    val chordSettle: ChordColour = ChordColour.SUS4,
    val chordCount: ChordColour = ChordColour.SUS4,
    val chordRight: ChordColour = ChordColour.PLAIN,
    val chordWrong: ChordColour = ChordColour.SUS4,
    /** How bright the filter is (× this), and how much more goes to the room. */
    val brightness: Float = 1.35f,
    val roomExtra: Float = 0.2f,
    /** The rune's voices are glassy (off: wooden). */
    val glassyVoices: Boolean = true,
    /** How far each tide moves its part of the sound: filter brightness, swell loudness, stereo spread, flange mix, echo feedback. */
    val filterTide: Float = 0.5f,
    val swellTide: Float = 0.49957678f,
    val spreadTide: Float = 0.49895704f,
    val flangeMax: Float = 1f,
    val echoTide: Float = 0.5f,
    /** How fast the flange sweeps, against its usual rate. */
    val flangeSpeed: Float = 0.9846016f,
    /** How much goes to the room before every way out is right, and after (× [space]). */
    val roomBefore: Float = 0.8169023f,
    val roomSolved: Float = 0.54932576f,
    /** How much goes to the echo before every way out is right, and after (× [space]), and how much each repeat feeds back. */
    val echoBefore: Float = 0.4485094f,
    val echoSolved: Float = 0.48630002f,
    val echoFeedback: Float = 0.5386986f,
    /** The synth's bus: the room's size and damping, the echo repeats' darkening (Hz), the flange's feedback. */
    val roomSize: Float = 0.70713633f,
    val roomDamp: Float = 0.32363197f,
    val echoTone: Float = 300f,
    val flangeFeedback: Float = 0.39125478f,
    /** The compressor's threshold and the gain after it, and the low cut under everything (Hz). */
    val compress: Float = 1f,
    val makeup: Float = 0.95316035f,
    val lowCut: Float = 10f,
    /**
     * Experiments, all off by default. Speed: leaving a splitter or converger a marble's speed is multiplied by the
     * piece's ratio, slower (× 1/ways) or faster (× ways) ([speedSplit], [speedJoin]), multiplying along its path and
     * held between 1/[slowest] and [fastest] cells a tick. Live play only: Check keeps one cell a tick.
     */
    val speedSplit: Speed = Speed.FAST,
    val speedJoin: Speed = Speed.SLOW,
    val slowest: Int = 16,
    val fastest: Int = 16,
    /**
     * A pile is drawn as one drop, as wide as the cube root of its marble count (a real drop's size), up to
     * [pileMax] marbles across; warmer with [pileTint].
     */
    val pileBall: Boolean = true,
    val pileMax: Float = 2.5f,
    val pileTint: Boolean = false,
    /** What a drop's size follows: its pile (the cube root of its count), FIXED (every drop one marble's size), or another [Attr] between 1× and [pileMax]. */
    val dropBy: Attr = Attr.PILE,
    /** The splitter shows where its next marble goes (the wood flipper, the lit branch in wireframe). */
    val splitterHighlight: Boolean = false,
    /** Marbles leave a fading trail, [trailLong] cells long (FIXED) or from [trailShort] to [trailLong] as [trailBy] goes from least to most. */
    val trailBy: Attr = Attr.SPEED,
    val trailShort: Float = 1.0198779f,
    val trailLong: Float = 2.00616f,
    /** Marbles coloured by [colourBy] (FIXED: glass), round the hue wheel from [hueStart] by up to [hueSpan] degrees. */
    val colourBy: Attr = Attr.SPEED,
    val hueStart: Float = 200f,
    val hueSpan: Float = 300f,
    /** How a pile's marbles are pitched when they sound together. */
    val pilePitch: PilePitch = PilePitch.STRUM,
    /** The colour of what a sound shows (each sound's visuals are its [Part.shows]). */
    val flashColour: FlashColour = FlashColour.MARBLE,
    /** How big a burst (glow, ring, shards, splatter, sparks) is: [burstBig] (FIXED), or [burstSmall] to [burstBig] as [burstBy] goes from least to most. */
    val burstBy: Attr = Attr.SPEED,
    val burstSmall: Float = 0.2f,
    val burstBig: Float = 2f,
    val parts: Map<Role, Part> = PARTS,
) {
    fun part(r: Role) = if (r == Role.BLOCK) PARTS.getValue(r) else parts[r] ?: PARTS.getValue(r)

    /** What differs from [base] (the game's own sound), as JSON (each changed part whole): what the sound lab copies out. */
    fun changes(base: Recipe = Recipe()): String = changesOf(base).toString()

    private fun changesOf(baseRecipe: Recipe): kotlinx.serialization.json.JsonObject {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val mine = json.encodeToJsonElement(serializer(), this) as kotlinx.serialization.json.JsonObject
        val base = json.encodeToJsonElement(serializer(), baseRecipe) as kotlinx.serialization.json.JsonObject
        val out = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for ((k, v) in mine) {
            if (k == "parts") {
                val p = (v as kotlinx.serialization.json.JsonObject).filter { (r, x) -> (base[k] as kotlinx.serialization.json.JsonObject)[r] != x }
                if (p.isNotEmpty()) out[k] = kotlinx.serialization.json.JsonObject(p)
            } else if (base[k] != v) out[k] = v
        }
        return kotlinx.serialization.json.JsonObject(out)
    }

    companion object {
        /** Each look's own sound as the game ships it; the wood look starts as the wireframe's. */
        val WIRE by lazy { Recipe() }
        val WOOD by lazy { WIRE }
        fun defaultFor(wire: Boolean) = if (wire) WIRE else WOOD

        /**
         * A tuning read from what [changes] writes (each part whole), over [base]; null if it isn't one: not a tuning's
         * JSON, or naming nothing a tuning has.
         */
        fun fromChanges(o: kotlinx.serialization.json.JsonObject, base: Recipe): Recipe? = runCatching {
            val j = kotlinx.serialization.json.Json { encodeDefaults = true; ignoreUnknownKeys = true }
            val names = (0 until serializer().descriptor.elementsCount).map { serializer().descriptor.getElementName(it) }.toSet()
            require(o.isEmpty() || o.keys.any { it in names })
            val b = j.encodeToJsonElement(serializer(), base) as kotlinx.serialization.json.JsonObject
            val m = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(b)
            for ((k, v) in o) m[k] = if (k == "parts") kotlinx.serialization.json.JsonObject((b[k] as kotlinx.serialization.json.JsonObject) + (v as kotlinx.serialization.json.JsonObject)) else v
            j.decodeFromJsonElement(serializer(), kotlinx.serialization.json.JsonObject(m))
        }.getOrNull()

        /** What the sound lab copies out: what differs in each look's tuning from that look's own sound. */
        fun changes(wood: Recipe, wire: Recipe): String = kotlinx.serialization.json.JsonObject(
            mapOf("wood" to wood.changesOf(WOOD), "wire" to wire.changesOf(WIRE))
        ).toString()

        /**
         * A tuning saved before each look had its own, made current: splitter modes carried their units (CHORD and
         * HYBRID chord notes, DEPTH and FAN scale steps; the old split step only moved FAN), the wireframe swapped
         * wooden instruments for glassy ones ([skin], unless switched off) and hung wrong ways out on sus chords
         * (unless switched off). The result plays as the wireframe did.
         */
        fun fromOld(o: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
            fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val m = o.toMutableMap()
            fun put(k: String, v: Any) { m[k] = when (v) { is Boolean -> kotlinx.serialization.json.JsonPrimitive(v); is Number -> kotlinx.serialization.json.JsonPrimitive(v); else -> kotlinx.serialization.json.JsonPrimitive(v.toString()) } }
            val old = str("splitter") ?: "CHORD"
            when (old) {
                "CHORD" -> { put("splitter", "STEP"); m.remove("splitStep") }
                "HYBRID" -> { put("splitter", "DEPTH"); m.remove("splitStep") }
                "DEPTH" -> { put("splitter", "DEPTH"); put("chordNotes", false); m.remove("splitStep") }
                "FAN" -> { put("splitter", "FAN"); put("chordNotes", false); put("splitStep", str("splitStep")?.toIntOrNull() ?: 3) }
            }
            val glassy = str("wireSkin") != "false"
            m.remove("wireSkin")
            if (!glassy) put("glassyVoices", false)
            if (str("susChords") == "false") for (k in listOf("chordSettle", "chordCount", "chordWrong")) put(k, "PLAIN")
            m.remove("susChords")
            val parts = o["parts"] as? kotlinx.serialization.json.JsonObject
            if (parts != null && glassy) m["parts"] = kotlinx.serialization.json.JsonObject(parts.mapValues { (_, p) ->
                val po = p as? kotlinx.serialization.json.JsonObject ?: return@mapValues p
                val i = (po["inst"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.let { n -> Inst.entries.firstOrNull { it.name == n } }
                if (i == null) po else kotlinx.serialization.json.JsonObject(po + ("inst" to kotlinx.serialization.json.JsonPrimitive(Score.skin(i, true).name)))
            })
            return kotlinx.serialization.json.JsonObject(m)
        }

        val PARTS = mapOf(
            Role.APPEAR to Part(Inst.HAT, 0.21399768f, 0, 1.1946539f, PitchFrom.WHICH, on = false),
            Role.SPLIT to Part(Inst.COWBELL, 0.13209479f, -1, 3.2099829f, PitchFrom.MARBLE, on = false, shows = emptyList()),
            Role.JOIN to Part(Inst.BLOCK, 0.2021679f, -1, 0.96886915f, PitchFrom.MARBLE, on = false),
            Role.VANISH to Part(Inst.GLASS, 0.22472562f, 0, 1.9173756f, PitchFrom.MARBLE, shows = listOf(Visual.RING, Visual.SPLATTER, Visual.PATH)),
            Role.STACK to Part(Inst.TICK, 0.49688858f, 0, 1.9941137f, PitchFrom.ROOT, on = false),
            Role.FLIP to Part(Inst.HAT, 0.13465081f, 0, 2.0134444f, PitchFrom.BOARD, on = false),
            // the build's own sounds: ring is the longest they hold (the pad and the beat hold a bar, up to it)
            Role.PAD to Part(Inst.PLUCK, 0.120719396f, -1, 1.467279f, PitchFrom.ROOT),
            Role.BLOOM to Part(Inst.BELL, 0.12f, 1, 2.4f, PitchFrom.ROOT),
            Role.BEAT to Part(Inst.BELL, 0.16487831f, 0, 1.380146f, PitchFrom.ROOT),
            Role.GROW to Part(Inst.SHAKER, 0.3f, 0, 1.26228f, PitchFrom.MARBLE, on = false),
            Role.SCATTER to Part(Inst.SHAKER, 0.3f, 1, 1.316879f, PitchFrom.MARBLE, on = false),
            Role.CARRY to Part(Inst.HAT, 0.15f, -1, 0.1f, PitchFrom.BOARD, on = false),
            Role.RIGHT to Part(Inst.COWBELL, 0.25f, 0, 0.4f, PitchFrom.ROOT, on = false),
            Role.FOUND to Part(Inst.GLASS, 0.21477365f, 2, 4f, PitchFrom.ROOT, on = false),
            Role.SPLIT_IN to Part(Inst.HAT, 0.1163119f, 0, 0.20230012f, PitchFrom.ROOT, on = false),
            Role.JOIN_OUT to Part(Inst.COWBELL, 0.14797667f, -1, 0.2697671f, PitchFrom.MARBLE, on = false, shows = emptyList()),
            Role.BRIDGE_IN to Part(Inst.BLOCK, 0.2f, 0, 0.15f, PitchFrom.BOARD, on = false),
            Role.BRIDGE_OUT to Part(Inst.BLOCK, 0.2f, 1, 0.15f, PitchFrom.BOARD, on = false),
            Role.MACHINE_IN to Part(Inst.BELL, 0.25f, 0, 0.8f, PitchFrom.MARBLE, on = false),
            Role.MACHINE_OUT to Part(Inst.BELL, 0.25f, 1, 0.8f, PitchFrom.MARBLE, on = false),
            // a block's own sound: its instrument and note are the block's; this sets the rest, and the lab doesn't change it
            Role.BLOCK to Part(Inst.BLOCK, 0.3f, 0, 0.6f, PitchFrom.ROOT, shows = listOf(Visual.PULSE)),
        )
        /** The order roles come in as a build plays. A marble leaving is always heard. */
        val LAYERS = listOf(Role.SPLIT, Role.JOIN, Role.STACK, Role.APPEAR, Role.FLIP, Role.GROW, Role.SCATTER, Role.CARRY,
            Role.SPLIT_IN, Role.JOIN_OUT, Role.BRIDGE_IN, Role.BRIDGE_OUT, Role.MACHINE_IN, Role.MACHINE_OUT, Role.BLOCK)
        /** How far DEPTH and HYBRID move a marble, by how many splitters deep its splitter is. */
        val DEPTH_STEPS = intArrayOf(1, 2, 4, 3, 5, 6)
        /** The modes, bright to dark, walked across the levels. */
        val MODES = listOf(Scale.LYDIAN, Scale.IONIAN, Scale.MIXOLYDIAN, Scale.DORIAN, Scale.AEOLIAN).map { it.steps }
        /** A path's length (mod 7) to a chord: I, IV, V, vi, ii, iii, vii. */
        val FUNC = intArrayOf(0, 3, 4, 5, 1, 2, 6)
        val ROMAN = listOf("I", "ii", "iii", "IV", "V", "vi", "vii°")
    }
}

/** A voice the rune adds to a role, fading in and out on its own tide. */
class Layer(val role: Role, val inst: Inst)

/**
 * A rune: one slow tide. It turns at (the build's loop) × [prime] × an irrational number, so no two tides ever line up.
 * [glyph] is which rune it shows; a held tide stays where it is.
 */
class Tide(
    val key: String, val glyph: Int, val prime: Int, val period: Double, var angle: Double, var held: Boolean,
    scale: Double = Score.TIDE_SCALE, private val drift: Float = 1f,
) {
    /** How far it turns each tick (radians). */
    val step = 2 * PI / (period * scale)
    val value get() = sin(angle) * drift
    /** Where it is [alpha] of the way to the next tick: held, where it's held. */
    fun angleAt(alpha: Float) = if (held) angle else angle + step * alpha
}

/**
 * Turns the live simulation into notes. Each tick it reads what the marbles did (appeared, split, joined, met in one
 * cell, left) and plays it through the build's harmony, rhythm and rune.
 *
 * Harmony: each level has its key (the circle of fifths, level by level) and mode (Lydian darkening to Aeolian across
 * the levels). Each way out owns a chord, its root from the length of the path into it (two ways out never share
 * one). The build plays its chords in rounds, each chord for as many passes of the loop as it takes to last
 * [Recipe.minChordTicks]; while the spread tide is wide a round adds one more chord, the first one's relative. A way
 * out that isn't right yet hangs on a sus chord; once every way out is right, a bell chord rings and the room and echo
 * open. Convergers colour the chords with a 7th. Marbles carry an index into the chord's notes: a 2-way splitter keeps
 * it or moves it up two chord notes, a 3-way moves it down one, keeps it, or moves it up one. Marbles meeting in one
 * cell strum bells, one note per marble up the chord. Every other pitch is held to the chord.
 *
 * Rhythm: each piece plays at its own rate. A splitter sounds once a round (as its turn wraps to its first exit), a
 * converger once per turn of its first input, inputs fully on the loop's accents (spread evenly through it) and as
 * soft ghost notes between them, and ways out every time a marble leaves. Off-beats are softer; a marble that has come
 * a long way rings longer. Sounds come in one at a time as the build starts (a marble leaving always sounds). How many
 * sound at once breathes with the swell tide.
 *
 * Behind it all are the tides: filter, swell, stereo spread, flange, echo, and the ensemble's voices coming and going,
 * all from the build: the ensemble from its pieces, the periods from the primes in the level's rates, its piece counts
 * and its loop, their starting points from how long it takes to settle.
 */
class Score(private val random: Random = Random.Default) {
    /** The tuning; a new one applies from the next tick. */
    var recipe = Recipe()
        set(v) { if (v != field) { field = v; levelKey = "" } }
    private val tone = HashMap<Int, Int>()   // each marble's index into the chord's notes
    private val born = HashMap<Int, Int>()   // the tick each marble appeared
    private var sim: Sim? = null

    /** Goes on with [copy] (a [Sim.copy] of the sim it was hearing) as if it were the same sim: marbles keep their notes. */
    fun follow(copy: Sim) { sim = copy }
    private var graph: Graph? = null
    private var cycle: Cycle? = null
    private var levelKey = ""
    private var nodeX = DoubleArray(0)
    private var nodeY = DoubleArray(0)
    private var x0 = 0.0
    private var x1 = 1.0
    private var y1 = 0.0
    private var clock = 0L
    private var exits = IntArray(0)
    private var prog = IntArray(0)
    private var splitters = 0
    private var convergers = 0
    private var bridges = 0
    private var ports = 0   // machines' inputs and ways out
    /** The blocks with a sound beside each node's cell (in the same grid: the board's, or one machine's inside). */
    private var blocksBeside: Array<IntArray> = emptyArray()

    /** Whether the build has the pieces that make [role]'s sound. */
    private fun has(role: Role) = when (role) {
        Role.SPLIT, Role.SPLIT_IN -> splitters > 0
        Role.JOIN, Role.JOIN_OUT -> convergers > 0
        Role.BRIDGE_IN, Role.BRIDGE_OUT -> bridges > 0
        Role.MACHINE_IN, Role.MACHINE_OUT -> ports > 0
        Role.BLOCK -> blocksBeside.any { it.isNotEmpty() }
        else -> true
    }
    private var mode = Recipe.MODES[1]
    /** The scale playing now: the mode with exit chords, else the solved or unfinished scale. */
    private var sc = Recipe.MODES[1]
    /** How many splitters deep each node is. */
    private var depth = IntArray(0)
    /** Each splitter's and each belt corner's number among its kind, in board order (from 1). */
    private var own = IntArray(0)
    /** Each belt's turn: 1 left, -1 right, 0 straight on. */
    private var turn = IntArray(0)
    private var inputs = 1
    private var key = 0

    var tides: List<Tide> = emptyList(); private set
    var ensemble: List<Layer> = emptyList(); private set
    /** Every way out was right at the last loop's start. */
    var solved = false; private set
    var chord: Chord? = null; private set
    /** Where the build was at the last loop's start, which colours its chords. */
    var mood = Mood.SETTLE; private set
    var mix = Mix(); private set
    /** The sounds that played on the last tick, for the board to flash. */
    var flashes: List<Flash> = emptyList(); private set

    private var holds = mapOf<String, Double>()
    /** Called with every held rune and where it's held, when that changes. */
    var onHolds: ((Map<String, Double>) -> Unit)? = null

    /** Holds the runes in [h] where they were held (a level's saved holds); every other rune turns. */
    fun setHolds(h: Map<String, Double>) {
        holds = h
        for (t in tides) {
            val a = h[t.key]
            t.held = a != null
            if (a != null) t.angle = a
        }
    }

    /** Holds rune [key] where it is now, or lets it turn again. */
    fun toggle(key: String) {
        val t = tides.firstOrNull { it.key == key } ?: return
        t.held = !t.held
        holds = if (t.held) holds + (key to t.angle) else holds - key
        onHolds?.invoke(holds)
    }

    /** How strongly a layer is playing now, 0 to 1. */
    fun layerGain(i: Int): Float = tides.getOrNull(BG.size + i)?.let { smooth(0.32, 0.68, 0.5 + 0.5 * it.value).toFloat() } ?: 0f

    /**
     * One tick: [sim] has just stepped. Level [number] of [count] sets the key and mode; [exitRight] says whether the way
     * out at a node is right now, [locked] whether the shares have locked (with [exitRight], the [Mood]); [tickSeconds] is how long a tick lasts at the current speed; [ahead] is how long
     * (s) before the tick is drawn its notes are worked out, added to each note's delay. Returns the notes to play;
     * [mix] has the effects' targets and [flashes] what sounded (their delays from when the tick is drawn).
     */
    fun tick(
        sim: Sim, graph: Graph, level: Level, cycle: Cycle?, number: Int, count: Int, exitRight: (Int) -> Boolean,
        locked: Boolean, tickSeconds: Float, ahead: Float = 0f
    ): List<Note> {
        if (sim !== this.sim) { tone.clear(); born.clear(); this.sim = sim }
        val lk = "${level.name}/$number/$count"
        if (graph !== this.graph || cycle != this.cycle || lk != levelKey) { levelKey = lk; reseed(graph, level, cycle, number, count) }
        clock++
        for (t in tides) if (!t.held) t.angle = (t.angle + t.step) % (2 * PI)

        val tk = sim.tick
        val settling = cycle == null || tk <= cycle.start
        val step = if (settling) (tk - 1).mod(16) else (tk - cycle!!.start - 1) % cycle.length
        val bar = if (settling) 16 else cycle!!.length
        val pass = if (settling) -1 else (tk - cycle!!.start - 1) / cycle.length
        val out = ArrayList<Note>()
        val v = DoubleArray(BG.size) { tides.getOrNull(it)?.value ?: 0.0 }

        // the loop's start: the next chord, and whether the build resolves
        if (step == 0 || chord == null) {
            val right = exits.map { exitRight(it) }
            val all = exits.isNotEmpty() && right.all { it }
            if (all && !solved) bloom(out)
            // a way out coming right on its own: its chord's root
            val rp = recipe.part(Role.RIGHT)
            if (rp.on && wasRight.size == right.size) right.forEachIndexed { e, ok ->
                if (ok && !wasRight[e]) out += Note(rp.inst, lifted(freqOf(prog.getOrElse(e) { 0 }, rp.oct), rp.inst, rp), rp.vol, panOf(exits[e]), rp.decay, e * 0.05f)
            }
            wasRight = right.toBooleanArray()
            // the build finding its loop
            val fp = recipe.part(Role.FOUND)
            if (fp.on && !settling && pass == 0) out += Note(fp.inst, lifted(freqOf(0, fp.oct), fp.inst, fp), fp.vol, 0f, fp.decay)
            solved = all
            mood = if (locked) (if (all) Mood.RIGHT else Mood.WRONG) else if (settling) Mood.SETTLE else Mood.COUNT
            val e = v[4]
            echoTime = min(3.5, (if (e > 0.15) 3.0 else if (e < -0.15) 2.0 else 1.5) * tickSeconds).toFloat()
            // each chord holds for enough passes to last MIN_CHORD_TICKS; a round plays every way out's chord, and while
            // the spread tide is wide it adds one more, the first chord's relative, before starting again
            if (chord == null || settling || ++chordPasses >= (recipe.minChordTicks + bar - 1) / bar) {
                chordPasses = 0
                if (chord == null || settling || ++chordAt >= round.size) {
                    chordAt = 0
                    round = exits.indices.toList() + if (exits.isNotEmpty() && recipe.relativeChord && v[2] > 0.3) listOf(-1) else emptyList()
                }
            }
            sc = if (recipe.exitChords) mode else if (all) recipe.scale.steps else recipe.unfinishedScale.steps
            val beat = recipe.part(Role.BEAT)
            if (beat.on && !settling) out += Note(beat.inst, lifted(freqOf(0, beat.oct), beat.inst, beat), beat.vol, 0f, min(beat.decay, bar * tickSeconds))
            chord = if (!recipe.exitChords) Chord(IntArray(sc.size) { it }, all, if (all) recipe.scale.label else recipe.unfinishedScale.label)
            else if (exits.isEmpty()) Chord(intArrayOf(0, 2, 4), false, "I") else {
                val i = round.getOrElse(chordAt) { 0 }
                val root = if (i < 0) (prog[0] + 5) % 7 else prog[i]
                val ok = if (i < 0) all else right[i]
                val colour = when (mood) {
                    Mood.SETTLE -> recipe.chordSettle; Mood.COUNT -> recipe.chordCount
                    Mood.RIGHT -> recipe.chordRight; Mood.WRONG -> recipe.chordWrong
                }
                val seventh = colour == ChordColour.PLAIN && convergers > 0 && recipe.sevenths
                val tones = when (colour) {
                    ChordColour.PLAIN -> intArrayOf(root, root + 2, root + 4) + (if (seventh) intArrayOf(root + 6) else IntArray(0))
                    ChordColour.SUS2 -> intArrayOf(root, root + 1, root + 4)
                    ChordColour.SUS4 -> intArrayOf(root, root + 3, root + 4)
                    ChordColour.SEVENTH -> intArrayOf(root, root + 2, root + 4, root + 6)
                    ChordColour.ADD9 -> intArrayOf(root, root + 2, root + 4, root + 8)
                    ChordColour.SIXTH -> intArrayOf(root, root + 2, root + 4, root + 5)
                    ChordColour.FIFTH -> intArrayOf(root, root + 4)
                }
                Chord(tones, ok, Recipe.ROMAN[root] + if (seventh) "7" else colour.label)
            }
            if (recipe.exitChords) pad(out, chord!!, max(bar, recipe.minChordTicks) * tickSeconds)
        }

        // what the marbles did this tick: each marble crossing from one cell into the next, as it passes the edge,
        // leaves one piece and enters the next
        val hits = max(1, min(bar - 1, exits.size + splitters))
        val accent = recipe.accents && step * hits % bar < hits
        val raw = ArrayList<Raw>()
        val nodes = graph.nodes
        for (c in sim.crossings) {
            val from = nodes[c.from]
            val to = nodes[c.to]
            val at = c.at
            var t: Int
            bend = bendOf(c.item)
            if (from.kind == Kind.SRC) {
                t = startPitch(from.inputId)
                born[c.id] = tk
                raw += Raw(Role.APPEAR, pitch(Role.APPEAR, t, from.inputId, c.from), c.from, c.id, at = at)
            } else {
                t = tone[c.id] ?: 0
                if (from.kind == Kind.SPLIT) {
                    val k = from.succ.size
                    val b = from.succ.indexOf(c.to)
                    t = splitMove(t, c.from, k, b)
                    if (recipe.splitEvery || b == k - 1) raw += Raw(Role.SPLIT, pitch(Role.SPLIT, t, b, c.from), c.from, c.id, at = at)
                    raw += Raw(Role.FLIP, pitch(Role.FLIP, t, (b + 1) % k, c.from), c.from, -1, at = at)
                }
                if (from.kind == Kind.BELT && turn.getOrElse(c.from) { 0 } != 0) t = turnMove(t, c.from, turn[c.from])
                if (from.kind == Kind.MERGE) raw += Raw(Role.JOIN_OUT, pitch(Role.JOIN_OUT, t, 0, c.from), c.from, c.id, at = at)
                if (from.bridge != null) raw += Raw(Role.BRIDGE_OUT, pitch(Role.BRIDGE_OUT, t, 0, c.from), c.from, c.id, at = at)
                if (from.outPort != NONE) raw += Raw(Role.MACHINE_OUT, pitch(Role.MACHINE_OUT, t, from.outPort, c.from), c.from, c.id, at = at)
            }
            if (to.kind == Kind.OUT) {
                tone.remove(c.id)
                born.remove(c.id)?.let { bornLeaving[c.id] = it }
                raw += Raw(Role.VANISH, pitch(Role.VANISH, t, exits.indexOf(c.to), c.to), c.to, c.id, at = at)
                leftBy[c.id] = c.item?.path?.toLongArray() ?: longArrayOf(route(-1, c.from, c.to), route(c.from, c.to, -1))
                continue
            }
            tone[c.id] = t
            for (b in blocksBeside.getOrElse(c.to) { IntArray(0) }) nodes[b].tile.let { k -> raw += Raw(Role.BLOCK, k.note, b, c.id, at = at, inst = instOf(k.sound)) }
            if (to.kind == Kind.SPLIT) raw += Raw(Role.SPLIT_IN, pitch(Role.SPLIT_IN, t, 0, c.to), c.to, c.id, at = at)
            if (to.kind == Kind.MERGE && (recipe.joinEvery || to.pred.indexOf(c.from) == 0)) raw += Raw(Role.JOIN, pitch(Role.JOIN, t, 0, c.to), c.to, c.id, at = at)
            if (to.bridge != null) raw += Raw(Role.BRIDGE_IN, pitch(Role.BRIDGE_IN, t, 0, c.to), c.to, c.id, at = at)
            if (to.inPort != NONE) raw += Raw(Role.MACHINE_IN, pitch(Role.MACHINE_IN, t, to.inPort, c.to), c.to, c.id, at = at)
        }
        bend = 0
        // marbles entering one cell together, each with where it came from: at one cell a tick, everything in the
        // cell (piles waiting at a dead end too); with marble speeds, those crossing in at the same moment
        val speeding = sim.speeds?.on == true
        val entering = sim.crossings.filter { nodes[it.to].kind != Kind.OUT }.groupBy { it.to to it.at }
        fun pileOf(j: Int, cs: List<Cross>): List<Pair<Item, Int>> =
            if (speeding) cs.mapNotNull { c -> c.item?.let { it to c.from } } else sim.n[j].items.map { it to it.pf }
        // marbles meeting in one cell (from different cells) strum a chord: one note per marble, up the chord from
        // the lowest; a pile travelling on together doesn't sound again
        for ((key, cs) in entering) {
            val (j, at) = key
            val pile = pileOf(j, cs)
            if (pile.size < 2 || pile.map { it.second }.distinct().size < 2) continue
            val base = pile.minOf { tone[it.first.id] ?: 0 }
            for (k in pile.indices) raw += Raw(Role.STACK, pitch(Role.STACK, base + k, 0, j), j, pile[k].first.id, strum = k, at = at)
        }
        // piles: a marble joining a pile already there (two or more that came on together), a pile dealt apart into
        // different cells, a pile moving on together
        for ((key, cs) in entering) {
            val (j, at) = key
            val pile = pileOf(j, cs)
            if (pile.size < 2) continue
            val groups = pile.groupBy { it.second }
            val biggest = groups.values.maxBy { it.size }
            if (groups.size == 1) raw += Raw(Role.CARRY, pitch(Role.CARRY, tone[pile[0].first.id] ?: 0, pile.size - 2, j), j, -1, at = at)
            else if (biggest.size >= 2) pile.filter { it !in biggest }.forEachIndexed { k, (m) ->
                bend = bendOf(m, pile.size)
                raw += Raw(Role.GROW, pitch(Role.GROW, tone[m.id] ?: 0, k, j), j, m.id, strum = k, at = at)
                bend = 0
            }
        }
        for ((key, ms) in sim.crossings.groupBy { it.from to it.at }) {
            if (ms.size < 2 || ms.map { it.to }.distinct().size < 2) continue
            val first = ms[0].to
            ms.filter { it.to != first }.forEachIndexed { k, c ->
                bend = bendOf(c.item, ms.size)
                raw += Raw(Role.SCATTER, pitch(Role.SCATTER, tone[c.id] ?: 0, k, key.first), key.first, c.id, strum = k, at = key.second)
                bend = 0
            }
        }
        if (recipe.pilePitch != PilePitch.EACH) pilePitch(raw)

        // the mix: sounds come in one at a time (with build-up); every sound plays, each as its own note, where it is
        val order = Recipe.LAYERS.filter { has(it) }
        val layersIn = if (settling) 0 else (tk - cycle!!.start - 1) / max(1, min(cycle.length, recipe.buildStep))
        val picked = ArrayList<Merge>()
        val piles = HashMap<Int, Merge>()   // piles sounding as one note
        for (r in raw) {
            if (!recipe.part(r.role).on) continue
            if (recipe.buildUp && r.role != Role.VANISH && order.indexOf(r.role) > layersIn) continue
            val m = if (r.pile >= 0) piles.getOrPut(r.pile) { Merge(r.role, r.deg, r.strum, recipe.part(r.role).vol, r.at, recipe.repeatBoost, r.inst).also { picked += it } }
                else Merge(r.role, r.deg, r.strum, recipe.part(r.role).vol, r.at, 0f, r.inst).also { picked += it }
            m.count++; m.x += nodeX.getOrElse(r.node) { 0.0 }; m.nodes += r.node; if (r.marble >= 0) { m.marbles += r.marble; m.places += r.node }
        }
        // notes sounding at the same moment share the loudness a lone note has (notes at other moments don't count)
        val together = picked.groupingBy { it.at to it.strum }.eachCount()
        val spread = 1 - recipe.spreadTide + recipe.spreadTide * v[2]
        val hush = if (settling && recipe.settle) recipe.settleVol.toDouble() else 1.0
        val acc = if (accent) recipe.accentGain.toDouble() else 1.0
        val ring = 0.7 + 0.9 * recipe.weight
        val fl = ArrayList<Flash>()
        for (m in picked) {
            val part = recipe.part(m.role)
            val x = m.x / m.count
            val norm = 1 / sqrt(max(1.0, together.getValue(m.at to m.strum) / 2.0))
            val pan = if (!recipe.pan) 0.0 else ((x - x0) / max(1.0, x1 - x0) * 2 - 1) * recipe.panWidth * spread
            val jitter = random.nextDouble() * recipe.humanize
            val vel = 1 - recipe.velocity + random.nextDouble() * 2 * recipe.velocity
            val freq = freqOf(m.deg, part.oct)
            // a marble that has come a long way rings longer
            val first = m.marbles.firstOrNull()
            val age = first?.let { id -> tk - (born[id] ?: bornLeaving[id] ?: tk) } ?: 0
            val far = if (first != null && recipe.pathRing) (0.5 + age / 10.0).coerceIn(0.5, 2.2) else 1.0
            // a marble sounds as it passes the edge, partway through the tick
            val late = m.at * tickSeconds
            val g = m.gain * norm * vel * 0.5 * hush * acc
            for ((inst, lg) in layersFor(m.role, m.inst ?: part.inst)) {
                out += Note(inst, lifted(freq, inst, part), (g * lg).toFloat(), pan.toFloat(), (part.decay * ring * far).toFloat(), (jitter + m.strum * recipe.strum + late).toFloat())
            }
            val delay = (m.strum * recipe.strum + m.at * tickSeconds).toFloat()
            for (n in m.nodes.distinct()) fl += Flash(n, -1, m.role, g.toFloat(), delay, lone = m.marbles.isEmpty())
            m.marbles.forEachIndexed { k, id -> fl += Flash(-1, id, m.role, g.toFloat(), delay, place = m.places[k], path = if (m.role == Role.VANISH) leftBy[id] else null) }
        }
        flashes = if (recipe.marbleFlash) fl else emptyList()
        bornLeaving.clear(); leftBy.clear()

        // where the effects head
        val sp = recipe.space * 2
        val light = (1.25 - 0.5 * recipe.weight) * recipe.brightness * (1 + recipe.filterTide * v[0])
        val room = (if (solved) recipe.roomSolved else recipe.roomBefore) * sp + recipe.roomExtra.toDouble()
        mix = Mix(
            master = (recipe.master * (1 + recipe.swellTide * v[1])).toFloat(),
            cutoff = min(18000.0, (14000 * (1.0 - recipe.softness).pow(1.6) + 1400) * (if (settling && recipe.settle) recipe.settleOpen.toDouble() else 1.0) * light).toFloat(),
            reverb = (min(1.0, recipe.reverb * room) * 0.9).toFloat(),
            echo = ((if (solved) recipe.echoSolved else recipe.echoBefore) * sp).toFloat(),
            echoFeedback = (recipe.echoFeedback + recipe.echoTide * v[4]).toFloat().coerceIn(0f, 0.95f),
            echoTime = echoTime,
            flange = (recipe.flangeMax * max(0.0, v[3])).toFloat(),
            flangeRate = ((0.08 + 0.06 * (1 + v[3])) * recipe.flangeSpeed).toFloat(),
            lift = recipe.lift * 1.2f,
        )
        return if (ahead == 0f) out else out.map { Note(it.inst, it.freq, it.gain, it.pan, it.decay, it.delay + ahead) }
    }

    private var echoTime = 0.5f
    private var wasRight = BooleanArray(0)

    /** Where node [i] sits left to right, as a pan (centred with pan off). */
    private fun panOf(i: Int): Float = if (!recipe.pan) 0f else (((nodeX.getOrElse(i) { 0.0 } - x0) / max(1.0, x1 - x0) * 2 - 1) * recipe.panWidth).toFloat()
    private val bornLeaving = HashMap<Int, Int>()
    private val leftBy = HashMap<Int, LongArray>()   // this tick: the way each marble leaving came

    private var round = listOf<Int>()   // this round's chords: way-out indices, -1 for the added chord
    private var chordAt = 0
    private var chordPasses = 0

    /**
     * Pitches each pile (several marbles sounding one role from one cell at one moment) by [Recipe.pilePitch];
     * single-note ways make the pile one note, louder for the repeats.
     */
    private fun pilePitch(raw: MutableList<Raw>) {
        val piles = raw.withIndex().filter { it.value.marble >= 0 && it.value.role.marble }.groupBy { Triple(it.value.role, it.value.node, it.value.at) }
        val one = recipe.pilePitch in setOf(PilePitch.SUM, PilePitch.MOD, PilePitch.SIZE)
        for ((n, pile) in piles.values.withIndex()) {
            if (pile.size < 2) continue
            val sorted = pile.sortedBy { it.value.deg }
            val low = sorted[0].value.deg
            val sum = pile.sumOf { it.value.deg }
            sorted.forEachIndexed { k, (i, r) ->
                val (deg, strum) = when (recipe.pilePitch) {
                    PilePitch.EACH -> r.deg to r.strum
                    PilePitch.STRUM -> r.deg to k
                    PilePitch.RISE -> upChord(low, k) to k
                    PilePitch.SUM -> snap(wrapDeg(sum)) to 0
                    PilePitch.MOD -> snap(Math.floorMod(sum, sc.size)) to 0
                    PilePitch.SIZE -> snap(wrapDeg(upChord(low, pile.size - 1))) to 0
                }
                raw[i] = Raw(r.role, deg, r.node, r.marble, strum, r.at, if (one) n else -1, r.inst)
            }
        }
    }

    /** A block's instrument, by its name in the build ([Tile.sound]); null for none or one this synth lacks. */
    private fun instOf(name: String?): Inst? = name?.let { n -> Inst.entries.firstOrNull { it.name.equals(n, ignoreCase = true) } }

    /** [k] notes of the chord up from degree [d]. */
    private fun upChord(d: Int, k: Int): Int {
        val n = sc.size
        val set = tones().map { Math.floorMod(it, n) }
        var x = d
        repeat(k) { do x++ while (Math.floorMod(x, n) !in set) }
        return x
    }

    /** A sound something made; [pile] ≥ 0 groups a pile sounding as one note. */
    private class Raw(val role: Role, val deg: Int, val node: Int, val marble: Int, val strum: Int = 0, val at: Float = 0f, val pile: Int = -1, val inst: Inst? = null)
    /** One note to play, and what made it: one sound, or a pile sounding as one, [boost] louder each time it doubles. */
    private class Merge(val role: Role, val deg: Int, val strum: Int, val vol: Float, val at: Float, val boost: Float, val inst: Inst? = null) {
        var count = 0
        var x = 0.0
        val nodes = ArrayList<Int>(1)
        val marbles = ArrayList<Int>(1)
        val places = ArrayList<Int>(1)   // the piece each marble sounded at
        val gain get() = vol * (1 + boost * log2(count.toDouble()))
    }

    /** The solved chord: four soft bells, a little spread. */
    private fun bloom(out: MutableList<Note>) {
        val p = recipe.part(Role.BLOOM)
        if (!p.on) return
        intArrayOf(0, 2, 4, 7).forEachIndexed { i, d ->
            out += Note(p.inst, lifted(freqOf(d, p.oct), p.inst, p), p.vol, ((i - 1.5) * 0.3).toFloat(), p.decay, i * 0.07f)
        }
    }

    /** The chord, softly, under the bar: the root at the pad's volume, the other notes at two thirds of it. */
    private fun pad(out: MutableList<Note>, c: Chord, seconds: Float) {
        val p = recipe.part(Role.PAD)
        if (!p.on) return
        c.tones.forEachIndexed { i, d ->
            out += Note(p.inst, lifted(freqOf(d, p.oct), p.inst, p), if (i == 0) p.vol else p.vol * 2 / 3, (i - 1) * 0.25f, min(p.decay, seconds), i * 0.02f)
        }
    }

    /** A pitched note under [Recipe.floor] moves up an octave at a time. */
    private fun lifted(f0: Float, inst: Inst, p: Part): Float {
        // between the instrument's own pitch (at the part's octave) and the note's, as the part follows the note
        val f = if (p.follow >= 1f) f0 else exp(ln(inst.home * 2f.pow(p.oct)) * (1 - p.follow) + ln(f0) * p.follow)
        if (!inst.pitched) return f
        var x = f
        while (x < recipe.floor) x *= 2
        return x
    }

    /** The instruments playing [role] now: its own, and the ensemble's voices for it as their tides allow. */
    fun layersFor(role: Role, base: Inst): List<Pair<Inst, Double>> {
        val out = ArrayList<Pair<Inst, Double>>()
        var most = 0.0
        ensemble.forEachIndexed { i, l ->
            if (l.role != role) return@forEachIndexed
            val g = layerGain(i).toDouble()
            most = max(most, g)
            if (g > 0.04) out += skin(l.inst, recipe.glassyVoices) to g * recipe.ensembleVol
        }
        out.add(0, base to 1 - 0.55 * most)
        return out
    }

    /** Whether marbles carry chord-note indices (else scale degrees). */
    private val toneMode get() = recipe.chordNotes

    /** A pitch kept in range, in what marbles carry. */
    private fun wrap(x: Int) = if (toneMode) wrapTone(x) else wrapDeg(x)

    /** Where input [k]'s marbles start. */
    private fun startPitch(k: Int) = wrap(k * recipe.inputSpacing)

    /** How far the marble sounding now bends its notes ([Recipe.pitchBy]), in what marbles carry. */
    private var bend = 0

    private fun bendOf(it: Item?, pile: Int = 1): Int {
        val a = recipe.pitchBy
        if (it == null || a == Attr.FIXED || a == Attr.PITCH) return 0
        return (attrValue(a, it, pile, recipe, inputs, null) * recipe.pitchSpan).roundToInt()
    }

    /** A role's pitch as a scale degree: a marble's chord note (bent), or anything else held to the chord. */
    private fun pitch(role: Role, marble: Int, which: Int, node: Int): Int = when (recipe.part(role).from) {
        PitchFrom.MARBLE -> if (toneMode) degOfTone(marble + bend) else marble + bend
        PitchFrom.WHICH -> snap(max(0, which) * 2)
        PitchFrom.BOARD -> snap((y1 - nodeY.getOrElse(node) { y1 }).roundToInt())
        PitchFrom.ROOT -> snap(0)
    }

    private fun tones() = chord?.tones ?: intArrayOf(0, 2, 4)

    /** The DEPTH step at [node], by how many splitters deep it is. */
    private fun depthStep(node: Int) = Recipe.DEPTH_STEPS[Math.floorMod(max(1, depth.getOrElse(node) { 1 }) - 1, Recipe.DEPTH_STEPS.size)]

    /** A marble's new pitch leaving splitter [node] by branch [b] of [k] (see [PitchMove]). */
    private fun splitMove(t: Int, node: Int, k: Int, b: Int): Int {
        val s = recipe.splitStep
        val mine = s * own.getOrElse(node) { 1 }
        val up = if (k == 2) (if (b == 0) 0 else 1) else b - 1
        return when (recipe.splitter) {
            PitchMove.OFF -> t
            PitchMove.STEP -> wrap(t + if (k == 2) 2 * up * s else up * s)
            PitchMove.FAN -> wrap(t + if (k == 2) (if (b == 0) s else -s) else (if (b == 0) s else if (b == 1) 0 else -s))
            PitchMove.DEPTH -> wrap(t + up * depthStep(node) * s)
            PitchMove.OWN -> wrap(t + up * mine)
            PitchMove.SET -> wrap(mine + b)
        }
    }

    /** A marble's new pitch leaving belt corner [node], turning [dir] (1 left, -1 right) (see [PitchMove]). */
    private fun turnMove(t: Int, node: Int, dir: Int): Int {
        val s = recipe.turnStep
        return when (recipe.turns) {
            PitchMove.OFF -> t
            PitchMove.STEP, PitchMove.FAN -> wrap(t + dir * s)
            PitchMove.DEPTH -> wrap(t + dir * depthStep(node) * s)
            PitchMove.OWN -> wrap(t + dir * s * own.getOrElse(node) { 1 })
            PitchMove.SET -> wrap(s * own.getOrElse(node) { 1 })
        }
    }

    /** Scale degrees kept within [Recipe.low]..[Recipe.high]. */
    private fun wrapDeg(d: Int): Int = Math.floorMod(d - recipe.low, recipe.high - recipe.low + 1) + recipe.low

    /** Chord-note indices span [Recipe.low]..[Recipe.high] scale degrees' worth for the chord playing. */
    private fun wrapTone(i: Int): Int {
        val n = tones().size
        val lo = floor(recipe.low * n / 7.0).toInt()
        val hi = ceil(recipe.high * n / 7.0).toInt()
        return Math.floorMod(i - lo, hi - lo + 1) + lo
    }

    private fun degOfTone(i: Int): Int { val t = tones(); return t[Math.floorMod(i, t.size)] + sc.size * Math.floorDiv(i, t.size) }

    /** The nearest note of the chord to degree [d]. */
    private fun snap(d: Int): Int {
        val n = sc.size
        val set = tones().map { Math.floorMod(it, n) }
        for (o in intArrayOf(0, 1, -1, 2, -2, 3, -3)) if (Math.floorMod(d + o, n) in set) return d + o
        return d
    }

    /** The scale degree marble [id] carries now, if it has sounded. */
    fun pitchOf(id: Int): Int? = tone[id]?.let { if (toneMode) degOfTone(it) else it }

    /** The frequency of degree [d] of the scale playing, [oct] octaves up. */
    fun freqOf(d: Int, oct: Int): Float {
        val n = sc.size
        val o = Math.floorDiv(d, n)
        val i = Math.floorMod(d, n)
        return (440.0 * 2.0.pow((recipe.root + key + 12 * (o + oct) + sc[i] - 69) / 12.0) * 2).toFloat()
    }

    /** [role]'s sound on its own: three notes up the chord, to hear it in the sound lab. */
    fun preview(role: Role): List<Note> {
        val p = recipe.part(role)
        return listOf(0, 2, 4).mapIndexed { i, d ->
            val inst = p.inst
            Note(inst, lifted(freqOf(d, p.oct), inst, p), p.vol * 0.5f, 0f, p.decay, i * 0.17f)
        }
    }

    /** The rune comes from the build: its harmony, its ensemble, its tides' primes and periods, where they start. */
    private fun reseed(graph: Graph, level: Level, cycle: Cycle?, number: Int, count: Int) {
        this.graph = graph; this.cycle = cycle
        val nodes = graph.nodes
        nodeX = DoubleArray(nodes.size) { nodes[it].frame.cx(nodes[it].local) }
        nodeY = DoubleArray(nodes.size) { nodes[it].frame.cy(nodes[it].local) }
        x0 = nodeX.minOrNull() ?: 0.0; x1 = nodeX.maxOrNull() ?: 1.0; y1 = nodeY.maxOrNull() ?: 0.0
        splitters = nodes.count { it.kind == Kind.SPLIT }
        convergers = nodes.count { it.kind == Kind.MERGE }
        bridges = nodes.count { it.bridge != null }
        ports = nodes.count { it.inPort != NONE || it.outPort != NONE }
        val blockAt = nodes.indices.filter { nodes[it].kind == Kind.BLOCK && instOf(nodes[it].tile.sound) != null }.associateBy { nodes[it].frame to nodes[it].local }
        blocksBeside = Array(nodes.size) { i ->
            val n = nodes[i]
            if (n.kind == Kind.BLOCK || n.kind == Kind.OUT) IntArray(0)
            else (0..3).mapNotNull { d -> blockAt[n.frame to Cell(n.local.x + DX[d], n.local.y + DY[d])] }.toIntArray()
        }
        val nI = level.inputs.size
        val nO = level.out.size
        val len = cycle?.length ?: 0
        val start = cycle?.start ?: 0

        // the level's key and mode
        val s = (number - 1).mod(12) * 7 % 12
        key = if (!recipe.keyWalk) 0 else if (s > 6) s - 12 else s
        mode = if (!recipe.modeWalk) (if (recipe.mode.sevenNote) recipe.mode.steps else Scale.IONIAN.steps)
            else Recipe.MODES[min(Recipe.MODES.size - 1, max(0, (number - 1) * Recipe.MODES.size / max(1, count)))]
        sc = if (recipe.exitChords) mode else recipe.unfinishedScale.steps

        // the chords: one per way out, from the length of the path into it; an unfinished build can have more ways
        // out than there are chords, so once all seven are taken they come round again
        val hops = IntArray(nodes.size) { -1 }
        val q = ArrayDeque<Int>()
        nodes.indices.filter { nodes[it].kind == Kind.SRC }.forEach { hops[it] = 0; q += it }
        depth = IntArray(nodes.size)
        while (q.isNotEmpty()) {
            val i = q.removeFirst()
            for (j in nodes[i].succ) if (hops[j] < 0) { hops[j] = hops[i] + 1; depth[j] = depth[i] + if (nodes[j].kind == Kind.SPLIT) 1 else 0; q += j }
        }
        inputs = max(1, level.inputs.size)
        own = IntArray(nodes.size)
        turn = IntArray(nodes.size)
        var splitNo = 0
        var cornerNo = 0
        nodes.forEachIndexed { i, n ->
            if (n.kind == Kind.SPLIT) own[i] = ++splitNo
            if (n.kind == Kind.BELT && n.bridge == null && n.tile.kind == Kind.BELT && n.tile.from != NONE && n.tile.out != NONE) {
                val heading = (n.tile.from + 2) % 4
                turn[i] = when (n.tile.out) { (heading + 1) % 4 -> -1; (heading + 3) % 4 -> 1; else -> 0 }
                if (turn[i] != 0) own[i] = ++cornerNo
            }
        }
        exits = graph.exits.toIntArray()
        val used = ArrayList<Int>()
        prog = IntArray(exits.size) { e ->
            var k = max(0, hops[exits[e]]) % 7
            if (used.size == Recipe.FUNC.size) used.clear()
            while (Recipe.FUNC[k] in used) k = (k + 1) % 7
            Recipe.FUNC[k].also { used += it }
        }
        chord = null

        // more splitters bring more melody voices; convergers bring voices for the joins; inputs bring percussion
        val layers = ArrayList<Layer>()
        fun pick(role: Role, k: Int, off: Int) {
            val pool = POOLS.getValue(role).filter { it != recipe.part(role).inst }
            for (i in 0 until k) layers += Layer(role, pool[(off + i) % pool.size])
        }
        pick(Role.SPLIT, min(3, 1 + splitters / 2), splitters)
        pick(Role.JOIN, min(2, convergers), convergers)
        pick(Role.APPEAR, min(2, nI), nO + splitters)
        ensemble = if (recipe.ensemble) layers else emptyList()

        val primes = runePrimes(level, splitters, convergers, len)
        val keys = BG + ensemble.map { "${it.role.name.lowercase()}:${it.inst.name.lowercase()}" }
        val old = tides.associateBy { it.key }
        val base = max(len, 12).toDouble()
        val scale = TIDE_SCALE * 10.0.pow(recipe.tide.toDouble())
        tides = keys.mapIndexed { i, key ->
            val p = primes[i]
            val period = base * p * IRR[i % IRR.size] / 2
            val glyph = if (i < BG.size) i else BG.size + (i - BG.size) % LAYER_GLYPHS
            val held = holds[key]
            val prev = old[key]
            val angle = held ?: prev?.angle ?: ((2 * PI * frac(start * PHI * (i + 1)) + 2 * PI * clock / (period * scale)) % (2 * PI))
            Tide(key, glyph, p, period, angle, held != null, scale, recipe.drift)
        }
    }

    companion object {
        /** The background tides, in order: filter, swell, spread, flange, echo; the ensemble's voices follow. */
        val BG = listOf("filter", "swell", "spread", "flange", "echo")
        /** How many glyphs there are for the ensemble's voices, after the background tides' five. */
        const val LAYER_GLYPHS = 7
        internal const val TIDE_SCALE = 0.4   // × 10^Recipe.tide: tide 0 gives the quickest tides
        private val PHI = (1 + sqrt(5.0)) / 2
        private val IRR = doubleArrayOf(PI, PHI, sqrt(2.0), Math.E, sqrt(3.0), sqrt(5.0), PI * PI / 4, ln(2.0) * 3, sqrt(7.0), cbrt(2.0) * 2, ln(10.0), sqrt(11.0))
        private val POOLS = mapOf(
            Role.SPLIT to listOf(Inst.KALIMBA, Inst.BELL, Inst.MARIMBA, Inst.GLASS),
            Role.JOIN to listOf(Inst.MARIMBA, Inst.FELT, Inst.KALIMBA, Inst.BELL),
            Role.APPEAR to listOf(Inst.HAT, Inst.KNOCK, Inst.TICK),
        )
        private val GLASSY = mapOf(Inst.MARIMBA to Inst.GLASS, Inst.FELT to Inst.BELL, Inst.KNOCK to Inst.TICK, Inst.KALIMBA to Inst.GLASS)

        /** A wooden instrument's glassy counterpart ([glassy]), or the instrument itself. */
        fun skin(i: Inst, glassy: Boolean) = if (glassy) GLASSY[i] ?: i else i

        /**
         * The rune's numbers: the odd primes in the level's rates, then in its splitter and converger counts and its
         * loop length, then the odd primes from 5 up that aren't there yet.
         */
        fun runePrimes(level: Level, splitters: Int, convergers: Int, loop: Int): List<Int> {
            val out = ArrayList<Int>()
            fun add(n: Int) { for (q in primesOf(n)) if (q > 2 && q !in out) out += q }
            for (f in level.inputs + level.out.filterNotNull()) { if (f.n > 1) add(f.n); if (f.d > 1) add(f.d) }
            add(splitters); add(convergers); if (loop > 0) add(loop)
            var q = 5
            while (out.size < 64) { if (primesOf(q).singleOrNull() == q && q !in out) out += q; q += 2 }
            return out
        }

        fun primesOf(n: Int): List<Int> {
            val out = ArrayList<Int>()
            var m = abs(n)
            var p = 2
            while (p * p <= m) { while (m % p == 0) { if (p !in out) out += p; m /= p }; p++ }
            if (m > 1 && m !in out) out += m
            return out
        }

        private fun frac(x: Double) = x - floor(x)
        private fun smooth(a: Double, b: Double, x: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
    }
}

/**
 * Where marble [it] (travelling in a pile of [pile]) stands on [a], from 0 (least) to 1 (most): speed and pile on a log
 * scale (speed between the slowest and fastest [r] allows, pile from 1 to 16), pitch (scale degree [pitch]) across the
 * lowest to highest degree, path over 40 cells, input by number (of [inputs]), its own a value spread evenly by its
 * number. FIXED is 1.
 */
fun attrValue(a: Attr, it: Item, pile: Int, r: Recipe, inputs: Int, pitch: Int?): Float {
    val t = when (a) {
        Attr.FIXED -> 1.0
        Attr.SPEED -> {
            val lo = -ln(r.slowest.toDouble()); val hi = ln(r.fastest.toDouble())
            (ln(it.speed.toDouble()) - lo) / (hi - lo)
        }
        Attr.PILE -> log2(pile.toDouble()) / 4
        Attr.PITCH -> pitch?.let { d -> (d - r.low).toDouble() / (r.high - r.low).coerceAtLeast(1) } ?: 0.5
        Attr.PATH -> it.steps / 40.0
        Attr.INPUT -> if (inputs <= 1) 0.0 else it.src.toDouble() / (inputs - 1)
        Attr.OWN -> (it.id * 0.6180339887).let { x -> x - floor(x) }
    }
    return t.toFloat().coerceIn(0f, 1f)
}
