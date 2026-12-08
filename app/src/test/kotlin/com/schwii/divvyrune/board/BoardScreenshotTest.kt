package com.schwii.divvyrune.board

import android.graphics.Bitmap
import android.graphics.Canvas
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.Level
import com.schwii.divvyrune.engine.Tile
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.tilesOf
import com.schwii.divvyrune.sound.Role
import com.schwii.divvyrune.sound.Visual
import org.junit.Assert.assertTrue
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Renders boards to PNGs (app/src/test/screenshots) with the same code the app draws with. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BoardScreenshotTest {
    private val density = 2.625f
    private val w = 1080
    private val h = 1400

    private fun render(state: BoardState, ticks: Int, name: String, still: Boolean = true): Bitmap {
        state.fit(w.toFloat(), h.toFloat())
        repeat(ticks) { state.step() }
        state.advance(0f)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        BoardRenderer(state, reduceMotion = still).draw(Canvas(bmp), w, h)
        File("src/test/screenshots").mkdirs()
        File("src/test/screenshots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }

    @Test fun whiteboard130() {
        val tiles = decodeGrid(".. .. .. .. IB ..\n.. BR CB5 RL TL ..\nRB SR6 ST7 SL6 LB ..\nTB .. CB6 TL TB ..\nTR CB5 CL3 SR3 TL ..\n.. CB6 RL ST7 LR LR\n.. CB6 RL TL .. ..").tiles!!
        val state = BoardState(LEVELS.last(), tiles, density).apply { z = 64 * density }
        val bmp = render(state, 401, "board-1-30")
        // the build is in the middle of the frame and isn't blank: some pixels differ from the table
        val corner = bmp.getPixel(5, 5)
        assertTrue((0 until 50).any { bmp.getPixel(w / 2 - 200 + it * 8, h / 2) != corner })
    }

    @Test fun everyBlock() {
        // input 2's splitter sends right into a converger and down across input 1's line on a bridge; the converger
        // joins input 1 and leaves on the right (A); the bridge's lane leaves at the bottom (B); a stray converger
        // is outlined in red
        val tiles = decodeGrid(".. IB2 ..\n.. ST3 CB\nIR X CR\n.. TB CL").tiles!!
        val level = Level("blocks", listOf(Frac(1, 2), Frac(1, 4)), listOf(Frac(5, 8), Frac(1, 8)))
        render(BoardState(level, tiles, density).apply { z = 72 * density }, 7, "board-every-block")
    }

    @Test fun splitterMechanisms() {
        // a 3-way splitter (slim flipper) feeding a 2-way one (T-shaped flip-flop)
        val code = ".. .. IB ..\nSR3 RL ST7 LR\nCB6 RL TL .."
        val level = Level("mech", 2, listOf(null, null, null))
        render(BoardState(level, decodeGrid(code).tiles!!, density).apply { z = 110 * density }, 9, "board-splitters")
        render(BoardState(level, decodeGrid(code).tiles!!, density).apply { z = 110 * density }, 10, "board-splitters-next")
    }

    @Test fun warble() {
        // the flange at its strongest: the board ripples, the marbles ride it, the screen's edges stay put
        val code = ".. .. IB ..\nSR3 RL ST7 LR\nCB6 RL TL .."
        val level = Level("mech", 2, listOf(null, null, null))
        fun state() = BoardState(level, decodeGrid(code).tiles!!, density).apply { z = 110 * density }
        val calm = render(state(), 9, "board-warble-calm", still = false)
        val s = state().apply { playing = false; warbleTo(1f, 0.15f); repeat(100) { advance(100f) } }   // the same marbles, only rippled
        assertTrue(s.warble > 0.99f)
        val wavy = render(s, 9, "board-warble", still = false)
        assertTrue((0 until 200).any { wavy.getPixel(w / 2 - 300 + it * 3, h / 2) != calm.getPixel(w / 2 - 300 + it * 3, h / 2) })
        assertTrue(wavy.getPixel(0, 0) == calm.getPixel(0, 0))
    }

    @Test fun warbleWire() {
        // the wireframe look rippled, zoomed out as in play: every line stays joined to the next
        com.schwii.divvyrune.wood.Look.wire = true
        try {
            val tiles = decodeGrid(".. .. .. .. IB ..\n.. BR CB5 RL TL ..\nRB SR6 ST7 SL6 LB ..\nTB .. CB6 TL TB ..\nTR CB5 CL3 SR3 TL ..\n.. CB6 RL ST7 LR LR\n.. CB6 RL TL .. ..").tiles!!
            val s = BoardState(LEVELS.last(), tiles, density).apply { z = 40 * density; playing = false; warbleTo(1f, 0.15f); repeat(100) { advance(100f) } }
            render(s, 40, "board-warble-wire", still = false)
        } finally { com.schwii.divvyrune.wood.Look.wire = false }
    }

    @Test fun pileExperiments() {
        // the sound lab's experiments on Seventeenth's loops: piles strung out, piles as one warm
        // drop, and marbles at their own speeds (slower after splitters, faster after convergers) mid-tick
        val code = ".. .. .. .. .. .. IB ..\n.. BR LR LR LR LB TB ..\n.. BT RB RL BL TB TB ..\n.. CT3 CL3 BL BT TB TB ..\nBR CT5 SB5 SL7 LT CR5 X LB\nRT RL SR7 CL5 RB SR7 TL TB\n.. RB ST6 RT X TL .. TB\n.. TB TR LR CR6 LR LR CR6\n.. TB .. .. .. .. .. .."
        val level = com.schwii.divvyrune.engine.levelNamed("Seventeenth")
        // each shot from a plain board, so it shows its own experiment whatever the game's defaults are
        val plain = com.schwii.divvyrune.sound.Recipe(pileBall = false, speedSplit = com.schwii.divvyrune.sound.Speed.OFF, speedJoin = com.schwii.divvyrune.sound.Speed.OFF, trailBy = com.schwii.divvyrune.sound.Attr.FIXED, trailLong = 0f, colourBy = com.schwii.divvyrune.sound.Attr.FIXED)
        fun state(r: com.schwii.divvyrune.sound.Recipe) = BoardState(level, decodeGrid(code).tiles!!, density).apply { z = 60 * density; recipe = r }
        render(state(plain), 300, "board-piles-strung")
        render(state(plain.copy(pileBall = true, pileTint = true)), 300, "board-piles-ball")
        val speeds = plain.copy(speedSplit = com.schwii.divvyrune.sound.Speed.SLOW, speedJoin = com.schwii.divvyrune.sound.Speed.FAST)
        val sped = state(speeds)
        assertTrue(sped.speeding)
        sped.fit(w.toFloat(), h.toFloat())
        repeat(300) { sped.step() }
        sped.playing = false
        repeat(3) { sped.advance(0f) }
        // halfway through the next tick
        sped.stepOnce(); sped.advance(BoardState.STEP_MS / 2)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        BoardRenderer(sped, reduceMotion = true).draw(Canvas(bmp), w, h)
        File("src/test/screenshots/board-speeds.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        render(state(speeds.copy(pileBall = true, pileTint = true)), 300, "board-speeds-drops")
        // trails and colours instead of the highlight: marbles coloured by pitch, trails longer the faster they go
        val bound = state(speeds.copy(splitterHighlight = false, colourBy = com.schwii.divvyrune.sound.Attr.PATH,
            trailBy = com.schwii.divvyrune.sound.Attr.SPEED, trailShort = 0.6f, trailLong = 2.5f, pileBall = true))
        bound.fit(w.toFloat(), h.toFloat())
        repeat(300) { bound.step() }
        bound.playing = false
        val trailed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val r = BoardRenderer(bound, reduceMotion = true)
        bound.stepOnce()
        repeat(12) { bound.advance(BoardState.STEP_MS / 12); r.draw(Canvas(trailed), w, h) }   // a tick, frame by frame, so the trails build
        bound.stepOnce()
        repeat(12) { bound.advance(BoardState.STEP_MS / 12); r.draw(Canvas(trailed), w, h) }
        File("src/test/screenshots/board-trails.png").outputStream().use { trailed.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun bursts() {
        // Ninths playing, each sound showing a different burst: inputs glow, splitters spark, convergers splatter,
        // ways out shatter into glass with a shockwave; frame by frame, as the bursts fly
        val code = ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. .."
        val level = com.schwii.divvyrune.engine.levelNamed("Ninths")
        val base = com.schwii.divvyrune.sound.Recipe.PARTS
        val recipe = com.schwii.divvyrune.sound.Recipe(buildUp = false, parts = base +
            (Role.APPEAR to base.getValue(Role.APPEAR).copy(shows = listOf(Visual.GLOW))) +
            (Role.SPLIT to base.getValue(Role.SPLIT).copy(shows = listOf(Visual.SPARKS))) +
            (Role.JOIN to base.getValue(Role.JOIN).copy(shows = listOf(Visual.SPLATTER))) +
            (Role.VANISH to base.getValue(Role.VANISH).copy(shows = listOf(Visual.SHARDS, Visual.RING))))
        for ((name, colour) in listOf("board-bursts" to com.schwii.divvyrune.sound.FlashColour.SOUND, "board-bursts-white" to com.schwii.divvyrune.sound.FlashColour.WHITE)) {
            val s = BoardState(level, decodeGrid(code).tiles!!, density).apply { this.recipe = recipe.copy(flashColour = colour) }
            val score = com.schwii.divvyrune.sound.Score(kotlin.random.Random(1)).also { it.recipe = s.recipe }
            s.onLiveTick = {
                score.tick(s.sim, s.graph, s.level, s.cycles.cycle, 5, 17, { true }, false, 1f / s.ticksPerSecond)
                s.flash(score.flashes)
            }
            s.fit(w.toFloat(), h.toFloat())
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val best = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val r = BoardRenderer(s)
            var most = 0
            // the busiest frame of a few seconds' play
            repeat(400) { s.advance(16f); r.draw(Canvas(bmp), w, h); if (it > 100 && r.effects.count > most) { most = r.effects.count; Canvas(best).drawBitmap(bmp, 0f, 0f, null) } }
            assertTrue(s.bursts.size < 40)
            assertTrue("bursts fly: $most", most >= 4)
            File("src/test/screenshots/$name.png").outputStream().use { best.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun litPath() {
        // Ninths playing with the default sound: each marble leaving lights the whole way it came, in its colour, fading
        val code = ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. .."
        val level = com.schwii.divvyrune.engine.levelNamed("Ninths")
        for ((name, wire) in listOf("board-lit-path" to false, "board-lit-path-wire" to true)) {
            com.schwii.divvyrune.wood.Look.wire = wire
            try {
                val s = BoardState(level, decodeGrid(code).tiles!!, density).apply { recipe = com.schwii.divvyrune.sound.Recipe(buildUp = false) }
                val score = com.schwii.divvyrune.sound.Score(kotlin.random.Random(1)).also { it.recipe = s.recipe }
                s.onLiveTick = {
                    score.tick(s.sim, s.graph, s.level, s.cycles.cycle, 5, 17, { true }, false, 1f / s.ticksPerSecond)
                    s.flash(score.flashes)
                }
                s.fit(w.toFloat(), h.toFloat())
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val r = BoardRenderer(s)
                var lit = false
                repeat(300) { s.advance(16f); r.draw(Canvas(bmp), w, h); if (it > 100 && r.litPaths > 0) lit = true }
                // a frame just after a marble leaves
                var k = 0
                while (k++ < 200) { s.advance(16f); r.draw(Canvas(bmp), w, h); if (r.litPaths > 0 && s.glows.isEmpty()) break }
                assertTrue("paths light", lit && r.litPaths > 0)
                assertTrue(s.glows.size < 40)
                File("src/test/screenshots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally { com.schwii.divvyrune.wood.Look.wire = false }
        }
    }

    @Test fun checkKeepsOneCellATick() {
        // with marble speeds on, Check still runs the puzzle's own rule, and live play goes back to the speeds after
        val code = ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. .."
        val s = BoardState(com.schwii.divvyrune.engine.levelNamed("Ninths"), decodeGrid(code).tiles!!, density)
        s.recipe = com.schwii.divvyrune.sound.Recipe(speedSplit = com.schwii.divvyrune.sound.Speed.SLOW)
        assertTrue(s.speeding)
        var verdictSim: com.schwii.divvyrune.engine.Sim? = null
        s.onCheckDone = { _, _ -> verdictSim = s.sim }
        s.startCheck()
        assertTrue(!s.speeding)
        s.finishCheck()
        assertTrue(verdictSim?.speeds == null)
        assertTrue(s.speeding)
    }
}
