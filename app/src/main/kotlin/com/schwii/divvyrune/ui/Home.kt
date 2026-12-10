package com.schwii.divvyrune.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schwii.divvyrune.board.Board
import com.schwii.divvyrune.board.BoardState
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.game.Game
import com.schwii.divvyrune.game.Screen
import com.schwii.divvyrune.game.Section
import com.schwii.divvyrune.wood.Fonts

/** The logo build: the input joins a loop, crosses the bridge and splits, one branch winding back into the join. */
const val LOGO = "..,IB,../..,CB7,BL/BR,X,SL5/SR6,ST6,TR"

/** The whole app: the home page, a list, or a level, as the game says. */
@Composable
fun App(game: Game, animate: Boolean = true) {
    when (val s = game.screen) {
        Screen.Home -> HomeScreen(game, animate)
        is Screen.List -> ListScreen(game, s.section)
        Screen.Level -> GameScreen(game, animate = animate)
    }
}

/** The home page: the logo build running, the name, then Tutorial, Play, Create and Settings. */
@Composable
fun HomeScreen(game: Game, animate: Boolean = true) {
    Fonts.load(LocalContext.current)
    val density = LocalDensity.current.density
    val logo = remember(density) {
        BoardState(Level("logo", listOf(Frac(1, 2)), listOf(null, null, null)), decodeGrid(LOGO).tiles!!, density)
    }
    CompositionLocalProvider(LocalTextStyle provides Body) {
        Box(Modifier.fillMaxSize().background(Page)) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) { Board(logo, Modifier.fillMaxSize(), animate = animate) }
                Text("Divvyrune", style = Body, color = Ink, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp,
                    modifier = Modifier.padding(vertical = 16.dp))
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HomeButton("Tutorial", "Learn the pieces, one lesson at a time", go = game.best(game.levelsIn(Section.TUTORIAL).last()) == null) {
                        game.openList(Section.TUTORIAL)
                    }
                    HomeButton("Play", "The puzzles") { game.openList(Section.PLAY) }
                    HomeButton("Create", "Your own levels, and the builder") { game.openList(Section.CREATE) }
                    HomeButton("Settings", null) { game.showSettings() }
                }
            }
            SheetHost(game)
        }
    }
}

@Composable
private fun HomeButton(label: String, note: String?, go: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(if (go) Out else Raise, RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = label },
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = Body, color = if (go) On else Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (note != null) Text(note, style = Body, color = if (go) On else Dim, fontSize = 13.sp)
    }
}

/**
 * One of the home page's lists, full screen under a bar with Back and its name: its levels as cards (solved ones
 * outlined green with the solving build and best scores, started ones with the build so far, unstarted ones a
 * question mark); Create's ends with the builder's card.
 */
@Composable
fun ListScreen(game: Game, section: Section) {
    BackHandler { game.back() }
    CompositionLocalProvider(LocalTextStyle provides Body) {
        Box(Modifier.fillMaxSize().background(Page)) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Panel)
                        .drawBehind { drawLine(Line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx()) }
                        .statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BackButton { game.back() }
                    Text(section.title, style = Body, color = Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (section == Section.CREATE && game.levelsIn(section).size == 1)
                        Text("Design a level in the builder, solve it, and save it: it joins this list.", style = Body, color = Dim, fontSize = 14.sp)
                    CardGrid(game.levelsIn(section)) { i, m ->
                        if (i == game.builderIndex) NewLevelCard(game, m.current(game.inBuilder))
                        else LevelCard(game, i, m.current(i == game.levelIndex))
                    }
                }
            }
            SheetHost(game)
        }
    }
}
