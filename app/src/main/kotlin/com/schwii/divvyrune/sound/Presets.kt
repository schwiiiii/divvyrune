package com.schwii.divvyrune.sound

/**
 * Starting points for the sound lab: the game's own sound, then the web sound lab's presets carried over (its "wait"
 * sound has no counterpart now, marbles never wait; times in seconds; its defaults filled in where a preset left them).
 */
object Presets {
    private fun p(inst: Inst, vol: Float, oct: Int, decay: Float, from: PitchFrom, on: Boolean = true) = Part(inst, vol, oct, decay, from, on)

    /** The web lab's defaults for what a preset didn't set: hybrid splitters, its rune and speaker settings, no build-up. */
    private val WEB = Recipe(
        splitter = SplitMode.HYBRID, buildUp = false, drift = 0.7f, tide = 0.5f, space = 0.5f, weight = 0.55f,
        lift = 0.5f, floor = 0f, tempo = 6f,
    )

    private fun parts(appear: Part, split: Part, flip: Part, join: Part, vanish: Part) =
        Recipe.PARTS + mapOf(Role.APPEAR to appear, Role.SPLIT to split, Role.FLIP to flip, Role.JOIN to join, Role.VANISH to vanish)

    val ALL: List<Pair<String, Recipe>> = listOf(
        "Game default" to Recipe(),
        "Brett's chords" to Recipe(
            root = 48, scale = Scale.MAJOR_PENTATONIC, unfinishedScale = Scale.HIRAJOSHI, splitter = SplitMode.CHORD, splitStep = 3,
            inputSpacing = 5, low = -8, high = 8, reverb = 0.75f, softness = 0.1f, maxVoices = 10, humanize = 0.002f, master = 0.5f,
            tempo = 2f, buildUp = true, drift = 1f, tide = 0f, space = 1f, weight = 0f, lift = 0.25f, floor = 200f,
            parts = parts(
                p(Inst.TICK, 0.28f, 0, 0.45f, PitchFrom.WHICH), p(Inst.GLASS, 0.1f, 0, 1.97f, PitchFrom.MARBLE),
                p(Inst.TICK, 0.66f, 1, 0.05f, PitchFrom.BOARD, on = false), p(Inst.PLUCK, 0.31f, 1, 0.6f, PitchFrom.BOARD),
                p(Inst.KALIMBA, 0.19f, 0, 1.6f, PitchFrom.MARBLE),
            ),
        ),
        "Brett's rune" to Recipe(
            root = 48, scale = Scale.MAJOR_PENTATONIC, unfinishedScale = Scale.HIRAJOSHI, splitter = SplitMode.HYBRID, splitStep = 3,
            inputSpacing = 5, low = -8, high = 8, reverb = 0.25f, softness = 0.05f, maxVoices = 10, humanize = 0.002f, master = 0.75f,
            tempo = 2f, buildUp = true, drift = 1f, tide = 0f, space = 1f, weight = 0f, lift = 0.5f, floor = 0f,
            parts = parts(
                p(Inst.TICK, 0.28f, 0, 0.45f, PitchFrom.WHICH), p(Inst.PLUCK, 0.47f, 0, 0.9f, PitchFrom.MARBLE),
                p(Inst.TICK, 0.66f, 1, 0.05f, PitchFrom.BOARD, on = false), p(Inst.PLUCK, 0.31f, 0, 0.6f, PitchFrom.BOARD),
                p(Inst.KALIMBA, 0.29f, 0, 1.6f, PitchFrom.ROOT, on = false),
            ),
        ),
        "Brett's mix" to WEB.copy(
            root = 48, scale = Scale.MAJOR_PENTATONIC, splitStep = 2, inputSpacing = 3, low = -5, high = 13, reverb = 0.25f,
            softness = 1f, maxVoices = 10, humanize = 0.005f, master = 0.5f, tempo = 4.5f,
            parts = parts(
                p(Inst.TICK, 0.28f, -1, 0.45f, PitchFrom.WHICH), p(Inst.PLUCK, 0.47f, 0, 0.9f, PitchFrom.MARBLE),
                p(Inst.TICK, 0.66f, 1, 0.05f, PitchFrom.BOARD, on = false), p(Inst.PLUCK, 0.31f, 0, 0.6f, PitchFrom.BOARD),
                p(Inst.KALIMBA, 0.29f, 0, 1.6f, PitchFrom.ROOT, on = false),
            ),
        ),
        "Music box" to WEB.copy(
            root = 50, scale = Scale.MAJOR_PENTATONIC, splitStep = 2, inputSpacing = 2, low = -5, high = 9, reverb = 0.35f,
            softness = 0.55f, maxVoices = 5, humanize = 0.006f, master = 0.8f,
            parts = parts(
                p(Inst.FELT, 0.22f, 0, 0.5f, PitchFrom.MARBLE), p(Inst.KALIMBA, 0.3f, 0, 0.6f, PitchFrom.MARBLE, on = false),
                p(Inst.TICK, 0.12f, 1, 0.05f, PitchFrom.WHICH), p(Inst.KNOCK, 0.25f, -1, 0.2f, PitchFrom.MARBLE, on = false),
                p(Inst.GLASS, 0.55f, 1, 1.6f, PitchFrom.MARBLE),
            ),
        ),
        "Marimba workshop" to WEB.copy(
            root = 53, scale = Scale.DORIAN, splitStep = 1, inputSpacing = 2, low = -7, high = 7, reverb = 0.2f, softness = 0.5f,
            maxVoices = 5, humanize = 0.004f, master = 0.8f,
            parts = parts(
                p(Inst.FELT, 0.2f, 0, 0.4f, PitchFrom.MARBLE, on = false), p(Inst.MARIMBA, 0.35f, 0, 0.5f, PitchFrom.MARBLE),
                p(Inst.TICK, 0.12f, 1, 0.05f, PitchFrom.WHICH, on = false), p(Inst.KNOCK, 0.3f, -1, 0.18f, PitchFrom.MARBLE),
                p(Inst.MARIMBA, 0.45f, 1, 0.7f, PitchFrom.MARBLE),
            ),
        ),
        "Clockwork" to WEB.copy(
            root = 57, scale = Scale.MINOR_PENTATONIC, splitStep = 2, inputSpacing = 2, low = -5, high = 9, reverb = 0.25f,
            softness = 0.6f, maxVoices = 6, humanize = 0f, master = 0.8f,
            parts = parts(
                p(Inst.TICK, 0.12f, 2, 0.04f, PitchFrom.ROOT), p(Inst.KALIMBA, 0.3f, 0, 0.6f, PitchFrom.MARBLE, on = false),
                p(Inst.TICK, 0.28f, 1, 0.05f, PitchFrom.WHICH), p(Inst.KNOCK, 0.3f, -1, 0.15f, PitchFrom.WHICH),
                p(Inst.BELL, 0.35f, 0, 2.2f, PitchFrom.WHICH),
            ),
        ),
        "Only the exits" to WEB.copy(
            root = 51, scale = Scale.LYDIAN, splitStep = 2, inputSpacing = 3, low = -6, high = 10, reverb = 0.45f, softness = 0.6f,
            maxVoices = 4, humanize = 0.008f, master = 0.8f,
            parts = parts(
                p(Inst.FELT, 0.2f, 0, 0.4f, PitchFrom.MARBLE, on = false), p(Inst.KALIMBA, 0.3f, 0, 0.6f, PitchFrom.MARBLE, on = false),
                p(Inst.TICK, 0.12f, 1, 0.05f, PitchFrom.WHICH, on = false), p(Inst.KNOCK, 0.25f, -1, 0.2f, PitchFrom.MARBLE, on = false),
                p(Inst.KALIMBA, 0.6f, 1, 1.4f, PitchFrom.MARBLE),
            ),
        ),
    )
}
