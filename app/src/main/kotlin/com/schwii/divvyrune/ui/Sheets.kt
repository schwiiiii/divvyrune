package com.schwii.divvyrune.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.schwii.divvyrune.board.BoardRenderer
import com.schwii.divvyrune.board.BoardState
import com.schwii.divvyrune.engine.Cell
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import com.schwii.divvyrune.engine.LETTERS
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.LESSONS
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.encodeGrid
import com.schwii.divvyrune.engine.encodeLine
import com.schwii.divvyrune.game.Game
import com.schwii.divvyrune.game.Sheet

/** The open sheet, rising from the bottom over a dimmed game; tapping the dimmed part or Back closes it. */
@Composable
fun SheetHost(game: Game) {
    val sheet = game.sheet ?: return
    BackHandler { game.closeSheet() }
    val none = remember { MutableInteractionSource() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Scrim).clickable(none, null) { game.closeSheet() }) {
        Column(
            // the sound lab stays low, so the board it tunes keeps playing in view above it
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * (if (sheet == Sheet.SoundLab) 0.5f else 0.82f))
                .background(Panel, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                .drawBehind { drawLine(Line, Offset(14.dp.toPx(), 0f), Offset(size.width - 14.dp.toPx(), 0f), 1.dp.toPx()) }
                .clickable(none, null) {}   // taps on the card stay on the card
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (sheet) {
                is Sheet.Result -> ResultSheet(game, sheet)
                Sheet.Levels -> LevelsSheet(game)
                Sheet.Text -> TextSheet(game)
                Sheet.Builder -> BuilderSheet(game)
                Sheet.Machines -> MachinesSheet(game)
                Sheet.Settings -> SettingsSheet(game)
                Sheet.Runes -> RunesSheet(game)
                Sheet.SoundLab -> SoundLabSheet(game)
            }
        }
    }
}

@Composable
internal fun Title(text: String, color: Color = Ink) =
    Text(text, style = Body, color = color, fontWeight = FontWeight.Bold, fontSize = 20.sp)

@Composable
internal fun Buttons(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
internal fun RowScope.SheetButton(label: String, go: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).heightIn(min = 48.dp).background(if (go) Out else Raise, RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Body, color = if (go) On else Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
}

// ---------- result ----------

@Composable
private fun ColumnScope.ResultSheet(game: Game, r: Sheet.Result) {
    val v = r.verdict
    val title = if (v.solved) "Solved" else "Not yet"
    Title(title, if (v.solved) Out else Src)
    if (v.rows.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TableRow(listOf("out", "exact", "target", "measured"), null, header = true)
            for (row in v.rows) {
                TableRow(
                    listOf(LETTERS[row.id].toString(), row.exact.toString(), row.target?.toString() ?: "–", if (row.measured.isNaN()) "–" else f3(row.measured)),
                    if (row.target == null) null else row.ok,
                )
            }
        }
    }
    if (v.reasons.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (reason in v.reasons) Row {
                Text("•", style = Body, fontSize = 14.sp, modifier = Modifier.width(18.dp), textAlign = TextAlign.Center)
                Text(reason, style = Body, fontSize = 14.sp, lineHeight = 1.5.em)
            }
        }
    }
    val m = r.metrics
    val best = r.best?.takeIf { it.pieces >= 0 }
    val base = game.baseline(game.levelIndex)
    MetricBlock("Pieces", m.pieces.toString(), "${m.belts} belts · ${m.splits} split · ${m.merges} join · ${m.bridges} bridge${if (m.bridges == 1) "" else "s"}" +
            if (m.machines > 0) " · ${m.machines} machine${if (m.machines == 1) "" else "s"}, every piece inside counted" else "",
        best?.let { "best ${it.pieces}" }, base?.pieces, m.pieces)
    MetricBlock("Footprint", if (m.area > 0) "${m.w}×${m.h}" else "–", "area ${m.area}: the machine's rectangle, inputs aside",
        best?.let { "best area ${it.area}" }, base?.area, m.area)
    Buttons {
        SheetButton("Keep building") { game.closeSheet() }
        if (r.next) SheetButton("Next level", go = true) { game.loadLevel(game.levelIndex + 1) }
        if (r.save) SheetButton("Save level", go = true) { game.saveCustom() }
    }
}

@Composable
private fun TableRow(cells: List<String>, ok: Boolean?, header: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, c ->
            val m = if (i == 0) Modifier.width(30.dp) else Modifier.weight(1f)
            if (header) Text(c.uppercase(), m, style = Body, color = Dim, fontSize = 11.sp, letterSpacing = 0.06.em)
            else Text(c, m, style = BodyTnum, fontSize = 14.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Medium)
        }
        Text(
            when (ok) { true -> "✓"; false -> "✗"; null -> "" }, Modifier.width(16.dp),
            style = Body, color = if (ok == true) Out else Bad, fontSize = 14.sp,
        )
    }
}


/** One metric: its value and what it's made of, the level's best, and where it sits among many solutions. */
@Composable
private fun MetricBlock(label: String, value: String, note: String, best: String?, baseline: List<Int>?, yours: Int) {
    Row(Modifier.fillMaxWidth().background(Raise, RoundedCornerShape(8.dp)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = Body, color = Dim, fontSize = 12.sp)
                if (best != null) Text(best, style = BodyTnum, color = Out, fontSize = 12.sp)
            }
            Text(value, style = BodyTnum, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(note, style = BodyTnum, color = Dim, fontSize = 11.sp)
        }
        if (baseline != null && baseline.size >= MIN_SAMPLES) Histogram(baseline, yours, Modifier.width(120.dp))
    }
}

// ---------- levels ----------

/**
 * The levels as cards, three to a row, each under its number: solved ones outlined green with the solving build and
 * best scores; started ones with the build so far and the last Check's score; unstarted ones a question mark.
 */
@Composable
private fun ColumnScope.LevelsSheet(game: Game) {
    Title("Levels")
    Text("Learn", style = Body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    CardGrid((0 until game.firstLevel).toList()) { i, m -> LevelCard(game, i, m.current(i == game.levelIndex)) }
    Text("Puzzles", style = Body, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
    CardGrid((game.firstLevel until game.firstLevel + LEVELS.size).toList()) { i, m -> LevelCard(game, i, m.current(i == game.levelIndex)) }
    Text("Your levels", style = Body, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
    CardGrid((game.firstLevel + LEVELS.size..game.levelCount).toList()) { i, m ->
        if (i < game.levelCount) LevelCard(game, i, m.current(i == game.levelIndex)) else NewLevelCard(game, m.current(game.inBuilder))
    }
    Buttons {
        SheetButton("Build as text") { game.showText() }
        if (game.isCustom(game.levelIndex)) SheetButton("Delete ${game.label(game.levelIndex)}") { game.deleteCustom(game.levelIndex) }
        SheetButton("Close") { game.closeSheet() }
    }
}

/** The sheet opens scrolled to the level that's open. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.current(isCurrent: Boolean): Modifier {
    if (!isCurrent) return this
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { requester.bringIntoView() }
    return bringIntoViewRequester(requester)
}

@Composable
private fun CardGrid(items: List<Int>, card: @Composable (Int, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in items.chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in row) card(i, Modifier.weight(1f))
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** The card that opens the level builder: a plus, and the builder's own build so far once there is one. */
@Composable
private fun NewLevelCard(game: Game, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.background(Raise, shape).clip(shape).clickable { game.openBuilder() }.padding(6.dp)
            .semantics { contentDescription = "Build a new level" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Page), contentAlignment = Alignment.Center) {
            Text("+", style = Body, color = if (game.inBuilder) Src else Dim, fontWeight = FontWeight.Bold, fontSize = 40.sp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("design one,", style = Body, color = Dim, fontSize = 11.sp, maxLines = 1)
            Text("solve it, save it", style = Body, color = Dim, fontSize = 11.sp, maxLines = 1)
        }
        Text("New", style = Body, color = if (game.inBuilder) Src else Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}

@Composable
private fun LevelCard(game: Game, i: Int, modifier: Modifier) {
    val level = game.levelAt(i)
    val saved = game.saved(i)
    val best = saved.best
    val shown = (if (best != null) saved.solution else null) ?: saved.build
    val tiles = remember(level, shown) { shown.takeIf { it.isNotBlank() }?.let { decodeGrid(it, settle = !level.lesson).tiles }?.takeIf { it.isNotEmpty() }
        ?: LESSONS.firstOrNull { it.level == level }?.startTiles }
    val density = LocalDensity.current
    val px = with(density) { 100.dp.roundToPx() }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.background(Raise, shape).then(if (best != null) Modifier.border(2.dp, Out, shape) else Modifier)
            .clip(shape).clickable { game.loadLevel(i) }.padding(6.dp)
            .semantics { contentDescription = "Level ${game.label(i)}" + if (best != null) ", solved" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Page), contentAlignment = Alignment.Center) {
            if (tiles != null) {
                val img = remember(level, shown, px) { buildPreview(level, tiles, px, density.density, game.board.lib).asImageBitmap() }
                Image(img, null, Modifier.fillMaxSize())
            } else Text("?", style = Body, color = Dim, fontWeight = FontWeight.Bold, fontSize = 32.sp)
        }
        val checked = saved.checked
        val (line1, line2) = when {
            best != null && best.pieces >= 0 -> parts(best.pieces) to "area ${best.area}"
            checked != null -> "✗ ${parts(checked.pieces)}" to "area ${checked.area}"
            else -> " " to " "
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(line1, style = BodyTnum, color = Dim, fontSize = 11.sp, maxLines = 1)
            Text(line2, style = BodyTnum, color = Dim, fontSize = 11.sp, maxLines = 1)
        }
        Text(game.label(i), style = BodyTnum, color = if (i == game.levelIndex) Src else Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}

/** The app's settings: the look, wood or wireframe. */
@Composable
private fun SettingsSheet(game: Game) {
    Title("Settings")
    Text("Look", style = Body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    Buttons {
        SheetButton(if (!game.wire) "✓ Wood" else "Wood", go = !game.wire) { game.wire = false }
        SheetButton(if (game.wire) "✓ Wireframe" else "Wireframe", go = game.wire) { game.wire = true }
    }
    Text("Wood: walnut and maple blocks. Wireframe: white lines on dark, a splitter's next branch lit.", style = Body, color = Dim, fontSize = 13.sp)
    Text("Sound", style = Body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    Buttons {
        SheetButton(if (game.soundOn) "✓ On" else "On", go = game.soundOn) { game.switchSound(true) }
        SheetButton(if (!game.soundOn) "✓ Off" else "Off", go = !game.soundOn) { game.switchSound(false) }
    }
    Text("Your build plays as it runs, at the media volume. Wood sounds woody, wireframe glassy.", style = Body, color = Dim, fontSize = 13.sp)
    if (game.labUnlocked) Buttons { SheetButton("Sound lab") { game.showSoundLab() } }
    Buttons { SheetButton("Close") { game.closeSheet() } }
    // the version; tapping it seven times unlocks the sound lab
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
    Text("Divvyrune $version", style = Body, color = Dim, fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) { game.tapVersion() }, textAlign = TextAlign.Center)
}

/**
 * The machines this level may use: each solved level's best builds, as cards with the build and what it's best at.
 * Tapping one puts it in the tray to drag onto the board.
 */
@Composable
private fun MachinesSheet(game: Game) {
    Title("Machines")
    val choices = remember(game.levelIndex) { game.machineChoices() }
    if (choices.isEmpty()) {
        Text("Solve a level and its best builds become machines: whole builds you can place here as a single piece. " +
            "A build's inputs and outputs must line up across its middle: left and right on one row, top and bottom in one column.",
            style = Body, color = Dim, fontSize = 14.sp)
    } else {
        Text("A machine is a solved build placed as one piece. Its pieces all count; its sides stay as they were built. " +
            "Only builds whose inputs and outputs line up across the middle become machines.",
            style = Body, color = Dim, fontSize = 13.sp)
        val density = LocalDensity.current
        val px = with(density) { 100.dp.roundToPx() }
        CardGrid(choices.indices.toList()) { k, modifier ->
            val ch = choices[k]
            val shape = RoundedCornerShape(10.dp)
            Column(
                modifier.background(Raise, shape).clip(shape).clickable { game.pickMachine(ch.hash) }.padding(6.dp)
                    .semantics { contentDescription = "Machine from level ${game.label(ch.level)}, ${game.levelAt(ch.level).ratios}, ${ch.best.joinToString()}" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Page), contentAlignment = Alignment.Center) {
                    val img = remember(ch.hash, px) { buildPreview(game.levelAt(ch.level), ch.tiles, px, density.density, game.board.lib).asImageBitmap() }
                    Image(img, null, Modifier.fillMaxSize())
                }
                Text(game.levelAt(ch.level).ratios, style = BodyTnum, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, textAlign = TextAlign.Center)
                Text("best " + ch.best.joinToString(" · ") { it.substringAfterLast(' ') }, style = Body, color = Dim, fontSize = 11.sp, maxLines = 2, textAlign = TextAlign.Center)
                Text(game.label(ch.level), style = BodyTnum, color = Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
        }
    }
    Buttons { SheetButton("Close") { game.closeSheet() } }
}

private fun parts(n: Int) = if (n == 1) "1 piece" else "$n pieces"

/** A still picture of [tiles] on the table, fitted into a [px]-pixel square. */
private fun buildPreview(level: Level, tiles: Map<Cell, Tile>, px: Int, density: Float, lib: com.schwii.divvyrune.engine.MachineLib): Bitmap {
    val w = tiles.keys.maxOf { it.x } - tiles.keys.minOf { it.x } + 1
    val h = tiles.keys.maxOf { it.y } - tiles.keys.minOf { it.y } + 1
    val state = BoardState(level, LinkedHashMap(tiles), density, lib).apply { z = minOf(px * 0.88f / maxOf(w, h), px / 2.4f) }
    state.fit(px.toFloat(), px.toFloat())
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    BoardRenderer(state, reduceMotion = true).draw(android.graphics.Canvas(bmp), px, px)
    return bmp
}

// ---------- build as text ----------

/** Turns `<b>…</b>` spans into bold ink on dim text. */
private fun legend(s: String): AnnotatedString = buildAnnotatedString {
    var rest = s
    while (true) {
        val a = rest.indexOf("<b>")
        if (a < 0) { append(rest); break }
        append(rest.substring(0, a))
        val b = rest.indexOf("</b>", a)
        withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.Bold)) { append(rest.substring(a + 3, b)) }
        rest = rest.substring(b + 4)
    }
}

@Composable
private fun ColumnScope.TextSheet(game: Game) {
    val level = game.level
    val context = LocalContext.current
    var text by remember { mutableStateOf(com.schwii.divvyrune.engine.encodeShare(game.board.tiles, game.board.lib)) }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf<String?>(null) }
    fun copy(which: String, s: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Divvyrune build", s))
        copied = which
    }
    Title("Build as text")
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Page, RoundedCornerShape(8.dp)).border(1.dp, Line, RoundedCornerShape(8.dp))
            .horizontalScroll(rememberScrollState()),
    ) {
        BasicTextField(
            text, { text = it; error = null; copied = null },
            Modifier.widthIn(min = maxWidth).heightIn(min = 144.dp).padding(10.dp),
            textStyle = Body.copy(fontSize = 16.sp, lineHeight = 1.5.em),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            cursorBrush = SolidColor(Ink),
        )
    }
    error?.let { Text(it, style = Body, color = Bad, fontSize = 14.sp) }
    Buttons {
        SheetButton(if (copied == "grid") "Copied" else "Copy") { copy("grid", text) }
        SheetButton(if (copied == "line") "Copied" else "Copy as one line") {
            val d = decodeGrid(text)
            copy("line", d.tiles?.let { com.schwii.divvyrune.engine.encodeShareLine(it, game.board.lib.plus(d.machines.mapValues { (_, c) -> com.schwii.divvyrune.engine.MachineDef(c) })) } ?: text.trim().lines().joinToString("/") { it.trim().split(Regex("\\s+")).joinToString(",") })
        }
    }
    Buttons { SheetButton("Build from text", go = true) { error = game.buildFromText(text) } }
    Text(
        legend(
            "<b>I</b> input, <b>S</b> splitter, <b>C</b> converger, then a side: <b>T R B L</b>; " +
                "<b>I</b>…<b>2</b> and <b>I</b>…<b>3</b> are inputs 2 and 3. " +
                "I and C name the side they output to; S the side its input comes from. " +
                "S and C end in a digit for their other sides, clockwise from that one, as binary with 1 open: " +
                "<b>ST3</b> takes in at the top and sends right and down, its left side closed; <b>ST7</b> has every side open. " +
                "A belt is two sides, fed from then feeding (<b>RT</b>: from the right, up). <b>X</b> is a bridge. <b>..</b> is empty. " +
                "Marbles leave wherever a piece points out of the build. " +
                "One-line codes put commas between cells and <b>/</b> between rows (<b>..,IB/CL,ST</b>); either form builds. " +
                "Building from text replaces this level's build; Undo brings it back. " +
                "This level holds ${level.inputs.size} input${if (level.inputs.size > 1) "s" else ""}; splitters, convergers, belts and bridges are unlimited.",
        ),
        style = Body, color = Dim, fontSize = 12.sp, lineHeight = 1.6.em,
    )
    Buttons { SheetButton("Close") { game.closeSheet() } }
}
