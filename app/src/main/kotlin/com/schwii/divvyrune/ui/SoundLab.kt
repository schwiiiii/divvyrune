package com.schwii.divvyrune.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schwii.divvyrune.game.Game
import com.schwii.divvyrune.sound.Inst
import com.schwii.divvyrune.sound.Part
import com.schwii.divvyrune.sound.PitchFrom
import com.schwii.divvyrune.sound.Presets
import com.schwii.divvyrune.sound.Scale
import com.schwii.divvyrune.sound.SplitMode
import com.schwii.divvyrune.sound.Recipe
import com.schwii.divvyrune.sound.Role
import java.util.Locale
import kotlin.math.roundToInt

/** What each sound is called in the lab, and when it plays. */
private val ROLE_NAMES = mapOf(
    Role.APPEAR to ("Marble appears" to "An input sends a marble in"),
    Role.SPLIT to ("Splitter passes" to "A marble leaves a splitter, at its new pitch"),
    Role.FLIP to ("Splitter flips" to "A splitter's turn moves on to its next exit"),
    Role.JOIN to ("Converger joins" to "A marble enters a converger"),
    Role.STACK to ("Marbles meet" to "Marbles from different cells meet in one: a strum, a note each"),
    Role.VANISH to ("Marble leaves" to "A marble leaves the build"),
)

private val SPLIT_NOTES = mapOf(
    SplitMode.CHORD to "Through the chord's notes: a 2-way keeps or goes up two, a 3-way goes down, keeps or up.",
    SplitMode.HYBRID to "Chord notes, by steps that grow with how many splitters deep it is.",
    SplitMode.DEPTH to "Scale steps that grow with how many splitters deep it is.",
    SplitMode.FAN to "Scale steps up and down by the split step.",
)

/**
 * The sound lab (unlocked by tapping the version in Settings seven times): every part of the sound's tuning, applied
 * live to the build on the board and kept on this device. Copy settings puts what differs from the game's own sound on
 * the clipboard, to be built into the game's defaults.
 */
@Composable
internal fun ColumnScope.SoundLabSheet(game: Game) {
    val r = game.recipe
    fun set(v: Recipe) = game.tune(v)
    val context = LocalContext.current
    Title("Sound lab")
    Text("Tunes the sound live on this device. Copy settings to send your tuning; Reset goes back to the game's own.",
        style = Body, color = Dim, fontSize = 13.sp)
    Buttons {
        SheetButton("Copy settings", go = true) {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Divvyrune sound", r.changes()))
            game.editor.say("Sound settings copied")
        }
        SheetButton("Reset") { set(Recipe()) }
    }

    Section("Starting points")
    Chips(Presets.ALL.map { it.first }, Presets.ALL.indexOfFirst { it.second == r }) { set(Presets.ALL[it].second) }

    Section("Listening")
    Text("Pretend the ways out are", style = Body, color = Dim, fontSize = 12.sp)
    Chips(listOf("as they are", "all right", "all wrong"), when (game.pretend) { null -> 0; true -> 1; false -> 2 }) {
        game.pretend = when (it) { 1 -> true; 2 -> false; else -> null }
    }
    Toggle("Phone speaker preview", "Cuts what a phone's speaker can't play (under ~200 Hz), to hear it on headphones", game.phonePreview) { game.previewPhone(it) }

    Section("Harmony")
    Toggle("Exit chords", "Each way out owns a chord; off: plain scales, one before solving and one after", r.exitChords) { set(r.copy(exitChords = it)) }
    Toggle("Key walk", "Each level moves the key round the circle of fifths", r.keyWalk) { set(r.copy(keyWalk = it)) }
    Toggle("Mode walk", "The mode darkens across the levels, Lydian to Aeolian; off: the mode below", r.modeWalk) { set(r.copy(modeWalk = it)) }
    val sevens = Scale.entries.filter { it.sevenNote }
    Label("Mode (mode walk off)")
    Chips(sevens.map { it.label }, sevens.indexOf(r.mode)) { set(r.copy(mode = sevens[it])) }
    Label("Scale once solved (exit chords off)")
    Chips(Scale.entries.map { it.label }, r.scale.ordinal) { set(r.copy(scale = Scale.entries[it])) }
    Label("Scale before solving (exit chords off)")
    Chips(Scale.entries.map { it.label }, r.unfinishedScale.ordinal) { set(r.copy(unfinishedScale = Scale.entries[it])) }
    Toggle("Relative chord", "A round of chords adds the first one's relative while the spread rune is wide", r.relativeChord) { set(r.copy(relativeChord = it)) }
    LabSlider(game, "Shortest chord", r.minChordTicks.toFloat(), 1f..32f, "${r.minChordTicks} ticks", steps = 30) { r.copy(minChordTicks = it.roundToInt()) }
    LabSlider(game, "Key", r.root.toFloat(), 36f..60f, "${NOTE_NAMES[r.root % 12]}${r.root / 12 - 1}", steps = 23) { r.copy(root = it.roundToInt()) }
    LabSlider(game, "Lowest", r.low.toFloat(), -16f..0f, "${r.low} degrees", steps = 15) { r.copy(low = it.roundToInt()) }
    LabSlider(game, "Highest", r.high.toFloat(), 0f..16f, "+${r.high} degrees", steps = 15) { r.copy(high = it.roundToInt()) }

    Section("Splitters")
    Chips(SplitMode.entries.map { it.name.lowercase() }, r.splitter.ordinal) { set(r.copy(splitter = SplitMode.entries[it])) }
    Text(SPLIT_NOTES.getValue(r.splitter), style = Body, color = Dim, fontSize = 12.sp)
    LabSlider(game, "Split step (fan)", r.splitStep.toFloat(), 1f..4f, "${r.splitStep}", steps = 2) { r.copy(splitStep = it.roundToInt()) }
    LabSlider(game, "Input spacing", r.inputSpacing.toFloat(), 0f..6f, "${r.inputSpacing}", steps = 5) { r.copy(inputSpacing = it.roundToInt()) }

    Section("Rhythm")
    LabSlider(game, "Tempo", r.tempo, 1f..8f, String.format(Locale.ROOT, "%.2g ticks/s", r.tempo)) { r.copy(tempo = it) }
    Toggle("Splitters sound every marble", "Off: once a round, as the turn wraps", r.splitEvery) { set(r.copy(splitEvery = it)) }
    Toggle("Convergers sound every marble", "Off: only marbles from the first input", r.joinEvery) { set(r.copy(joinEvery = it)) }
    Toggle("Loop accents", "Accents spread evenly through the loop; off-beats play softer", r.accents) { set(r.copy(accents = it)) }
    LabSlider(game, "Ghost notes", r.ghost, 0f..1f, pct(r.ghost)) { r.copy(ghost = it) }
    Toggle("Build up", "Sounds come in one at a time as a build starts; a marble leaving always sounds", r.buildUp) { set(r.copy(buildUp = it)) }
    Toggle("Settle, then open", "Darker and quieter while the build settles", r.settle) { set(r.copy(settle = it)) }
    Toggle("Mark the loop", "A low note on the first step of every loop", r.downbeat) { set(r.copy(downbeat = it)) }
    Toggle("Long paths ring", "A marble that has come a long way rings longer", r.pathRing) { set(r.copy(pathRing = it)) }
    LabSlider(game, "Pile strum", r.strum, 0f..0.12f, ms(r.strum)) { r.copy(strum = it) }

    Section("Sounds")
    for (role in listOf(Role.APPEAR, Role.SPLIT, Role.FLIP, Role.JOIN, Role.STACK, Role.VANISH)) {
        val p = r.part(role)
        fun part(q: Part) = r.copy(parts = r.parts + (role to q))
        val (name, note) = ROLE_NAMES.getValue(role)
        Column(Modifier.fillMaxWidth().background(Raise, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Toggle(name, note, p.on) { set(part(p.copy(on = it))) }
            Box(Modifier.heightIn(min = 36.dp).background(Panel, RoundedCornerShape(18.dp)).clickable { game.hear(role) }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("Hear it", style = Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Chips(Inst.entries.map { it.name.lowercase() }, p.inst.ordinal) { set(part(p.copy(inst = Inst.entries[it]))) }
            LabSlider(game, "Volume", p.vol, 0f..1f, pct(p.vol)) { part(p.copy(vol = it)) }
            LabSlider(game, "Octave", p.oct.toFloat(), -2f..2f, "${if (p.oct > 0) "+" else ""}${p.oct}", steps = 3) { part(p.copy(oct = it.roundToInt())) }
            LabSlider(game, "Ring", p.decay, 0.02f..4f, String.format(Locale.ROOT, "%.2f s", p.decay)) { part(p.copy(decay = it)) }
            Label("Pitch from")
            Chips(PitchFrom.entries.map { it.name.lowercase() }, p.from.ordinal) { set(part(p.copy(from = PitchFrom.entries[it]))) }
        }
    }

    Section("Voices")
    LabSlider(game, "Sounds per tick", r.maxVoices.toFloat(), 1f..40f, "${r.maxVoices}", steps = 38) { r.copy(maxVoices = it.roundToInt()) }
    LabSlider(game, "Breathes with swell", r.voiceBreath, 0f..0.5f, "±${pct(r.voiceBreath)}") { r.copy(voiceBreath = it) }
    LabSlider(game, "Notes ringing at once", r.synthVoices.toFloat(), 8f..128f, "${r.synthVoices}", steps = 119) { r.copy(synthVoices = it.roundToInt()) }

    Section("Room and tone")
    LabSlider(game, "Master", r.master, 0f..1f, pct(r.master)) { r.copy(master = it) }
    LabSlider(game, "Reverb", r.reverb, 0f..1f, pct(r.reverb)) { r.copy(reverb = it) }
    LabSlider(game, "Space (room, echo)", r.space, 0f..1f, pct(r.space)) { r.copy(space = it) }
    LabSlider(game, "Softness", r.softness, 0f..1f, pct(r.softness)) { r.copy(softness = it) }
    LabSlider(game, "Weight", r.weight, 0f..1f, pct(r.weight)) { r.copy(weight = it) }
    LabSlider(game, "Humanize", r.humanize, 0f..0.03f, ms(r.humanize)) { r.copy(humanize = it) }
    Toggle("Pan by position", "Sounds sit left or right by where they are on the board; off: centred", r.pan) { set(r.copy(pan = it)) }
    Toggle("Flashes", "Pieces and marbles flash when they sound", r.marbleFlash) { set(r.copy(marbleFlash = it)) }

    Section("Small speakers")
    LabSlider(game, "Low lift", r.lift, 0f..1f, pct(r.lift)) { r.copy(lift = it) }
    LabSlider(game, "Drive", r.drive, 0f..1f, pct(r.drive)) { r.copy(drive = it) }
    LabSlider(game, "Crush", r.crush, 0f..1f, if (r.crush <= 0f) "off" else "${(16 - 13 * r.crush).roundToInt()} bits") { r.copy(crush = it) }
    LabSlider(game, "Floor", r.floor, 0f..400f, if (r.floor < 1f) "off" else "${r.floor.roundToInt()} Hz") { r.copy(floor = it) }

    Section("Runes")
    LabSlider(game, "Drift", r.drift, 0f..1f, pct(r.drift)) { r.copy(drift = it) }
    LabSlider(game, "Tide (slower)", r.tide, 0f..1f, String.format(Locale.ROOT, "×%.1f", Math.pow(10.0, r.tide.toDouble()))) { r.copy(tide = it) }

    Buttons { SheetButton("Close") { game.closeSheet() } }
}

@Composable
private fun Label(text: String) = Text(text, style = Body, color = Dim, fontSize = 12.sp)

private val NOTE_NAMES = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

private fun pct(x: Float) = "${(x * 100).roundToInt()}%"
private fun ms(s: Float) = "${(s * 1000).roundToInt()} ms"

@Composable
private fun Section(text: String) = Text(text, style = Body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))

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

/** A value on a slider: applied live as it moves, kept once let go. */
@Composable
private fun LabSlider(
    game: Game, label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, steps: Int = 0,
    with: (Float) -> Recipe,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = Body, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(shown, style = BodyTnum, color = Dim, fontSize = 13.sp)
        }
        Slider(
            value = value.coerceIn(range), onValueChange = { game.tune(with(it), keep = false) }, valueRange = range, steps = steps,
            onValueChangeFinished = { game.keepTuning() },
            colors = SliderDefaults.colors(thumbColor = Src, activeTrackColor = Src, inactiveTrackColor = Line, activeTickColor = Src, inactiveTickColor = Line),
            modifier = Modifier.semantics { contentDescription = "$label, $shown" },
        )
    }
}

/** One of several choices, as a scrolling row of chips. */
@Composable
private fun Chips(names: List<String>, picked: Int, pick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, n ->
            Box(Modifier.heightIn(min = 36.dp).background(if (i == picked) Ink else Panel, RoundedCornerShape(18.dp)).clickable { pick(i) }
                .padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(n, style = Body, color = if (i == picked) On else Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}
