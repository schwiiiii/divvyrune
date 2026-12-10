package com.schwii.divvyrune.game

import com.schwii.divvyrune.board.TrayItem
import com.schwii.divvyrune.engine.Kind
import com.schwii.divvyrune.engine.Cell
import com.schwii.divvyrune.engine.Frac
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.RANDOM_TARGETS
import com.schwii.divvyrune.engine.levelNamed
import com.schwii.divvyrune.engine.encodeGrid
import com.schwii.divvyrune.engine.decodeGrid
import com.schwii.divvyrune.engine.metricsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Levels, Check, saves and Build as text, driven without a screen. */
class GameTest {
    /** Level 1 (Quarter back: a half-belt input into 1/8 and 3/8), solved. */
    private val quarter = ".. .. IB ..\nRL BL TB ..\n.. CT3 ST6 ..\n.. RT ST6 ..\n.. .. TR LR"
    /** Level 1 again, its ports lined up across its middle (in left, out right on the same row, out below): a machine. */
    private val straight = "IR SL6 LR CR3\n.. ST3 LR LT\n.. TB .. .."
    /** An even split: a belt into a splitter sending up and down. */
    private val halves = "IR LR SL5"

    /** Where level 01 sits, after the lessons. */
    private val L = com.schwii.divvyrune.engine.LESSONS.size

    /** A game on level 01 (a new player starts at the first lesson). */
    private fun play(store: MemoryStore = MemoryStore()) = Game(Saves(store)).also { it.loadLevel(it.firstLevel) }

    /** The loop the board's build will settle into, found on a copy of its run. */
    private fun loopOf(b: com.schwii.divvyrune.board.BoardState): com.schwii.divvyrune.engine.Cycle {
        val s = b.sim.copy(); val f = com.schwii.divvyrune.engine.CycleFinder(s); f.observe()
        while (f.cycle == null) { s.step(); f.observe() }
        return f.cycle!!
    }

    /** Plays the build until its shares lock, then opens the stats. */
    private fun check(g: Game): Sheet.Result {
        g.board.runToLock()
        g.stats()
        return g.sheet as Sheet.Result
    }

    @Test fun `a way out's count goes up the moment its marbles cross out, by as many as cross together`() {
        val g = play()
        assertNull(g.buildFromText(quarter))
        val b = g.board
        b.playing = true
        val exits = b.graph.exits
        fun tag(e: Int) = b.exitTag(e)?.first?.takeIf { '/' in it && b.lock == null }
        fun count(e: Int) = tag(e)?.substringBefore('/')?.toInt()
        var firstTick = -1   // the tick the count began on: it shows 0/0, its marbles not counted
        var prev = exits.associateWith { count(it) }
        var prevTick = b.sim.tick
        var prevAlpha = b.alpha
        var prevCross = b.sim.crossings.toList()
        var rose = 0
        while (b.lock == null) {
            b.advance(3f)
            for (e in exits) {
                val was = prev[e] ?: continue
                val now = count(e) ?: continue
                if (now == was) continue
                // only marbles crossing into this way out since the last frame, by the board's clock, count
                // (a frame that runs into the next tick also sees the rest of the last one's)
                val from = if (b.sim.tick == prevTick) prevAlpha else 0f
                val crossed = b.sim.crossings.count { it.to == e && it.at > from && it.at <= b.alpha } +
                    if (b.sim.tick == prevTick || prevTick == firstTick) 0 else prevCross.count { it.to == e && it.at > prevAlpha }
                assertEquals("tick ${b.sim.tick}", crossed, now - was)
                rose++
            }
            if (firstTick < 0 && exits.any { tag(it) != null }) firstTick = b.sim.tick
            prev = exits.associateWith { count(it) }; prevTick = b.sim.tick; prevAlpha = b.alpha; prevCross = b.sim.crossings.toList()
        }
        assertTrue(rose > 0)
    }

    @Test fun `a solved lock records the best score and offers the next level`() {
        val store = MemoryStore()
        val g = play(store)
        assertNull(g.buildFromText(quarter))
        val r = check(g)
        assertTrue(r.verdict.reasons.toString(), r.verdict.solved)
        assertEquals(listOf("1/4", "3/4"), r.verdict.rows.sortedBy { it.id }.map { it.exact.toString() })
        val m = metricsOf(decodeGrid(quarter).tiles!!)
        assertEquals(Best(m.pieces, m.area), r.best!!.copy(piecesBuild = null, areaBuild = null))
        assertTrue(r.next)
        assertEquals(r.best, Saves(store).best("Quarter back"))

        g.loadLevel(L + 1)
        assertEquals(L + 1, g.levelIndex)
        assertNull(g.sheet)
        assertTrue(g.board.tiles.isEmpty())
    }

    @Test fun `a build as good as the best takes its place, the newest of equals`() {
        val m = com.schwii.divvyrune.engine.Metrics(9, 6, 2, 1, 4, 4)
        val b = Best().with(m, "old").with(m, "new")
        assertEquals("new", b.piecesBuild); assertEquals("new", b.areaBuild)
        val worse = b.with(com.schwii.divvyrune.engine.Metrics(10, 8, 2, 1, 5, 5), "worse")
        assertEquals(b, worse)
    }

    @Test fun `best keeps each metric's best, even from different builds`() {
        val g = play()
        val a = Best(5, 30); val b = Best(9, 12)
        val m = com.schwii.divvyrune.engine.Metrics(7, 7, 0, 0, 2, 10)
        assertEquals(Best(5, 20), a.with(m))
        assertEquals(Best(7, 12), b.with(m))
        assertNotNull(g)
    }

    @Test fun `a build with no input is judged at once without running`() {
        val g = play()
        g.stats()
        val r = g.sheet as Sheet.Result
        assertFalse(r.verdict.solved)
        assertEquals(listOf("Place the input."), r.verdict.reasons)
        assertNull(r.best)
        assertFalse(r.next)
    }

    @Test fun `a wrong split runs and says what each output gets`() {
        val g = play()
        g.buildFromText(halves)
        val r = check(g)
        assertFalse(r.verdict.solved)
        assertEquals("Output A gets 1/2 of the marbles. It needs 1/4.", r.verdict.reasons.first())
        assertEquals(0.5, r.verdict.rows[0].measured, 0.005)
    }

    @Test fun `builds and the current level survive a restart`() {
        val store = MemoryStore()
        play(store).apply { loadLevel(L + 4); buildFromText(halves) }
        val g = Game(Saves(store))
        assertEquals(L + 4, g.levelIndex)
        assertEquals(halves, encodeGrid(g.board.tiles))
        assertFalse(g.editor.canUndo)
    }

    @Test fun `every edit is saved`() {
        val store = MemoryStore()
        val g = play(store)
        g.board.apply { ox = 0f; oy = 0f; z = 10f }
        assertTrue(g.editor.chipDrop(TrayItem(Kind.SRC), -15f, 5f))   // left of the start cell
        assertEquals("IR", Saves(store).data.levels["Quarter back"]?.build)
        g.editor.undo()
        assertEquals("", Saves(store).data.levels["Quarter back"]?.build)
    }

    @Test fun `the shares show nothing while it settles, count the loop after it's heard, then lock`() {
        val g = play()
        g.buildFromText(quarter)
        val b = g.board
        val exits = b.graph.exits
        assertTrue(exits.all { b.exitTag(it) == null })
        g.stats()
        assertNull("before the lock there are no stats", g.sheet)
        assertEquals("Listen: the ways out lock after one loop", g.editor.notice)
        while (b.cycles.cycle == null) { b.step(); if (b.cycles.cycle == null) assertTrue(exits.all { b.exitTag(it) == null }) }
        val c = b.cycles.cycle!!
        assertEquals("the loop is heard as it comes round", c.start + c.length, b.sim.tick)
        assertEquals(listOf("0/0", "0/0"), exits.map { b.exitTag(it)!!.first })
        assertTrue(exits.all { b.exitTag(it)!!.second == com.schwii.divvyrune.wood.ExitTone.COUNT })
        repeat(c.length - 1) { b.step() }
        assertNull(b.lock)
        val counted = exits.map { b.exitTag(it)!!.first }
        b.step()
        val lock = b.lock!!
        assertEquals("it locks one loop later", c.start + 2 * c.length, lock.tick)
        assertTrue(lock.verdict.solved)
        assertTrue(b.exitsRight)
        assertEquals(listOf("1/4", "3/4"), exits.map { b.exitTag(it)!!.first }.sorted())
        assertTrue(exits.all { b.exitTag(it)!!.second == com.schwii.divvyrune.wood.ExitTone.OK })
        assertTrue(counted.toString(), counted.all { it.matches(Regex("\\d+/\\d+")) })
        assertTrue("the solve is kept without opening the stats", g.best(L)!!.pieces > 0)
        val t = b.sim.tick
        b.step()
        assertEquals("recording the solve doesn't restart the run", t + 1, b.sim.tick)
        assertNotNull(b.lock)
        // an edit starts it all again
        g.editor.undo()
        assertNull(b.lock)
    }

    @Test fun `known ahead, the count runs over the first loop`() {
        val g = play()
        g.tune(g.recipe.copy(countAhead = true))
        g.buildFromText(quarter)
        val b = g.board
        val c = loopOf(b)
        b.runToLock()
        assertEquals(c.start + c.length, b.lock!!.tick)
        assertTrue(b.lock!!.verdict.solved)
    }

    @Test fun `a build that doesn't repeat in time locks on the exact solve`() {
        val g = play()
        g.tune(g.recipe.copy(lockWait = 1f))   // about two ticks
        g.buildFromText(quarter)
        g.board.runToLock()
        val lock = g.board.lock!!
        assertTrue(lock.tick < 5)
        assertTrue(lock.verdict.solved)
    }

    @Test fun `the sound hears the ways out right only from the lock`() {
        val g = play()
        g.buildFromText(quarter)
        val b = g.board
        val e = b.graph.exits.first()
        val c = loopOf(b)
        val due = c.start + 2 * c.length
        b.runToLock()
        assertFalse(b.rightAt(e, due - 1))
        assertTrue(b.rightAt(e, due))
    }

    @Test fun `build from text reports bad codes and inputs the level lacks`() {
        val g = play()
        assertEquals("Row 1, cell 2: \"XX\" isn't a cell code.", g.buildFromText("IR XX"))
        assertEquals("This level has 1 input; the text uses 2.", g.buildFromText(".. IB2 ..\nIR X LR\n.. TB .."))
        assertTrue(g.board.tiles.isEmpty())
        assertNull("old codes still build, their outputs left out", g.buildFromText("IR SL FL\n.. OT .."))
        assertEquals("Built from text", g.editor.notice)
        assertEquals("IR SL7", encodeGrid(g.board.tiles))
        g.editor.undo()
        assertTrue(g.board.tiles.isEmpty())
    }

    @Test fun `a Check records the score, and a solve records the solving build`() {
        val store = MemoryStore()
        val g = play(store)
        g.buildFromText(halves); val r = check(g)
        val m = metricsOf(decodeGrid(halves).tiles!!)
        assertEquals(Checked(m.pieces, m.area, solved = false), g.saved(L).checked)
        assertNull(g.saved(L).solution)
        g.buildFromText(quarter); check(g)
        assertEquals(quarter, g.saved(L).solution)
        g.buildFromText(halves); g.editor.dismissNotice()
        assertEquals("the solution stays until another solve", quarter, Saves(store).level("Quarter back").solution)
        assertTrue(Saves(store).level("Quarter back").checked!!.solved)
    }

    @Test fun `a builder design can only be saved once its build locks right`() {
        val store = MemoryStore()
        val g = play(store)
        g.openBuilder()
        assertTrue(g.inBuilder)
        g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        assertNull("nothing to save before a pass", g.saveCustom())
        g.buildFromText(quarter)
        assertFalse("not before the lock", g.canSave)
        val r = check(g)
        assertTrue(r.verdict.reasons.toString(), r.verdict.solved)
        assertTrue(g.canSave)
        val c = g.saveCustom()!!
        assertEquals(LevelDef(listOf("1/2"), listOf("1/8", "3/8")), c.def)
        assertEquals(quarter, c.solution)
        assertEquals("Saved as C1", g.editor.notice)
        assertEquals(L + LEVELS.size + 1, g.levelCount)
        assertTrue("the builder is still open", g.inBuilder)
        assertEquals("C1", g.label(L + LEVELS.size))
        assertNull("the builder's pass went with it", g.saved(g.builderIndex).solution)
        val again = Game(Saves(store))
        again.loadLevel(L + LEVELS.size)
        assertEquals("the new level opens on its solution, solved", decodeGrid(quarter).tiles, again.board.tiles)
        assertEquals(quarter, again.saved(L + LEVELS.size).solution)
        assertTrue(again.best(L + LEVELS.size)!!.pieces > 0)
        assertEquals(listOf(Frac(1, 8), Frac(3, 8)), again.level.out)
    }

    @Test fun `changing the design drops the pass, and designs that can't be levels say why`() {
        val g = play()
        g.openBuilder()
        g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        g.buildFromText(quarter); check(g)
        g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8")))
        assertNull(g.saveCustom())
        assertEquals("The targets add up to 5/8 per tick, more than the inputs send (1/2).", LevelDef(listOf("1/2"), listOf("1/4", "3/8")).problem())
        assertEquals("A single piece meets these targets. Make them harder.", LevelDef(listOf("1/2"), listOf("1/4", "1/4")).problem())
        assertEquals("A single piece meets these targets. Make them harder.", LevelDef(listOf("1/2", "1/4"), listOf("3/4")).problem())
        assertEquals("A build has 4 sides, one per input or output, and one more for what the outputs leave over. This design needs 6.",
            LevelDef(listOf("1/2", "1/2"), listOf("1/8", "1/8", "1/8")).problem())
        assertNull("what the outputs leave over may be more than 1 a tick: it leaves in piles", LevelDef(listOf("1/1", "1/1"), listOf("1/2")).problem())
        assertNull(LevelDef(listOf("1/2", "1/4"), listOf("3/8", "3/8")).problem())
    }

    @Test fun `deleting a custom level removes it and its saves`() {
        val store = MemoryStore()
        val g = play(store)
        g.openBuilder(); g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        g.buildFromText(quarter); check(g); g.saveCustom()
        g.loadLevel(L + LEVELS.size); g.buildFromText("IR")
        g.deleteCustom(L + LEVELS.size)
        assertEquals(L + LEVELS.size, g.levelCount)
        assertEquals(L, g.levelIndex)
        assertTrue(Saves(store).custom.isEmpty())
        assertNull(Saves(store).data.levels["custom-1"])
    }

    @Test fun `surprise me picks a target the builder can always meet`() {
        val g = play()
        g.openBuilder(); g.surpriseMe()
        assertEquals(1, g.draft.out.size)
        assertEquals(listOf(Frac(1, 1)), g.draft.rates)
        assertTrue("the target is a proved one", g.draft.targets.single() in RANDOM_TARGETS)
        assertNull(g.draft.problem())
    }

    @Test fun `a two-input design saves and plays with both inputs in the tray`() {
        val g = play()
        g.openBuilder(); g.updateDraft(LevelDef(listOf("1/2", "1/4"), listOf("3/8", "3/8")))
        assertEquals(2, g.editor.trayItems().count { it.kind == Kind.SRC })
        g.buildFromText(".. .. .. .. IB ..\n.. RB SR3 SR3 TL ..\n.. TB TR CR6 LR LR\n.. TR LR LB .. ..\nRL RL RL CL3 BL ..\n.. .. .. .. IT2 ..")
        assertTrue(check(g).verdict.solved); assertTrue(g.canSave)
        g.updateDraft(LevelDef(listOf("1/2"), listOf("3/8", "3/8")))
        assertEquals("input 2 left the board", 1, g.board.tiles.values.count { it.kind == Kind.SRC })
    }

    @Test fun `the tray holds splitters, convergers, blocks and the inputs, but no bridges, which are drawn`() {
        val g = play()
        assertEquals(listOf(Kind.SPLIT, Kind.MERGE, Kind.BLOCK, Kind.MACHINE, Kind.SRC), g.editor.trayItems().map { it.kind })
    }

    @Test fun `a solve becomes a machine another level can place and solve with`() {
        val store = MemoryStore()
        val g = play(store)
        g.buildFromText(straight); check(g)
        val h = com.schwii.divvyrune.engine.machineOf(decodeGrid(straight).tiles!!).first
        assertEquals(h, g.best(L)!!.piecesBuild)
        assertTrue("not offered on its own level", g.machineChoices().none { it.hash == h })
        // the builder, set to the same rates, may use it
        g.openBuilder(); g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        val ch = g.machineChoices().single()
        assertEquals(h, ch.hash); assertEquals(L, ch.level)
        assertEquals(listOf("fewest pieces", "smallest area"), ch.best)
        g.pickMachine(h)
        assertEquals(TrayItem(Kind.MACHINE, ref = h), g.editor.trayItems().last { it.kind == Kind.MACHINE })
        assertNull(g.buildFromText(".. IB\n.. TB\n.. #$h.1"))   // turned so its input faces up
        val r = check(g)
        assertTrue(r.verdict.reasons.toString(), r.verdict.solved)
        assertEquals("a belt and every piece inside", 1 + metricsOf(decodeGrid(straight).tiles!!).pieces, r.metrics.pieces)
        assertEquals(2, r.metrics.area)
        // the code carries the machine, and reads back in a fresh game
        val code = com.schwii.divvyrune.engine.encodeShare(g.board.tiles, g.board.lib)
        assertTrue(code, code.endsWith("#$h = " + com.schwii.divvyrune.engine.encodeLine(decodeGrid(straight).tiles!!)))
        val fresh = play()
        fresh.openBuilder(); fresh.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        assertNull(fresh.buildFromText(code))
        assertTrue(check(fresh).verdict.solved)
        assertEquals("The text uses machine #abcdef without its build.", fresh.buildFromText("IR LR #abcdef.0"))
    }

    @Test fun `an outdated machine moves to its level's newer build as the level opens`() {
        val store = MemoryStore()
        Saves(store).apply {
            // a worse solve of level 1 first, best at everything; then a better one
            putBuild("Quarter back", decodeGrid("IR SL6 LR LR CR3\n.. ST3 LR LR LT\n.. TB .. .. ..").tiles!!)
            recordCheck("Quarter back", com.schwii.divvyrune.engine.Metrics(11, 7, 2, 1, 5, 4), solved = true)
        }
        val old = Saves(store).best("Quarter back")!!.piecesBuild!!
        Saves(store).apply {
            putBuild("Quarter back", decodeGrid(straight).tiles!!)
            recordCheck("Quarter back", com.schwii.divvyrune.engine.Metrics(9, 6, 2, 1, 4, 4), solved = true)
        }
        val g = play(store)
        g.openBuilder(); g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        assertNull(g.buildFromText(".. IB\n.. TB\n.. #$old.1"))
        assertTrue(g.outdated(old))
        g.openBuilder()
        val now = g.board.tiles.values.single { it.kind == Kind.MACHINE }.ref
        assertTrue(check(g).verdict.solved)
        assertEquals(com.schwii.divvyrune.engine.machineOf(decodeGrid(straight).tiles!!).first, now)
        assertFalse(g.outdated(now!!))
    }

    @Test fun `a saved custom level's solution is a machine, and a better solve updates it where it's used`() {
        val store = MemoryStore()
        val g = play(store)
        val first = "IR SL6 LR LR CR3\n.. ST3 LR LR LT\n.. TB .. .. .."
        g.openBuilder(); g.updateDraft(LevelDef(listOf("1/2"), listOf("1/8", "3/8")))
        g.buildFromText(first); check(g); g.saveCustom()
        val c1 = L + LEVELS.size
        val a = com.schwii.divvyrune.engine.machineOf(decodeGrid(first).tiles!!).first
        assertEquals("the builder's machine now belongs to C1", "custom-1", Saves(store).machine(a)!!.level)
        // used in another level (level 1 has the same rates)
        g.loadLevel(L)
        assertEquals(listOf(a), g.machineChoices().map { it.hash })
        assertNull(g.buildFromText(".. IB\n.. TB\n.. #$a.1"))
        // C1 re-solved with a better build: it's the machine now
        g.loadLevel(c1); assertNull(g.buildFromText(straight)); assertTrue(check(g).verdict.solved)
        val b = com.schwii.divvyrune.engine.machineOf(decodeGrid(straight).tiles!!).first
        g.loadLevel(L)
        assertEquals(listOf(b), g.machineChoices().map { it.hash })
        assertTrue(g.outdated(a))
        assertEquals("opening the level moves the placed machine to the newer build", b, g.board.tiles.values.single { it.kind == Kind.MACHINE }.ref)
        assertTrue(check(g).verdict.solved)
        // the builder re-checking the first build doesn't take C1's machines back
        g.openBuilder(); g.buildFromText(first); check(g)
        assertEquals("custom-1", Saves(store).machine(b)!!.level)
    }

    @Test fun `each lesson opens on its demo, steps through it, and its puzzle is solved by its solution's moves`() {
        val store = MemoryStore()
        val g = Game(Saves(store))
        assertEquals("a new player starts at the first lesson", "T1", g.label(g.levelIndex))
        assertEquals(0, g.demo)
        for ((i, lesson) in com.schwii.divvyrune.engine.LESSONS.withIndex()) {
            g.loadLevel(i)
            assertEquals(lesson, g.lesson)
            assertEquals("a lesson opens on its demo", 0, g.demo)
            val e = g.editor
            assertTrue("the demo can't be changed", e.locked())
            // step through, back once, then on to the puzzle
            for (k in 1 until lesson.screens) { g.demoNext(); assertEquals(k, g.demo); assertEquals(lesson.screen(k), g.board.tiles) }
            g.demoBack(); assertEquals(lesson.screens - 2, g.demo)
            g.demoNext(); g.demoNext()
            assertNull("past the last screen, the puzzle", g.demo)
            assertEquals(lesson.startTiles, g.board.tiles)
            assertFalse(e.locked())
            val b = g.board; b.ox = 0f; b.oy = 0f; b.z = 10f
            fun px(c: Cell, at: Cell) = (c.x + at.x) * 10f + 5f to (c.y + at.y) * 10f + 5f
            fun drag(pts: List<Pair<Float, Float>>) {
                e.down(pts[0].first, pts[0].second)
                for ((a, c) in pts.zipWithNext()) for (k in 1..4) e.drag(a.first + (c.first - a.first) * k / 4, a.second + (c.second - a.second) * k / 4)
                e.up(pts.last().first, pts.last().second)
            }
            for (m in lesson.solution) {
                val at = lesson.offset(b.tiles)
                when (m) {
                    is com.schwii.divvyrune.engine.Move.Place -> { val (x, y) = px(m.to, at); assertTrue(e.chipDrop(TrayItem(m.kind, ref = m.ref), x, y)) }
                    is com.schwii.divvyrune.engine.Move.Draw -> drag(m.path.map { px(it, at) })
                    is com.schwii.divvyrune.engine.Move.Turn -> { val (x, y) = px(m.at, at); e.down(x, y); e.up(x, y); e.rotateSelection(); e.clearSelection() }
                    is com.schwii.divvyrune.engine.Move.TurnGroup -> {
                        e.switchSelectMode(true); drag(listOf(px(m.a, at), px(m.b, at))); e.rotateSelection(); e.switchSelectMode(false)
                    }
                }
            }
            val r = check(g)
            assertTrue("${lesson.level.name}: ${r.verdict.reasons}\n${com.schwii.divvyrune.engine.encodeGrid(b.tiles)}", r.verdict.solved)
            assertTrue("Next goes on", r.next)
            assertTrue("no machine from a lesson", Saves(store).data.machines.values.none { it.level == lesson.level.name })
            // the puzzle comes back as it was left
            g.loadLevel(i); g.startPuzzle()
            assertEquals(com.schwii.divvyrune.engine.encodeGrid(b.tiles), com.schwii.divvyrune.engine.encodeGrid(g.board.tiles))
        }
        // the last lesson's Next is level 01
        assertEquals(g.firstLevel, g.levelIndex + 1)
        assertTrue(g.machineChoices().isEmpty())
    }

    @Test fun `the machine lesson's tray holds the player's own line-up solve, or the reference one before it`() {
        val store = MemoryStore()
        val g = Game(Saves(store))
        val lessons = com.schwii.divvyrune.engine.LESSONS
        val up = lessons.indexOfFirst { it.level.name == "Lesson line up" }
        val machine = lessons.indexOfFirst { it.level.name == "Lesson machine" }
        val ref = com.schwii.divvyrune.engine.machineOf(lessons[up].solved()).first
        g.loadLevel(machine); g.startPuzzle()
        assertEquals("unsolved, the reference solve", ref, g.editor.held)
        assertEquals(TrayItem(Kind.MACHINE, ref = ref), g.editor.trayItems().first { it.ref != null })
        // solve the line-up lesson another way: the right half takes a longer road
        g.loadLevel(up); g.startPuzzle()
        assertNull(g.buildFromText("IR LR LB .. BR LR\n.. .. ST3 LR LT .."))
        val own = com.schwii.divvyrune.engine.machineOf(decodeGrid(Saves(store).level("Lesson line up").build).tiles!!).first
        assertTrue(check(g).verdict.solved)
        assertNotEquals(ref, own)
        g.loadLevel(machine); g.startPuzzle()
        assertEquals("solved, the player's own", own, g.editor.held)
        assertNotNull(g.board.lib[own])
        // and no other level is offered it
        g.loadLevel(g.firstLevel)
        assertTrue(g.machineChoices().none { it.hash == own || it.hash == ref })
    }

    @Test fun `home opens the lists, a list opens its levels, and back leads home`() {
        val g = Game(Saves(MemoryStore()), home = true)
        assertEquals(Screen.Home, g.screen)
        g.openList(Section.PLAY)
        assertEquals((g.firstLevel until g.firstLevel + LEVELS.size).toList(), g.levelsIn(Section.PLAY))
        assertEquals(com.schwii.divvyrune.engine.LESSONS.indices.toList(), g.levelsIn(Section.TUTORIAL))
        assertEquals(listOf(g.builderIndex), g.levelsIn(Section.CREATE))
        g.loadLevel(g.firstLevel + 2)
        assertEquals(Screen.Level, g.screen)
        g.back(); assertEquals(Screen.List(Section.PLAY), g.screen)
        g.back(); assertEquals(Screen.Home, g.screen)
        g.loadLevel(0); g.back(); assertEquals(Screen.List(Section.TUTORIAL), g.screen)
        g.openBuilder(); g.back(); assertEquals(Screen.List(Section.CREATE), g.screen)
        // the logo on the home page plays through the score, as a level's build does
        g.goHome()
        repeat(20) { g.logo.advance(100f) }
        assertTrue(g.logo.sim.tick > 0)
        assertTrue("the sound works ahead of the logo", g.logo.soundSim.tick >= g.logo.sim.tick)
        // without home, the game opens on the level last played
        assertEquals(Screen.Level, Game(Saves(MemoryStore())).screen)
    }

    @Test fun `a lesson's pinned pieces stay put, but a pinned belt can be bridged`() {
        val g = Game(Saves(MemoryStore()))
        val i = com.schwii.divvyrune.engine.LESSONS.indexOfFirst { it.level.name == "Lesson bridge" }
        g.loadLevel(i); g.startPuzzle()
        val b = g.board; b.ox = 0f; b.oy = 0f; b.z = 10f
        val e = g.editor
        val before = b.tiles.toMap()
        e.down(15f, 25f); e.up(15f, 25f)          // the pinned belt at (1,2)
        e.deleteSelection()
        assertEquals("deleting a pinned piece is refused", before, b.tiles.toMap())
        assertEquals("That piece is fixed in place", e.notice)
        // bridging the pinned belt is fine
        e.down(25f, 15f); for (y in listOf(25f, 35f, 45f)) e.drag(25f, y); e.up(25f, 45f)
        assertEquals(Kind.BRIDGE, b.tiles[Cell(2, 2)]?.kind)
        // retracing it would take pinned belts away: refused
        e.down(25f, 15f); e.drag(25f, 25f); e.drag(25f, 35f); e.up(25f, 35f)
        assertEquals(Kind.BRIDGE, b.tiles[Cell(2, 2)]?.kind)
        e.undo()
        assertEquals(before, b.tiles.toMap())
    }

    @Test fun `level names are unique`() {
        assertEquals(LEVELS.size, LEVELS.map { it.name }.toSet().size)
    }

    @Test fun `a corrupt save starts fresh`() {
        val g = Game(Saves(MemoryStore("{not json")))
        assertEquals("a new player starts at the first lesson", 0, g.levelIndex)
        assertEquals(0, g.demo)
        assertEquals(com.schwii.divvyrune.engine.LESSONS[0].screen(0), g.board.tiles)
    }

    @Test fun `held runes and the sound switch are saved, held runes per level`() {
        val store = MemoryStore()
        val g = play(store)
        assertNull(g.buildFromText(quarter))
        g.board.speed = 1f
        repeat(40) { g.board.advance(200f) }
        while (g.board.lock == null) g.board.advance(200f)
        assertTrue(g.score.tides.isNotEmpty())
        assertTrue("its exits are right", g.board.exitsRight)
        g.score.toggle("echo")
        val at = g.score.tides.first { it.key == "echo" }.angle
        g.switchSound(false)
        val again = Game(Saves(store))
        assertFalse(again.soundOn)
        again.board.speed = 1f
        repeat(10) { again.board.advance(200f) }
        val t = again.score.tides.first { it.key == "echo" }
        assertTrue(t.held)
        assertEquals(at, t.angle, 0.0)
        // another level holds nothing
        again.loadLevel(L + 1)
        repeat(10) { again.board.advance(200f) }
        assertFalse(again.score.tides.first { it.key == "echo" }.held)
    }

    @Test fun `seven taps on the version unlock the sound lab, and its tuning plays at once and stays`() {
        val store = MemoryStore()
        val g = play(store)
        assertFalse(g.labUnlocked)
        g.showSoundLab(); assertNull(g.sheet)
        repeat(6) { g.tapVersion() }
        assertFalse(g.labUnlocked)
        g.tapVersion()
        assertTrue(g.labUnlocked)
        assertTrue(Game(Saves(store)).labUnlocked)
        g.showSoundLab(); assertEquals(Sheet.SoundLab, g.sheet)

        val r = com.schwii.divvyrune.sound.Recipe(splitEvery = true, master = 0.3f)
        g.tune(r, keep = false)
        assertEquals(r, g.score.recipe)
        assertNull("a slider's tuning is kept once let go", Saves(store).recipe("wood"))
        g.keepTuning()
        assertEquals(r, Game(Saves(store)).score.recipe)
        g.tune(com.schwii.divvyrune.sound.Recipe())
        assertNull("the game's own sound saves nothing", Saves(store).recipe("wood"))
        val wood = com.schwii.divvyrune.sound.Recipe(tempo = 4f)
        g.tune(wood)
        assertEquals("tempo is ticks a second at the default speed, ×1", 4f, g.board.ticksPerSecond)

        // each look has its own tuning, and Copy settings sends both
        try {
            g.wire = true
            assertEquals(com.schwii.divvyrune.sound.Recipe.WIRE, g.score.recipe)
            val wire = com.schwii.divvyrune.sound.Recipe(master = 0.5f)
            g.tune(wire)
            g.wire = false
            assertEquals(wood, g.score.recipe)
            assertEquals(wire, Saves(store).recipe("wire"))
            assertEquals("""{"wood":{"tempo":4.0},"wire":{"master":0.5}}""", g.tuningChanges())
        } finally { com.schwii.divvyrune.wood.Look.wire = false }
    }

    @Test fun `tunings save under a name, load into the look showing, rename, delete, and paste in`() {
        val store = MemoryStore()
        val g = play(store)
        val a = com.schwii.divvyrune.sound.Recipe(master = 0.4f)
        g.tune(a)
        g.saveTuning("  quiet ")
        assertEquals(setOf("quiet"), g.savedTunings.keys)
        g.tune(com.schwii.divvyrune.sound.Recipe.WOOD)
        g.loadTuning("quiet")
        assertEquals(a, g.recipe)
        g.renameTuning("quiet", "hush")
        assertEquals(setOf("hush"), Game(Saves(store)).savedTunings.keys)
        g.deleteTuning("hush")
        assertTrue(g.savedTunings.isEmpty())

        // one look's tuning goes to the look showing; Copy settings' text sets both looks
        assertTrue(g.pasteTuning("""{"tempo":3.0}"""))
        assertEquals(3f, g.recipe.tempo)
        assertTrue(g.pasteTuning("""{"wood":{"master":0.2},"wire":{"master":0.6}}"""))
        assertEquals(0.2f, g.recipe.master)
        assertEquals(0.6f, Saves(store).recipe("wire")!!.master)
        assertEquals("the pasted look takes only what it names", com.schwii.divvyrune.sound.Recipe.WOOD.tempo, g.recipe.tempo)
        assertFalse(g.pasteTuning("not a tuning"))
        assertFalse(g.pasteTuning("""{"wood":{"master":"loud"}}"""))
        assertEquals(0.2f, g.recipe.master)

        val before = g.recipe
        g.randomizeTuning()
        assertNotEquals(before, g.recipe)
        assertEquals(before.master, g.recipe.master)
    }

    @Test fun `a tuning saved before each look had its own becomes both looks', and nothing else is lost`() {
        val old = """{"level":"01","look":"wood","lab":true,"recipe":{"master":0.3,"splitter":"FAN","susChords":false,"wireSkin":true,""" +
            """"parts":{"STACK":{"inst":"KNOCK","vol":0.5,"oct":0,"decay":2.0,"from":"ROOT"}}}}"""
        val saves = Saves(MemoryStore(old))
        assertEquals("01", saves.cur)
        assertTrue(saves.lab)
        val r = saves.recipe("wood")!!
        assertEquals(r, saves.recipe("wire"))
        assertEquals(0.3f, r.master)
        assertEquals(com.schwii.divvyrune.sound.PitchMove.FAN, r.splitter)
        assertFalse("FAN moved scale steps", r.chordNotes)
        assertEquals("the old split step's default", 3, r.splitStep)
        assertEquals(com.schwii.divvyrune.sound.ChordColour.PLAIN, r.chordWrong)
        assertEquals("wooden sounds turn glassy, as the wireframe played them", com.schwii.divvyrune.sound.Inst.TICK, r.part(com.schwii.divvyrune.sound.Role.STACK).inst)
        // the old default (chord splitters, sus while wrong, glassy) is the game's own sound
        assertNull(Saves(MemoryStore("""{"recipe":{"splitStep":2}}""")).recipe("wood"))
    }
}
