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
import com.schwii.divvyrune.sound.Recipe
import com.schwii.divvyrune.sound.Role
import java.util.Locale
import kotlin.math.roundToInt

/** What each sound is called in the lab. */
private val ROLE_NAMES = mapOf(
    Role.APPEAR to "Marble appears", Role.SPLIT to "Splitter passes", Role.JOIN to "Converger joins",
    Role.VANISH to "Marble leaves", Role.STACK to "Marbles meet (pile)",
)

/**
 * The sound lab (unlocked by tapping the version in Settings seven times): every value of the sound's tuning, applied
 * live to the build on the board and kept on this device. Copy settings puts what differs from the game's own sound on
 * the clipboard, to be built into the game's defaults.
 */
@Composable
internal fun ColumnScope.SoundLabSheet(game: Game) {
    val r = game.recipe
    fun set(v: Recipe, keep: Boolean = true) = game.tune(v, keep)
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

    Section("Rhythm")
    Toggle("Splitters sound every marble", "Off: once a round, as the turn wraps", r.splitEvery) { set(r.copy(splitEvery = it)) }
    Toggle("Convergers sound every marble", "Off: only marbles from the first input", r.joinEvery) { set(r.copy(joinEvery = it)) }
    Toggle("Build up as a build starts", "Sounds come in one at a time; a marble leaving always sounds", r.buildUp) { set(r.copy(buildUp = it)) }
    Toggle("Relative chord", "A round of chords adds the first one's relative while the spread rune is wide", r.relativeChord) { set(r.copy(relativeChord = it)) }
    LabSlider(game, "Ghost notes", r.ghost, 0f..1f, pct(r.ghost)) { r.copy(ghost = it) }
    LabSlider(game, "Shortest chord", r.minChordTicks.toFloat(), 1f..32f, "${r.minChordTicks} ticks", steps = 30) { r.copy(minChordTicks = it.roundToInt()) }
    LabSlider(game, "Pile strum", r.strum, 0f..0.12f, ms(r.strum)) { r.copy(strum = it) }

    Section("Voices")
    LabSlider(game, "Sounds per tick", r.maxVoices.toFloat(), 1f..40f, "${r.maxVoices}", steps = 38) { r.copy(maxVoices = it.roundToInt()) }
    LabSlider(game, "Breathes with swell", r.voiceBreath, 0f..0.5f, "±${pct(r.voiceBreath)}") { r.copy(voiceBreath = it) }
    LabSlider(game, "Notes ringing at once", r.synthVoices.toFloat(), 8f..128f, "${r.synthVoices}", steps = 119) { r.copy(synthVoices = it.roundToInt()) }

    Section("Sounds")
    for (role in Role.entries) {
        val p = r.part(role)
        fun part(q: Part) = r.copy(parts = r.parts + (role to q))
        Column(Modifier.fillMaxWidth().background(Raise, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ROLE_NAMES.getValue(role), style = Body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Chips(Inst.entries.map { it.name.lowercase() }, p.inst.ordinal) { set(part(p.copy(inst = Inst.entries[it]))) }
            LabSlider(game, "Volume", p.vol, 0f..1f, pct(p.vol)) { part(p.copy(vol = it)) }
            LabSlider(game, "Octave", p.oct.toFloat(), -2f..2f, "${if (p.oct > 0) "+" else ""}${p.oct}", steps = 3) { part(p.copy(oct = it.roundToInt())) }
            LabSlider(game, "Ring", p.decay, 0.05f..4f, String.format(Locale.ROOT, "%.2f s", p.decay)) { part(p.copy(decay = it)) }
            Text("Pitch from", style = Body, color = Dim, fontSize = 12.sp)
            Chips(PitchFrom.entries.map { it.name.lowercase() }, p.from.ordinal) { set(part(p.copy(from = PitchFrom.entries[it]))) }
        }
    }

    Section("Room and tone")
    LabSlider(game, "Master", r.master, 0f..1f, pct(r.master)) { r.copy(master = it) }
    LabSlider(game, "Reverb", r.reverb, 0f..1f, pct(r.reverb)) { r.copy(reverb = it) }
    LabSlider(game, "Space (room, echo)", r.space, 0f..1f, pct(r.space)) { r.copy(space = it) }
    LabSlider(game, "Softness", r.softness, 0f..1f, pct(r.softness)) { r.copy(softness = it) }
    LabSlider(game, "Weight", r.weight, 0f..1f, pct(r.weight)) { r.copy(weight = it) }
    LabSlider(game, "Low lift", r.lift, 0f..1f, pct(r.lift)) { r.copy(lift = it) }
    LabSlider(game, "Floor", r.floor, 0f..400f, if (r.floor < 1f) "off" else "${r.floor.roundToInt()} Hz") { r.copy(floor = it) }
    LabSlider(game, "Humanize", r.humanize, 0f..0.03f, ms(r.humanize)) { r.copy(humanize = it) }

    Section("Runes")
    LabSlider(game, "Drift", r.drift, 0f..1f, pct(r.drift)) { r.copy(drift = it) }
    LabSlider(game, "Tide (slower)", r.tide, 0f..1f, String.format(Locale.ROOT, "×%.1f", Math.pow(10.0, r.tide.toDouble()))) { r.copy(tide = it) }

    Section("Pitch")
    LabSlider(game, "Key", r.root.toFloat(), 36f..60f, "${NOTE_NAMES[r.root % 12]}${r.root / 12 - 1}", steps = 23) { r.copy(root = it.roundToInt()) }
    LabSlider(game, "Lowest", r.low.toFloat(), -16f..0f, "${r.low} degrees", steps = 15) { r.copy(low = it.roundToInt()) }
    LabSlider(game, "Highest", r.high.toFloat(), 0f..16f, "+${r.high} degrees", steps = 15) { r.copy(high = it.roundToInt()) }

    Buttons { SheetButton("Close") { game.closeSheet() } }
}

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
