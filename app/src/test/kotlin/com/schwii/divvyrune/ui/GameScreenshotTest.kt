package com.schwii.divvyrune.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.schwii.divvyrune.game.Baselines
import com.schwii.divvyrune.game.Game
import com.schwii.divvyrune.game.MemoryStore
import com.schwii.divvyrune.game.LevelDef
import com.schwii.divvyrune.game.Saves
import com.schwii.divvyrune.board.Editor
import com.schwii.divvyrune.board.TrayItem
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.levelNamed
import com.schwii.divvyrune.engine.LEVELS
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Whole-screen captures (board, overlays, tray, toolbar) saved to app/src/test/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class GameScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun save(name: String) {
        compose.waitForIdle()
        // draw the window's own view: Robolectric renders it with Android's real graphics
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bmp)) }
        File("src/test/screenshots").mkdirs()
        File("src/test/screenshots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun gameFor(level: Int, grid: String?, z: Float): Game {
        val g = Game(Saves(MemoryStore()), density = 3f)
        g.loadLevel(g.firstLevel + level)
        grid?.let { g.buildFromText(it); g.editor.dismissNotice() }
        g.board.z = z * 3f
        return g
    }

    /** Runs the live simulation for about [ticks] ticks at top speed, as the frame clock would. */
    private fun Game.run(ticks: Int) { board.speed = 16f; repeat(ticks / 9) { board.advance(100f) } }

    private fun Editor.tapCell(c: Cell) { down(board.screenX(c.x), board.screenY(c.y)); up(board.screenX(c.x), board.screenY(c.y)) }

    @Test fun startCell() {
        // an empty board: the dashed start cell, with the input dropped above it facing down into it
        val g = gameFor(0, null, 64f)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.board.refit(); g.editor.chipDrop(TrayItem(Kind.SRC), g.board.screenX(0), g.board.screenY(-3)) }
        save("screen-start-cell")
    }

    @Test fun lessons() {
        // each lesson: its demo's first screen (the move shown, faint, with the finger), its finished demo, and its puzzle
        val g = Game(Saves(MemoryStore()), density = 3f)
        compose.setContent { GameScreen(g, animate = false) }
        for ((i, l) in com.schwii.divvyrune.engine.LESSONS.withIndex()) {
            val n = "%02d".format(i + 1)
            compose.runOnIdle { g.loadLevel(i); g.board.refit() }
            save("lesson-$n-demo")
            compose.runOnIdle { g.showDemo(l.screens - 1); g.board.runToLock(); g.board.refit() }
            save("lesson-$n-done")
            compose.runOnIdle { g.startPuzzle(); g.run(200); g.board.refit() }
            save("lesson-$n-puzzle")
        }
        try {
            compose.runOnIdle { g.wire = true; g.loadLevel(1); g.board.refit() }
            save("lesson-02-demo-wire")
        } finally { com.schwii.divvyrune.wood.Look.wire = false }
    }

    @Test fun machines() {
        // level 1 solved, then the builder set to the same rates with the machine placed and the picker open
        val q = "IR SL6 LR CR3\n.. ST3 LR LT\n.. TB .. .."
        val g = Game(Saves(MemoryStore()), density = 3f).apply {
            loadLevel(firstLevel); buildFromText(q); board.runToLock(); stats(); closeSheet()
            openBuilder(); updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
            val h = com.schwii.divvyrune.engine.machineOf(com.schwii.divvyrune.engine.decodeGrid(q).tiles!!).first
            pickMachine(h); buildFromText(".. IB ..\n.. TB ..\n.. #$h.1 .."); editor.dismissNotice(); board.z = 150f * 3
        }
        g.run(300)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.board.refit() }
        save("screen-machine")
        compose.runOnIdle { g.showMachines() }
        save("screen-machines-picker")
    }

    @Test fun wireframe() {
        try {
            val g = gameFor(LEVELS.indexOf(levelNamed("Swap")), "IB2 .. .. .. .. .. .. ..\nX BL .. RB RL RL BL ..\nTB CT3 RL ST5 CR3 LR X LR\nTB RT RL SB5 LT .. BT ..\nTR LR LR LT .. .. BT ..\n.. .. .. .. .. .. IT ..", 60f)
            g.wire = true
            g.run(600)
            compose.setContent { GameScreen(g, animate = false) }
            save("screen-wire")
            compose.runOnIdle { g.showSettings() }
            save("screen-settings")
        } finally { com.schwii.divvyrune.wood.Look.wire = false }
    }

    @Test fun soundLab() {
        // Ninths' reference build playing; the sound lab unlocked from Settings and open over the board
        val g = gameFor(LEVELS.indexOf(levelNamed("Ninths")), ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. ..", 60f)
        g.run(200)
        repeat(7) { g.tapVersion() }
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.showSettings() }
        save("screen-settings-lab")
        compose.runOnIdle { g.showSoundLab() }
        save("screen-sound-lab")
        // Randomize, Paste and the saved tunings
        compose.runOnIdle { g.saveTuning("Bright bells"); g.saveTuning("Slow rain") }
        compose.onNodeWithText("Slow rain", useUnmergedTree = true).performScrollTo()
        save("screen-sound-lab-saved")
        // the Harmony tab's knobs; further down the Sounds tab, the machines' and piles' sounds
        compose.onNodeWithText("Harmony", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Shortest chord", useUnmergedTree = true).performScrollTo()
        save("screen-sound-lab-knobs")
        compose.onNodeWithText("Sounds", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Machine enter", useUnmergedTree = true).performScrollTo()
        save("screen-sound-lab-sounds")
    }

    @Test fun runes() {
        // Ninths' reference build playing, two of its runes held
        val g = gameFor(LEVELS.indexOf(levelNamed("Ninths")), ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. ..", 60f)
        g.run(400)
        g.score.toggle("filter"); g.score.toggle(g.score.tides.last().key)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.showRunes() }
        save("screen-runes")
    }

    @Test fun flashes() {
        // Ninths playing at ×1: what just sounded flashes, pieces and marbles
        val g = gameFor(LEVELS.indexOf(levelNamed("Ninths")), ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. ..", 90f)
        g.board.speed = 1f
        repeat(240) { g.board.advance(100f) }
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.board.refit() }
        save("screen-flashes")
    }

    @Test fun machineWire() {
        try {
            val q = "IR SL6 LR CR3\n.. ST3 LR LT\n.. TB .. .."
            val g = Game(Saves(MemoryStore()), density = 3f).apply {
                loadLevel(firstLevel); buildFromText(q); board.runToLock(); stats(); closeSheet()
                openBuilder(); updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
                val h = com.schwii.divvyrune.engine.machineOf(com.schwii.divvyrune.engine.decodeGrid(q).tiles!!).first
                pickMachine(h); buildFromText(".. IB ..\n.. TB ..\n.. #$h.1 .."); editor.dismissNotice(); board.z = 150f * 3
                wire = true
            }
            g.run(300)
            compose.setContent { GameScreen(g, animate = false) }
            compose.runOnIdle { g.board.refit() }
            save("screen-machine-wire")
        } finally { com.schwii.divvyrune.wood.Look.wire = false }
    }

    @Test fun selectedPiece() {
        val g = gameFor(LEVELS.lastIndex, ".. .. .. .. IB ..\n.. BR CB5 RL TL ..\nRB SR6 ST7 SL6 LB ..\nTB .. CB6 TL TB ..\nTR CB5 CL3 SR3 TL ..\n.. CB6 RL ST7 LR LR\n.. CB6 RL TL .. ..", 56f)
        val e = g.editor
        compose.setContent { GameScreen(g, animate = false) }   // a still board, so the screen goes idle
        compose.runOnIdle { g.editor.tapCell(Cell(2, 2)) }
        save("screen-selected")
    }

    @Test fun selectedBlock() {
        // a block's panel: its own sound and note
        val g = gameFor(0, "IR LR SL6\n.. K:CONGA+3 ..", 64f)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.editor.tapCell(Cell(1, 1)) }
        save("screen-selected-block")
    }

    @Test fun selectAndMove() {
        val g = gameFor(LEVELS.indexOf(levelNamed("Eighths")), ".. BT .. ..\n.. RT CL6 BL\n.. .. SB6 SL5\nIR LR SL3 CB3\n.. .. RB TL\n.. .. TB ..", 64f)
        val e = g.editor
        compose.setContent { GameScreen(g, animate = false) }   // a still board, so the screen goes idle
        compose.runOnIdle {
            e.switchSelectMode(true)
            listOf(Cell(2, 2), Cell(2, 3), Cell(3, 3)).forEach { e.tapCell(it) }
            e.down(e.board.screenX(2), e.board.screenY(3))
            e.drag(e.board.screenX(2), e.board.screenY(5))
        }
        save("screen-select-move")
    }

    @Test fun groupSelected() {
        val g = gameFor(LEVELS.indexOf(levelNamed("Eighths")), ".. BT .. ..\n.. RT CL6 BL\n.. .. SB6 SL5\nIR LR SL3 CB3\n.. .. RB TL\n.. .. TB ..", 64f)
        val e = g.editor
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { e.switchSelectMode(true); listOf(Cell(2, 2), Cell(2, 3), Cell(3, 3)).forEach { e.tapCell(it) } }
        save("screen-group-selected")
    }

    @Test fun trayDragAndReadout() {
        val g = gameFor(0, "IR LR SL6", 64f)
        val e = g.editor
        compose.setContent { GameScreen(g, animate = false) }   // a still board, so the screen goes idle
        compose.runOnIdle {
            e.tapCell(Cell(2, 0))
            e.chipHover(TrayItem(Kind.BRIDGE), e.board.screenX(1), e.board.screenY(0))
        }
        save("screen-tray-drag")
    }

    @Test fun readouts() {
        val g = gameFor(LEVELS.indexOf(levelNamed("Eighths")), ".. BT .. ..\n.. RT CL6 BL\n.. .. SB6 SL5\nIR LR SL3 CB3\n.. .. RB TL\n.. .. TB ..", 64f)
        g.run(900)
        compose.setContent { GameScreen(g, animate = false) }
        save("screen-readouts")
    }

    @Test fun solvedResult() {
        // the solver's baselines, as the app ships them
        val base = Baselines.load(compose.activity)
        val g = Game(Saves(MemoryStore()), density = 3f, baselines = base).apply { loadLevel(firstLevel); buildFromText(".. .. IB ..\nRL BL TB ..\n.. CT3 ST6 ..\n.. RT ST6 ..\n.. .. TR LR"); editor.dismissNotice(); board.z = 64f * 3 }
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.board.runToLock(); g.stats() }
        save("screen-result-solved")
        compose.runOnIdle { g.closeSheet(); g.board.playing = false; repeat(13) { g.board.step() } }
        save("screen-paused-step")
    }

    @Test fun notYetResult() {
        val g = gameFor(1, "IR LR SL5", 64f)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.board.runToLock(); g.stats() }
        save("screen-result-not-yet")
    }

    @Test fun counting() {
        // the loop heard, half of the next one counted: each way out's tag and readout shows its count so far
        val g = gameFor(LEVELS.indexOf(levelNamed("Eighths")), ".. BT .. ..\n.. RT CL6 BL\n.. .. SB6 SL5\nIR LR SL3 CB3\n.. .. RB TL\n.. .. TB ..", 64f)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle {
            val b = g.board
            while (b.cycles.cycle == null) b.step()
            repeat(b.cycles.cycle!!.length / 2 + 1) { b.step() }
            b.playing = false
            repeat(6) { b.advance(0f) }   // the readouts follow the frame clock
        }
        save("screen-counting")
    }

    @Test fun levelsSheet() {
        val store = MemoryStore()
        Game(Saves(store)).apply {
            loadLevel(firstLevel); buildFromText(".. .. IB ..\nRL BL TB ..\n.. CT3 ST6 ..\n.. RT ST6 ..\n.. .. TR LR"); board.runToLock(); stats()
            loadLevel(firstLevel + LEVELS.indexOf(levelNamed("Sixth"))); buildFromText("IR LR SL5"); board.runToLock(); stats()
            loadLevel(firstLevel + LEVELS.indexOf(levelNamed("Eighths"))); buildFromText(".. BT .. ..\n.. RT CL6 BL\n.. .. SB6 SL5\nIR LR SL3 CB3\n.. .. RB TL\n.. .. TB ..")
        }
        val g = Game(Saves(store), density = 3f, home = true)
        compose.setContent { App(g, animate = false) }
        save("screen-home")
        compose.runOnIdle { g.openList(com.schwii.divvyrune.game.Section.PLAY) }
        save("screen-levels")
        compose.runOnIdle { g.openList(com.schwii.divvyrune.game.Section.TUTORIAL) }
        save("screen-tutorial")
        compose.runOnIdle { g.loadLevel(g.firstLevel + 1); g.startPuzzle(); g.showLevels() }
        save("screen-level-sheet")
    }

    @Test fun textSheet() {
        val g = gameFor(LEVELS.lastIndex, ".. .. .. .. IB ..\n.. BR CB5 RL TL ..\nRB SR6 ST7 SL6 LB ..\nTB .. CB6 TL TB ..\nTR CB5 CL3 SR3 TL ..\n.. CB6 RL ST7 LR LR\n.. CB6 RL TL .. ..", 56f)
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.showText() }
        save("screen-text")
    }

    @Test fun builderAndCustomLevels() {
        val store = MemoryStore()
        Game(Saves(store)).apply {
            openBuilder(); updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8"))); buildFromText(".. .. IB ..\nRL BL TB ..\n.. CT3 ST6 ..\n.. RT ST6 ..\n.. .. TR LR"); board.runToLock(); stats(); saveCustom()
        }
        val g = Game(Saves(store), density = 3f).apply { board.z = 64f * 3 }
        compose.setContent { App(g, animate = false) }
        compose.runOnIdle { g.updateDraft(LevelDef(listOf("1/3", "1/4"), listOf("1/5", "2/5"), no3 = true)); g.showBuilder() }
        save("screen-builder")
        compose.runOnIdle { g.openList(com.schwii.divvyrune.game.Section.CREATE) }
        save("screen-custom-levels")
    }

    @Test fun pileWhilePaused() {
        // a loop into the converger at the input: the input's marbles and the loop's meet there and travel on as piles
        val g = gameFor(LEVELS.indexOf(levelNamed("Full belt")), "IR CR SL6 SL6\n.. RT TL ..", 64f)
        g.run(240)
        g.board.playing = false
        compose.setContent { GameScreen(g, animate = false) }
        compose.runOnIdle { g.board.stepOnce(); repeat(30) { g.board.advance(16f) } }
        compose.runOnIdle { g.editor.tapCell(Cell(1, 0)) }
        save("screen-pile")
    }

    @Test fun twoInputs() {
        val g = gameFor(LEVELS.indexOf(levelNamed("Swap")), "IB2 .. .. .. .. .. .. ..\nX BL .. RB RL RL BL ..\nTB CT3 RL ST5 CR3 LR X LR\nTB RT RL SB5 LT .. BT ..\nTR LR LR LT .. .. BT ..\n.. .. .. .. .. .. IT ..", 40f)
        g.run(600)
        compose.setContent { GameScreen(g, animate = false) }
        save("screen-two-inputs")
    }
}
