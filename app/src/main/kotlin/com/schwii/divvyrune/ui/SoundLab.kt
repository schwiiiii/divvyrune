package com.schwii.divvyrune.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role as A11yRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schwii.divvyrune.game.Game
import com.schwii.divvyrune.sound.Attr
import com.schwii.divvyrune.sound.FlashColour
import com.schwii.divvyrune.sound.Inst
import com.schwii.divvyrune.sound.Part
import com.schwii.divvyrune.sound.PilePitch
import com.schwii.divvyrune.sound.PitchFrom
import com.schwii.divvyrune.sound.Presets
import com.schwii.divvyrune.sound.Recipe
import com.schwii.divvyrune.sound.Role
import com.schwii.divvyrune.sound.Scale
import com.schwii.divvyrune.sound.Speed
import com.schwii.divvyrune.sound.ChordColour
import com.schwii.divvyrune.sound.PitchMove
import com.schwii.divvyrune.sound.Visual
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** What each sound is called in the lab, and when it plays. */
private val ROLE_NAMES = mapOf(
    Role.APPEAR to ("Input leave" to "A marble leaves its input"),
    Role.SPLIT_IN to ("Splitter enter" to "A marble enters a splitter"),
    Role.SPLIT to ("Splitter leave" to "A marble leaves a splitter, at its new pitch"),
    Role.FLIP to ("Splitter flips" to "A splitter's turn moves on to its next exit, as a marble leaves"),
    Role.JOIN to ("Converger enter" to "A marble enters a converger"),
    Role.JOIN_OUT to ("Converger leave" to "A marble leaves a converger"),
    Role.BRIDGE_IN to ("Bridge enter" to "A marble enters a bridge's lane"),
    Role.BRIDGE_OUT to ("Bridge leave" to "A marble leaves a bridge's lane"),
    Role.MACHINE_IN to ("Machine enter" to "A marble enters a machine through its side"),
    Role.MACHINE_OUT to ("Machine leave" to "A marble leaves a machine through its side"),
    Role.BLOCK to ("Block" to "A marble passes a block: it enters a cell beside one, once for each block there"),
    Role.STACK to ("Marbles meet" to "Marbles from different cells meet in one: a strum, a note each"),
    Role.VANISH to ("Way out" to "A marble leaves the build"),
    Role.PAD to ("Chord pad" to "The chord, held softly under each bar (with exit chords); ring is the longest it holds"),
    Role.BLOOM to ("Solved bells" to "Four bells up the chord when every way out comes right"),
    Role.BEAT to ("Mark the loop" to "A low note on the first step of every loop; ring is the longest it holds"),
    Role.GROW to ("Joins a pile" to "A marble arrives at a pile already there (two or more that came on together)"),
    Role.SCATTER to ("Leaves a pile" to "A pile is dealt apart: its marbles go on into different cells"),
    Role.CARRY to ("Pile rolls on" to "A pile moves on together, a beat each tick per pile"),
    Role.RIGHT to ("Way out comes right" to "One way out comes right, on its chord's root"),
    Role.FOUND to ("Loop found" to "The build settles into its loop"),
)

private val SPLIT_NOTES = mapOf(
    PitchMove.OFF to "Splitters leave the pitch alone.",
    PitchMove.STEP to "A 2-way keeps or goes up two steps, a 3-way goes down a step, keeps or goes up one.",
    PitchMove.FAN to "Up a step or down a step; a 3-way's middle keeps.",
    PitchMove.DEPTH to "Keep or up (a 3-way: down, keep, up), by a step that grows with how many splitters deep it is.",
    PitchMove.OWN to "Keep or up (a 3-way: down, keep, up), each splitter by its own step (its number in the build), so two seldom undo each other.",
    PitchMove.SET to "The pitch becomes the splitter's own note (its number in the build × the step), plus the branch.",
)

/** What a belt corner can do to pitch (FAN is a splitter's). */
private val TURN_MOVES = PitchMove.entries.filter { it != PitchMove.FAN }
private val TURN_NOTES = mapOf(
    PitchMove.OFF to "Corners leave the pitch alone.",
    PitchMove.STEP to "A left turn goes up a step, a right turn down.",
    PitchMove.DEPTH to "Left up, right down, by a step that grows with how many splitters deep the corner is.",
    PitchMove.OWN to "Left up, right down, each corner by its own step (its number in the build).",
    PitchMove.SET to "The pitch becomes the corner's own note (its number in the build × the step).",
)

private val COLOUR_NAMES = listOf("plain (7th with convergers)", "sus2", "sus4", "7th", "add9", "6th", "bare fifth")

private val PILE_NOTES = mapOf(
    PilePitch.EACH to "Every marble its own note, all together (the game's way).",
    PilePitch.STRUM to "Their own notes, strummed up from the lowest.",
    PilePitch.RISE to "Up the chord from the lowest, a chord note per marble, strummed.",
    PilePitch.SUM to "One note: their pitches added up, held to the chord. Louder the bigger the pile.",
    PilePitch.MOD to "One note: that sum folded into the first octave, held to the chord.",
    PilePitch.SIZE to "One note: the lowest, up a chord note per marble past the first. Bigger piles ring higher.",
)

private val ATTRS = Attr.entries
private val ATTR_NAMES = mapOf(
    Attr.FIXED to "nothing", Attr.SPEED to "speed", Attr.PILE to "pile size", Attr.PITCH to "pitch",
    Attr.PATH to "path (cells come)", Attr.INPUT to "input", Attr.OWN to "its own",
)

private val VISUAL_NAMES = mapOf(
    Visual.PULSE to "piece pulse", Visual.RIPPLE to "ripple", Visual.GLOW to "glow", Visual.RING to "shockwave",
    Visual.SHARDS to "glass shards", Visual.SPLATTER to "paint splatter", Visual.SPARKS to "sparks",
    Visual.PATH to "light its path",
)

private val SPEED_NAMES = listOf("same speed", "slow down", "speed up")

private val PITCH_NAMES = mapOf(
    PitchFrom.MARBLE to "the marble",
    PitchFrom.WHICH to "which input / exit",
    PitchFrom.BOARD to "height on the board",
    PitchFrom.ROOT to "the root",
)

/**
 * The sound lab (unlocked by tapping the version in Settings seven times): every part of the sound's tuning, applied
 * live to the build on the board and kept on this device. Choices are dropdowns; values are knobs, turned by dragging
 * right or up. Copy settings puts what differs from the game's own sound on the clipboard, to be built into the game's
 * defaults.
 */
@Composable
internal fun ColumnScope.SoundLabSheet(game: Game) {
    val r = game.recipe
    fun set(v: Recipe) = game.tune(v)
    val context = LocalContext.current
    Title("Sound lab")
    Text("Tunes the sound live on this device. Drag a knob right or up to turn it up. Copy settings to send your tuning; Reset goes back to the game's own.",
        style = Body, color = Dim, fontSize = 13.sp)
    Text("Tuning the ${if (game.wire) "wireframe" else "wood"} look. Each look has its own sound: switch looks in Settings to tune the other. Copy settings sends both.",
        style = Body, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    Buttons {
        SheetButton("Copy settings", go = true) {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Divvyrune sound", game.tuningChanges()))
            game.editor.say("Sound settings copied")
        }
        SheetButton("Reset") { set(Recipe.defaultFor(game.wire)) }
    }
    Buttons {
        SheetButton("Randomize") { game.randomizeTuning() }
        SheetButton("Paste") {
            val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            game.pasteTuning(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() ?: "")
        }
    }
    Label("Randomize sets everything but the master volume at random. Paste reads a tuning from Copy settings (both looks) or one look's.")
    SavedTunings(game)

    Section("Listening")
    SideBySide(
        { m -> Select("Starting point", Presets.ALL.map { it.first }, Presets.ALL.indexOfFirst { it.second == r }, m) { set(Presets.ALL[it].second) } },
        { m ->
            Select("Pretend the ways out are", listOf("as they are", "all right", "all wrong"), when (game.pretend) { null -> 0; true -> 1; false -> 2 }, m) {
                game.pretend = when (it) { 1 -> true; 2 -> false; else -> null }
            }
        },
    )

    Tabs(LAB_TABS, game.labTab) { game.labTab = it }
    when (game.labTab) {
        0 -> SoundsTab(game, r)
        1 -> HarmonyTab(game, r)
        2 -> RhythmTab(game, r)
        3 -> MixTab(game, r)
        4 -> RunesTab(game, r)
        else -> ExperimentsTab(game, r)
    }

    Buttons { SheetButton("Close") { game.closeSheet() } }
}

/** The saved tunings: a name to save the look's tuning under, and each saved one to load, rename or delete. */
@Composable
private fun ColumnScope.SavedTunings(game: Game) {
    Section("Saved tunings")
    var name by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        NameField(name, "Name this tuning", Modifier.weight(2f)) { name = it }
        Buttons2 { SheetButton("Save", go = name.isNotBlank()) { game.saveTuning(name); name = "" } }
    }
    if (game.savedTunings.isEmpty()) Label("Nothing saved yet. Saved tunings stay on this device; either look can load any.")
    for (n in game.savedTunings.keys) {
        if (renaming == n) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NameField(newName, n, Modifier.weight(2f)) { newName = it }
                Buttons2 {
                    SheetButton("OK", go = true) { game.renameTuning(n, newName); renaming = null }
                    SheetButton("Cancel") { renaming = null }
                }
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(2f).heightIn(min = 48.dp).background(Raise, RoundedCornerShape(8.dp)).clickable { game.loadTuning(n) }
                .semantics { contentDescription = "Load $n" }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                Text(n, style = Body, color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Buttons2 {
                SheetButton("Rename") { renaming = n; newName = n }
                SheetButton("Delete") { game.deleteTuning(n) }
            }
        }
    }
}

/** Buttons sharing the rest of a row. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.Buttons2(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.weight(2f), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

/** A one-line text field for a name, [hint] showing while it's empty. */
@Composable
private fun NameField(text: String, hint: String, modifier: Modifier, change: (String) -> Unit) {
    Box(modifier.heightIn(min = 48.dp).background(Page, RoundedCornerShape(8.dp)).border(1.dp, Line, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart) {
        if (text.isEmpty()) Text(hint, style = Body, color = Dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(text, change, Modifier.fillMaxWidth(), singleLine = true, textStyle = Body.copy(fontSize = 14.sp, color = Ink), cursorBrush = SolidColor(Ink))
    }
}

/** The lab's tabs, so each kind of setting is a tap away. */
private val LAB_TABS = listOf("Sounds", "Harmony", "Rhythm", "Mix", "Runes", "Experiments")

@Composable
private fun Tabs(names: List<String>, at: Int, pick: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, name ->
            val on = i == at
            Box(Modifier.heightIn(min = 36.dp).background(if (on) Ink else Raise, RoundedCornerShape(18.dp)).clickable { pick(i) }
                .semantics { role = A11yRole.Tab; contentDescription = name + if (on) ", selected" else "" }
                .padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(name, style = Body, color = if (on) Page else Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ColumnScope.SoundsTab(game: Game, r: Recipe) {
    fun set(v: Recipe) = game.tune(v)
    Section("What sounds show")
    Toggle("Show sounds", "Off: nothing shows for any sound, whatever its card picks", r.marbleFlash) { set(r.copy(marbleFlash = it)) }
    Label("Each sound picks what the board shows when it plays (on its card below). Bursts fly the way the marble was going.")
    SideBySide(
        { m -> Select("Colour", listOf("the sound's", "the marble's", "white"), r.flashColour.ordinal, m) { set(r.copy(flashColour = FlashColour.entries[it])) } },
        { m -> Select("Burst size follows", ATTRS.map { if (it == Attr.FIXED) "nothing (largest)" else ATTR_NAMES.getValue(it) }, r.burstBy.ordinal, m) { set(r.copy(burstBy = Attr.entries[it])) } },
    )
    Knobs {
        Knob(game, "Smallest burst", r.burstSmall, 0.2f..2f, String.format(Locale.ROOT, "×%.1f", r.burstSmall)) { r.copy(burstSmall = it) }
        Knob(game, "Largest burst", r.burstBig, 0.2f..2f, String.format(Locale.ROOT, "×%.1f", r.burstBig)) { r.copy(burstBig = it) }
    }
    Section("Marbles")
    Label("Each sounds as the marble crosses the edge into or out of the piece.")
    for (role in listOf(Role.APPEAR, Role.SPLIT_IN, Role.SPLIT, Role.FLIP, Role.JOIN, Role.JOIN_OUT, Role.BRIDGE_IN, Role.BRIDGE_OUT,
        Role.MACHINE_IN, Role.MACHINE_OUT, Role.BLOCK, Role.VANISH)) SoundCard(game, r, role)
    Section("Piles")
    for (role in listOf(Role.STACK, Role.GROW, Role.SCATTER, Role.CARRY)) SoundCard(game, r, role)
    Section("The build")
    for (role in listOf(Role.PAD, Role.BEAT, Role.RIGHT, Role.BLOOM, Role.FOUND)) SoundCard(game, r, role)
}

@Composable
private fun ColumnScope.HarmonyTab(game: Game, r: Recipe) {
    fun set(v: Recipe) = game.tune(v)
    Section("Harmony")
    Toggle("Exit chords", "Each way out owns a chord; off: plain scales, one before solving and one after", r.exitChords) { set(r.copy(exitChords = it)) }
    Toggle("Key walk", "Each level moves the key round the circle of fifths", r.keyWalk) { set(r.copy(keyWalk = it)) }
    Toggle("Mode walk", "The mode darkens across the levels, Lydian to Aeolian; off: the mode below", r.modeWalk) { set(r.copy(modeWalk = it)) }
    Toggle("Relative chord", "A round of chords adds the first one's relative while the spread rune is wide", r.relativeChord) { set(r.copy(relativeChord = it)) }
    Toggle("Sevenths", "Convergers colour the chords with a 7th", r.sevenths) { set(r.copy(sevenths = it)) }
    val sevens = Scale.entries.filter { it.sevenNote }
    Select("Mode (mode walk off)", sevens.map { it.label }, sevens.indexOf(r.mode)) { set(r.copy(mode = sevens[it])) }
    SideBySide(
        { m -> Select("Scale once solved", Scale.entries.map { it.label }, r.scale.ordinal, m) { set(r.copy(scale = Scale.entries[it])) } },
        { m -> Select("Scale before solving", Scale.entries.map { it.label }, r.unfinishedScale.ordinal, m) { set(r.copy(unfinishedScale = Scale.entries[it])) } },
    )
    Label("The scales play with exit chords off.")
    Section("Chord colours")
    Label("How the chords sound while the build settles, while its loop is counted, and once it locks right or wrong.")
    SideBySide(
        { m -> Select("Settling", COLOUR_NAMES, r.chordSettle.ordinal, m) { set(r.copy(chordSettle = ChordColour.entries[it])) } },
        { m -> Select("Counting", COLOUR_NAMES, r.chordCount.ordinal, m) { set(r.copy(chordCount = ChordColour.entries[it])) } },
    )
    SideBySide(
        { m -> Select("Locked right", COLOUR_NAMES, r.chordRight.ordinal, m) { set(r.copy(chordRight = ChordColour.entries[it])) } },
        { m -> Select("Locked wrong", COLOUR_NAMES, r.chordWrong.ordinal, m) { set(r.copy(chordWrong = ChordColour.entries[it])) } },
    )
    Knobs {
        Knob(game, "Key", r.root.toFloat(), 36f..60f, "${NOTE_NAMES[r.root % 12]}${r.root / 12 - 1}", steps = 23) { r.copy(root = it.roundToInt()) }
        Knob(game, "Shortest chord", r.minChordTicks.toFloat(), 1f..32f, "${r.minChordTicks} t", steps = 30) { r.copy(minChordTicks = it.roundToInt()) }
        Knob(game, "Lowest", r.low.toFloat(), -16f..0f, "${r.low}", steps = 15) { r.copy(low = it.roundToInt()) }
        Knob(game, "Highest", r.high.toFloat(), 0f..16f, "+${r.high}", steps = 15) { r.copy(high = it.roundToInt()) }
    }

    Section("Marble pitch")
    Toggle("Chord notes", "Marbles carry chord notes, so every step is a chord note; off: scale steps", r.chordNotes) { set(r.copy(chordNotes = it)) }
    Select("Splitters", PitchMove.entries.map { it.name.lowercase() }, r.splitter.ordinal) { set(r.copy(splitter = PitchMove.entries[it])) }
    Label(SPLIT_NOTES.getValue(r.splitter))
    Select("Belt corners", TURN_MOVES.map { it.name.lowercase() }, TURN_MOVES.indexOf(r.turns).coerceAtLeast(0)) { set(r.copy(turns = TURN_MOVES[it])) }
    Label(TURN_NOTES[r.turns] ?: TURN_NOTES.getValue(PitchMove.STEP))
    val bends = ATTRS.filter { it != Attr.PITCH }
    Select("Pitch follows", bends.map { ATTR_NAMES.getValue(it) }, bends.indexOf(r.pitchBy).coerceAtLeast(0)) { set(r.copy(pitchBy = bends[it])) }
    Label("A marble's notes bend with its speed, pile, path, input or its own value: none at the least, the whole bend at the most (down, if negative).")
    Knobs {
        Knob(game, "Split step", r.splitStep.toFloat(), 1f..6f, "${r.splitStep}", steps = 4) { r.copy(splitStep = it.roundToInt()) }
        Knob(game, "Corner step", r.turnStep.toFloat(), 1f..6f, "${r.turnStep}", steps = 4) { r.copy(turnStep = it.roundToInt()) }
        Knob(game, "Bend", r.pitchSpan.toFloat(), -8f..8f, "${if (r.pitchSpan > 0) "+" else ""}${r.pitchSpan}", steps = 15) { r.copy(pitchSpan = it.roundToInt()) }
        Knob(game, "Input spacing", r.inputSpacing.toFloat(), 0f..6f, "${r.inputSpacing}", steps = 5) { r.copy(inputSpacing = it.roundToInt()) }
    }

}

@Composable
private fun ColumnScope.RhythmTab(game: Game, r: Recipe) {
    fun set(v: Recipe) = game.tune(v)
    Section("Rhythm")
    Toggle("Splitters sound every marble", "Off: once a round, as the turn wraps", r.splitEvery) { set(r.copy(splitEvery = it)) }
    Toggle("Convergers sound every marble", "Off: only marbles from the first input", r.joinEvery) { set(r.copy(joinEvery = it)) }
    Toggle("Loop accents", "Accents spread evenly through the loop play louder; nothing goes quiet", r.accents) { set(r.copy(accents = it)) }
    Toggle("Build up", "Sounds come in one at a time as a build starts; a marble leaving always sounds", r.buildUp) { set(r.copy(buildUp = it)) }
    Toggle("Settle, then open", "Darker and quieter while the build settles", r.settle) { set(r.copy(settle = it)) }
    Toggle("Long paths ring", "A marble that has come a long way rings longer", r.pathRing) { set(r.copy(pathRing = it)) }
    Knobs {
        Knob(game, "Tempo", r.tempo, 1f..8f, String.format(Locale.ROOT, "%.1f/s", r.tempo)) { r.copy(tempo = it) }
        Knob(game, "Accent", r.accentGain, 1f..3f, pct(r.accentGain)) { r.copy(accentGain = it) }
        Knob(game, "Velocity spread", r.velocity, 0f..0.5f, "±${pct(r.velocity)}") { r.copy(velocity = it) }
        Knob(game, "Pile as one: louder", r.repeatBoost, 0f..1f, pct(r.repeatBoost)) { r.copy(repeatBoost = it) }
        Knob(game, "Pile strum", r.strum, 0f..0.12f, ms(r.strum)) { r.copy(strum = it) }
        Knob(game, "Build-up step", r.buildStep.toFloat(), 1f..32f, "${r.buildStep} t", steps = 30) { r.copy(buildStep = it.roundToInt()) }
        Knob(game, "Settling volume", r.settleVol, 0f..1f, pct(r.settleVol)) { r.copy(settleVol = it) }
        Knob(game, "Settling brightness", r.settleOpen, 0.05f..1f, pct(r.settleOpen)) { r.copy(settleOpen = it) }
    }
    Section("Lock")
    Toggle("Know the loop ahead", "On: the count runs over the first loop as soon as the build settles. Off: the loop is heard come round, then the next one is counted",
        r.countAhead) { set(r.copy(countAhead = it)) }
    Knobs {
        Knob(game, "Longest wait", r.lockWait, 10f..600f, if (r.lockWait < 60f) "${r.lockWait.roundToInt()} s" else String.format(Locale.ROOT, "%d:%02d", r.lockWait.roundToInt() / 60, r.lockWait.roundToInt() % 60)) { r.copy(lockWait = it) }
    }

}

@Composable
private fun ColumnScope.MixTab(game: Game, r: Recipe) {
    fun set(v: Recipe) = game.tune(v)
    Section("Timing")
    Label("Sounds go out early by the delay this phone reports for its speaker or headphones (now ${game.outputDelayMs?.let { "$it ms" } ?: "unknown, sound off"}), so they land as marbles cross. If they still feel late, turn Earlier up; early, down. Kept on this device, not in Copy settings.")
    Knobs {
        Dial("Earlier", game.soundEarly.toFloat(), -200f..400f, "${if (game.soundEarly > 0) "+" else ""}${game.soundEarly} ms", 59,
            { v, keep -> game.setSoundEarly(v.roundToInt(), keep) }) { game.setSoundEarly(game.soundEarly) }
    }
    Section("Ensemble")
    Toggle("Rune voices", "More voices double splits, joins and inputs, each fading in and out on its own rune", r.ensemble) { set(r.copy(ensemble = it)) }
    Toggle("Glassy rune voices", "The rune's voices are glassy; off: wooden", r.glassyVoices) { set(r.copy(glassyVoices = it)) }
    Knobs {
        Knob(game, "Rune voices", r.ensembleVol, 0f..1.5f, pct(r.ensembleVol)) { r.copy(ensembleVol = it) }
        Knob(game, "Notes ringing", r.synthVoices.toFloat(), 8f..128f, "${r.synthVoices}", steps = 29) { r.copy(synthVoices = it.roundToInt()) }
    }

    Section("Room and tone")
    Toggle("Pan by position", "Sounds sit left or right by where they are on the board; off: centred", r.pan) { set(r.copy(pan = it)) }
    Knobs {
        Knob(game, "Master", r.master, 0f..1f, pct(r.master)) { r.copy(master = it) }
        Knob(game, "Reverb", r.reverb, 0f..1f, pct(r.reverb)) { r.copy(reverb = it) }
        Knob(game, "Space (room, echo)", r.space, 0f..1f, pct(r.space)) { r.copy(space = it) }
        Knob(game, "Softness", r.softness, 0f..1f, pct(r.softness)) { r.copy(softness = it) }
        Knob(game, "Brightness", r.brightness, 0.5f..2f, String.format(Locale.ROOT, "×%.2f", r.brightness)) { r.copy(brightness = it) }
        Knob(game, "Room extra", r.roomExtra, 0f..1f, pct(r.roomExtra)) { r.copy(roomExtra = it) }
        Knob(game, "Weight", r.weight, 0f..1f, pct(r.weight)) { r.copy(weight = it) }
        Knob(game, "Humanize", r.humanize, 0f..0.03f, ms(r.humanize)) { r.copy(humanize = it) }
        Knob(game, "Pan width", r.panWidth, 0f..1f, pct(r.panWidth)) { r.copy(panWidth = it) }
        Knob(game, "Room before", r.roomBefore, 0f..2f, pct(r.roomBefore)) { r.copy(roomBefore = it) }
        Knob(game, "Room solved", r.roomSolved, 0f..2f, pct(r.roomSolved)) { r.copy(roomSolved = it) }
        Knob(game, "Room size", r.roomSize, 0.5f..0.98f, pct(r.roomSize)) { r.copy(roomSize = it) }
        Knob(game, "Room damping", r.roomDamp, 0f..0.9f, pct(r.roomDamp)) { r.copy(roomDamp = it) }
        Knob(game, "Echo before", r.echoBefore, 0f..1f, pct(r.echoBefore)) { r.copy(echoBefore = it) }
        Knob(game, "Echo solved", r.echoSolved, 0f..1f, pct(r.echoSolved)) { r.copy(echoSolved = it) }
        Knob(game, "Echo feedback", r.echoFeedback, 0f..0.9f, pct(r.echoFeedback)) { r.copy(echoFeedback = it) }
        Knob(game, "Echo tone", r.echoTone, 300f..12000f, hz(r.echoTone)) { r.copy(echoTone = it) }
        Knob(game, "Flange feedback", r.flangeFeedback, 0f..0.9f, pct(r.flangeFeedback)) { r.copy(flangeFeedback = it) }
    }

    Section("Small speakers")
    Knobs {
        Knob(game, "Low lift", r.lift, 0f..1f, pct(r.lift)) { r.copy(lift = it) }
        Knob(game, "Drive", r.drive, 0f..1f, pct(r.drive)) { r.copy(drive = it) }
        Knob(game, "Crush", r.crush, 0f..1f, if (r.crush <= 0f) "off" else "${(16 - 13 * r.crush).roundToInt()} bit") { r.copy(crush = it) }
        Knob(game, "Floor", r.floor, 0f..400f, if (r.floor < 1f) "off" else hz(r.floor)) { r.copy(floor = it) }
        Knob(game, "Compressor", r.compress, 0.02f..1f, pct(r.compress)) { r.copy(compress = it) }
        Knob(game, "Makeup", r.makeup, 0.5f..4f, String.format(Locale.ROOT, "×%.1f", r.makeup)) { r.copy(makeup = it) }
        Knob(game, "Low cut", r.lowCut, 10f..300f, hz(r.lowCut)) { r.copy(lowCut = it) }
    }
}

@Composable
private fun ColumnScope.ExperimentsTab(game: Game, r: Recipe) {
    fun set(v: Recipe) = game.tune(v)
    Section("Experiments")
    Label("Ideas to try; not in the game's own sound or look yet.")
    Select("Pile pitch", PilePitch.entries.map { it.name.lowercase() }, r.pilePitch.ordinal) { set(r.copy(pilePitch = PilePitch.entries[it])) }
    Label("When several marbles in one cell sound together (leaving a splitter or the build, meeting, joining, scattering). " + PILE_NOTES.getValue(r.pilePitch))
    Toggle("Piles as one drop", "Marbles rolling together are drawn as one drop, as wide as the cube root of how many it holds (8 marbles: twice as wide)", r.pileBall) { set(r.copy(pileBall = it)) }
    Toggle("Piles warm with size", "With one drop: sea glass turning amber as the pile reaches 16", r.pileTint) { set(r.copy(pileTint = it)) }
    Select("Drop size follows", ATTRS.map { if (it == Attr.FIXED) "nothing (one marble's size)" else if (it == Attr.PILE) "pile (cube root)" else ATTR_NAMES.getValue(it) }, r.dropBy.ordinal) { set(r.copy(dropBy = Attr.entries[it])) }
    Toggle("Splitter highlight", "The splitter shows where its next marble goes; off: plain splitters, so trails and colours show the way", r.splitterHighlight) { set(r.copy(splitterHighlight = it)) }
    SideBySide(
        { m -> Select("Marble colour", ATTRS.map { if (it == Attr.FIXED) "glass" else ATTR_NAMES.getValue(it) }, r.colourBy.ordinal, m) { set(r.copy(colourBy = Attr.entries[it])) } },
        { m -> Select("Trail length follows", ATTRS.map { if (it == Attr.FIXED) "nothing (longest)" else ATTR_NAMES.getValue(it) }, r.trailBy.ordinal, m) { set(r.copy(trailBy = Attr.entries[it])) } },
    )
    Label("Colour and trail length can follow a marble's speed, pile, pitch, path (cells come), input or its own value, from least to most: colour round the wheel from the start hue, trails from shortest to longest.")
    SideBySide(
        { m -> Select("Splitters", SPEED_NAMES, r.speedSplit.ordinal, m) { set(r.copy(speedSplit = Speed.entries[it])) } },
        { m -> Select("Convergers", SPEED_NAMES, r.speedJoin.ordinal, m) { set(r.copy(speedJoin = Speed.entries[it])) } },
    )
    Label("Marble speed: leaving a splitter or converger a marble goes slower (× 1/ways) or faster (× ways), multiplying along its path; it really moves that many cells a tick.")
    Knobs {
        Knob(game, "Largest drop", r.pileMax, 1f..4f, String.format(Locale.ROOT, "×%.1f", r.pileMax)) { r.copy(pileMax = it) }
        Knob(game, "Start hue", r.hueStart, 0f..360f, "${r.hueStart.roundToInt()}°") { r.copy(hueStart = it) }
        Knob(game, "Hue range", r.hueSpan, 0f..360f, "${r.hueSpan.roundToInt()}°") { r.copy(hueSpan = it) }
        Knob(game, "Shortest trail", r.trailShort, 0f..4f, String.format(Locale.ROOT, "%.1f cells", r.trailShort)) { r.copy(trailShort = it) }
        Knob(game, "Longest trail", r.trailLong, 0f..4f, String.format(Locale.ROOT, "%.1f cells", r.trailLong)) { r.copy(trailLong = it) }
        Knob(game, "Slowest", r.slowest.toFloat(), 2f..16f, "1/${r.slowest}", steps = 13) { r.copy(slowest = it.roundToInt()) }
        Knob(game, "Fastest", r.fastest.toFloat(), 2f..16f, "×${r.fastest}", steps = 13) { r.copy(fastest = it.roundToInt()) }
    }

}

@Composable
private fun ColumnScope.RunesTab(game: Game, r: Recipe) {
    Section("Runes")
    Label("The tides behind the sound: how far they swing, how slowly, and how much each one moves.")
    Knobs {
        Knob(game, "Drift", r.drift, 0f..1f, pct(r.drift)) { r.copy(drift = it) }
        Knob(game, "Tide (slower)", r.tide, 0f..1f, String.format(Locale.ROOT, "×%.1f", Math.pow(10.0, r.tide.toDouble()))) { r.copy(tide = it) }
        Knob(game, "Filter rune", r.filterTide, 0f..1f, "±${pct(r.filterTide)}") { r.copy(filterTide = it) }
        Knob(game, "Swell rune", r.swellTide, 0f..0.6f, "±${pct(r.swellTide)}") { r.copy(swellTide = it) }
        Knob(game, "Spread rune", r.spreadTide, 0f..1f, pct(r.spreadTide)) { r.copy(spreadTide = it) }
        Knob(game, "Flange rune", r.flangeMax, 0f..1f, pct(r.flangeMax)) { r.copy(flangeMax = it) }
        Knob(game, "Flange speed", r.flangeSpeed, 0.1f..4f, String.format(Locale.ROOT, "×%.1f", r.flangeSpeed)) { r.copy(flangeSpeed = it) }
        Knob(game, "Echo rune", r.echoTide, 0f..0.5f, "±${pct(r.echoTide)}") { r.copy(echoTide = it) }
    }
}

/** One sound's settings: on or off, hear it, its instrument and pitch source, its volume, octave, ring and how far it follows the note's pitch. */
@Composable
private fun SoundCard(game: Game, r: Recipe, role: Role) {
    val p = r.part(role)
    fun part(q: Part) = r.copy(parts = r.parts + (role to q))
    val (name, note) = ROLE_NAMES.getValue(role)
    Column(Modifier.fillMaxWidth().background(Raise, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle(name, note, p.on) { game.tune(part(p.copy(on = it))) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Select("Instrument", Inst.entries.map { it.name.lowercase() }, p.inst.ordinal, Modifier.weight(1f), bg = Panel) {
                game.tune(part(p.copy(inst = Inst.entries[it])))
            }
            if (role.marble) Select("Pitch from", PitchFrom.entries.map { PITCH_NAMES.getValue(it) }, p.from.ordinal, Modifier.weight(1f), bg = Panel) {
                game.tune(part(p.copy(from = PitchFrom.entries[it])))
            }
            Box(Modifier.heightIn(min = 40.dp).background(Panel, RoundedCornerShape(8.dp)).clickable { game.hear(role) }.padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center) {
                Text("Hear it", style = Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        if (role.marble) {
            Text("Shows", style = Body, color = Dim, fontSize = 12.sp)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in Visual.entries) {
                    if (v == Visual.PATH && role != Role.VANISH) continue   // only a marble leaving has come the whole way
                    val on = v in p.shows
                    Box(Modifier.heightIn(min = 32.dp).background(if (on) Out else Panel, RoundedCornerShape(16.dp))
                        .clickable { game.tune(part(p.copy(shows = if (on) p.shows - v else Visual.entries.filter { it in p.shows || it == v }))) }
                        .semantics { contentDescription = "${VISUAL_NAMES.getValue(v)}, ${if (on) "on" else "off"}" }
                        .padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Text(VISUAL_NAMES.getValue(v), style = Body, color = if (on) On else Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
        Knobs {
            Knob(game, "Volume", p.vol, 0f..1f, pct(p.vol)) { part(p.copy(vol = it)) }
            Knob(game, "Octave", p.oct.toFloat(), -2f..2f, "${if (p.oct > 0) "+" else ""}${p.oct}", steps = 3) { part(p.copy(oct = it.roundToInt())) }
            Knob(game, "Ring", p.decay, 0.02f..4f, String.format(Locale.ROOT, "%.2f s", p.decay)) { part(p.copy(decay = it)) }
            // 0: the instrument's own pitch (a drum stays one drum), 1: the note's
            Knob(game, "Follow pitch", p.follow, 0f..1f, pct(p.follow)) { part(p.copy(follow = it)) }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = Body, color = Dim, fontSize = 12.sp)

private val NOTE_NAMES = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

private fun pct(x: Float) = "${(x * 100).roundToInt()}%"
private fun ms(s: Float) = "${(s * 1000).roundToInt()} ms"
private fun hz(f: Float) = if (f >= 1000f) String.format(Locale.ROOT, "%.1fk", f / 1000) else "${f.roundToInt()} Hz"

@Composable
private fun Section(text: String) = Text(text, style = Body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))

/** Two settings side by side, each given half the row. */
@Composable
private fun SideBySide(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        a(Modifier.weight(1f)); b(Modifier.weight(1f))
    }

/** A setting on or off: its name and what off means, and the switch. */
@Composable
private fun Toggle(label: String, note: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.semantics { contentDescription = "$label, ${if (on) "on" else "off"}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Body, fontSize = 14.sp)
            Text(note, style = Body, color = Dim, fontSize = 12.sp)
        }
        Box(Modifier.heightIn(min = 32.dp).background(if (on) Out else Line, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center) {
            Text(if (on) "On" else "Off", style = Body, color = if (on) On else Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

/** One of several choices: its name above, the choice in a box that opens a list of them all. */
@Composable
private fun Select(label: String, names: List<String>, picked: Int, modifier: Modifier = Modifier.fillMaxWidth(), bg: Color = Raise, pick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shown = names.getOrElse(picked) { "custom" }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = Body, color = Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).background(bg, RoundedCornerShape(8.dp)).clickable { open = true }
                    .semantics { role = A11yRole.DropdownList; contentDescription = "$label, $shown" }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(shown, style = Body, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("▾", style = Body, color = Dim, fontSize = 13.sp)
            }
            DropdownMenu(open, { open = false }, containerColor = Raise) {
                names.forEachIndexed { i, n ->
                    DropdownMenuItem(
                        text = { Text(n, style = Body, color = if (i == picked) Src else Ink, fontWeight = if (i == picked) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp) },
                        onClick = { open = false; pick(i) },
                    )
                }
            }
        }
    }
}

private val LocalKnobWidth = compositionLocalOf { 80.dp }

/** Knobs in rows, as many to a row as fit the sheet's width (at least three). */
@Composable
private fun Knobs(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = max(3, (maxWidth / KNOB_CELL).toInt())
        CompositionLocalProvider(LocalKnobWidth provides maxWidth / cols) {
            FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

private val KNOB_CELL: Dp = 80.dp
/** How far a drag (right, or up) turns a knob from one end to the other. */
private val KNOB_THROW: Dp = 180.dp

/**
 * A value on a knob: its name above, the value inside. Dragging right or up turns it up, left or down turns it down;
 * it applies live as it turns and is kept once let go. A stepped value snaps to its steps, marked by notches round
 * the dial.
 */
@Composable
private fun Knob(
    game: Game, label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, steps: Int = 0,
    with: (Float) -> Recipe,
) = Dial(label, value, range, shown, steps, { v, keep -> game.tune(with(v), keep) }) { game.keepTuning() }

/** A knob: [turn] takes each new value, and whether to keep it now; [done] when a drag ends. */
@Composable
private fun Dial(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, steps: Int,
    turn: (Float, Boolean) -> Unit, done: () -> Unit,
) {
    val lo = range.start
    val span = range.endInclusive - lo
    val now by rememberUpdatedState(value)
    val apply by rememberUpdatedState(turn)
    val end by rememberUpdatedState(done)
    fun at(f: Float): Float {
        val x = f.coerceIn(0f, 1f)
        return if (steps > 0) lo + (x * (steps + 1)).roundToInt() * span / (steps + 1) else lo + x * span
    }
    val frac = (value.coerceIn(range) - lo) / span
    val src = Src; val line = Line; val body = Panel; val ink = Ink
    Column(Modifier.width(LocalKnobWidth.current).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = Body, color = Dim, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, maxLines = 2, minLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        Box(
            Modifier.size(64.dp)
                .semantics {
                    contentDescription = "$label, $shown"
                    progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range, steps)
                    setProgress { v -> apply(v.coerceIn(range), true); true }
                }
                .pointerInput(lo, span, steps) {
                    var turned = 0f
                    val throwPx = KNOB_THROW.toPx()
                    detectDragGestures(
                        onDragStart = { turned = (now.coerceIn(lo, lo + span) - lo) / span },
                        onDragEnd = { end() },
                        onDragCancel = { end() },
                    ) { change, d ->
                        change.consume()
                        turned = (turned + (d.x - d.y) / throwPx).coerceIn(0f, 1f)
                        apply(at(turned), false)
                    }
                }
                .drawBehind {
                    val c = center
                    val ring = 24.dp.toPx()
                    val stroke = 3.5.dp.toPx()
                    val tl = Offset(c.x - ring, c.y - ring)
                    val box = Size(ring * 2, ring * 2)
                    // the notches: every step of a stepped value (thinned past 32), or just the two ends
                    val marks = if (steps > 0) steps + 2 else 2
                    val every = max(1, ceil((marks - 1) / 32.0).toInt())
                    for (k in 0 until marks) {
                        if (k % every != 0 && k != marks - 1) continue
                        val a = (START + SWEEP * k / (marks - 1)) * PI.toFloat() / 180
                        val u = Offset(cos(a), sin(a))
                        drawLine(if (k <= frac * (marks - 1) + 1e-3f) src else line, c + u * (ring + 4.dp.toPx()), c + u * (ring + 7.5.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
                    }
                    drawArc(line, START, SWEEP, false, tl, box, style = Stroke(stroke, cap = StrokeCap.Round))
                    if (frac > 0f) drawArc(src, START, SWEEP * frac, false, tl, box, style = Stroke(stroke, cap = StrokeCap.Round))
                    // the knob itself, its pointer at the value
                    drawCircle(body, ring - stroke)
                    val a = (START + SWEEP * frac) * PI.toFloat() / 180
                    val u = Offset(cos(a), sin(a))
                    drawLine(ink, c + u * (ring - stroke - 5.dp.toPx()), c + u * (ring - stroke - 1.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(shown, style = BodyTnum, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

/** The dial runs clockwise from bottom left (135°) through the top to bottom right, 270° in all. */
private const val START = 135f
private const val SWEEP = 270f
