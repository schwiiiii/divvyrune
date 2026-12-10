package com.schwii.divvyrune.sound

import kotlin.random.Random
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The sound lab's Randomize: every setting picked at random, each value anywhere on its knob's range (the same ranges
 * the lab's knobs turn through), every switch and choice any way it can go, and every sound's card (on or off,
 * instrument, volume, octave, ring, pitch source, what it shows). Only the master volume ([KEEP]) stays.
 */
object Randomize {
    /** What a roll leaves as it is. */
    val KEEP = setOf("master")

    /** Each value's range: the sound lab's knob for it turns through the same. */
    val FLOATS: Map<String, ClosedFloatingPointRange<Float>> = mapOf(
        "reverb" to 0f..1f, "softness" to 0f..1f, "strum" to 0f..0.12f, "humanize" to 0f..0.03f,
        "drift" to 0f..1f, "tide" to 0f..1f, "space" to 0f..1f, "weight" to 0f..1f, "lift" to 0f..1f, "floor" to 0f..400f,
        "tempo" to 1f..8f, "lockWait" to 10f..600f, "drive" to 0f..1f, "crush" to 0f..1f, "accentGain" to 1f..3f,
        "velocity" to 0f..0.5f, "repeatBoost" to 0f..1f, "ensembleVol" to 0f..1.5f, "settleVol" to 0f..1f,
        "settleOpen" to 0.05f..1f, "panWidth" to 0f..1f, "brightness" to 0.5f..2f, "roomExtra" to 0f..1f,
        "filterTide" to 0f..1f, "swellTide" to 0f..0.6f, "spreadTide" to 0f..1f, "flangeMax" to 0f..1f, "echoTide" to 0f..0.5f,
        "flangeSpeed" to 0.1f..4f, "roomBefore" to 0f..2f, "roomSolved" to 0f..2f, "echoBefore" to 0f..1f,
        "echoSolved" to 0f..1f, "echoFeedback" to 0f..0.9f, "roomSize" to 0.5f..0.98f, "roomDamp" to 0f..0.9f,
        "echoTone" to 300f..12000f, "flangeFeedback" to 0f..0.9f, "compress" to 0.02f..1f, "makeup" to 0.5f..4f,
        "lowCut" to 10f..300f, "pileMax" to 1f..4f, "trailShort" to 0f..4f, "trailLong" to 0f..4f, "hueStart" to 0f..360f,
        "hueSpan" to 0f..360f, "burstSmall" to 0.2f..2f, "burstBig" to 0.2f..2f,
    )
    val INTS: Map<String, IntRange> = mapOf(
        "root" to 36..60, "low" to -16..0, "high" to 0..16, "synthVoices" to 8..128, "minChordTicks" to 1..32,
        "splitStep" to 1..6, "turnStep" to 1..6, "pitchSpan" to -8..8, "inputSpacing" to 0..6, "buildStep" to 1..32,
        "slowest" to 2..16, "fastest" to 2..16,
    )
    /** A sound card's ranges. */
    val PART_VOL = 0f..1f
    val PART_OCT = -2..2
    val PART_RING = 0.02f..4f

    private val json = Json { encodeDefaults = true }

    /** [r] rolled: everything but [KEEP] at random. */
    fun roll(r: Recipe, rnd: Random = Random.Default): Recipe {
        val d = Recipe.serializer().descriptor
        val now = json.encodeToJsonElement(Recipe.serializer(), r) as JsonObject
        val out = LinkedHashMap<String, JsonElement>(now)
        for (i in 0 until d.elementsCount) {
            val name = d.getElementName(i)
            if (name in KEEP) continue
            val e = d.getElementDescriptor(i)
            out[name] = when {
                name == "parts" -> JsonObject(Role.entries.associate { it.name to json.encodeToJsonElement(Part.serializer(), part(it, rnd)) })
                e.kind == PrimitiveKind.BOOLEAN -> JsonPrimitive(rnd.nextBoolean())
                e.kind == SerialKind.ENUM -> JsonPrimitive(e.getElementName(rnd.nextInt(e.elementsCount)))
                e.kind == PrimitiveKind.FLOAT -> FLOATS[name]?.let { JsonPrimitive(it.start + rnd.nextFloat() * (it.endInclusive - it.start)) } ?: continue
                e.kind == PrimitiveKind.INT -> INTS[name]?.let { JsonPrimitive(it.random(rnd)) } ?: continue
                else -> continue
            }
        }
        val x = json.decodeFromJsonElement(Recipe.serializer(), JsonObject(out))
        // choices some values can't take: the mode walk off needs a seven-note mode; pitch can't follow itself
        val sevens = Scale.entries.filter { it.sevenNote }
        return x.copy(
            mode = if (x.mode.sevenNote) x.mode else sevens[rnd.nextInt(sevens.size)],
            pitchBy = if (x.pitchBy == Attr.PITCH) Attr.FIXED else x.pitchBy,
            turns = if (x.turns == PitchMove.FAN) PitchMove.STEP else x.turns,
        )
    }

    private fun part(role: Role, rnd: Random) = Part(
        inst = Inst.entries[rnd.nextInt(Inst.entries.size)],
        vol = PART_VOL.start + rnd.nextFloat() * (PART_VOL.endInclusive - PART_VOL.start),
        oct = PART_OCT.random(rnd),
        decay = PART_RING.start + rnd.nextFloat() * (PART_RING.endInclusive - PART_RING.start),
        from = PitchFrom.entries[rnd.nextInt(PitchFrom.entries.size)],
        on = rnd.nextBoolean(),
        shows = Visual.entries.filter { (it != Visual.PATH || role == Role.VANISH) && rnd.nextInt(3) == 0 },
        follow = rnd.nextFloat(),
    )
}
