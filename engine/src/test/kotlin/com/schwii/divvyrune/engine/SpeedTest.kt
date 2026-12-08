package com.schwii.divvyrune.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpeedTest {
    private val ninths = ".. BT .. .. .. ..\n.. RT BL .. .. ..\n.. BR CT6 BR LR LR\n.. RT SB7 SL7 LB ..\nRL BL BT CB6 TL ..\n.. RT X TL .. ..\n.. .. IT .. .. .."
    private val seventeenth = ".. .. .. .. .. .. IB ..\n.. BR LR LR LR LB TB ..\n.. BT RB RL BL TB TB ..\n.. CT3 CL3 BL BT TB TB ..\nBR CT5 SB5 SL7 LT CR5 X LB\nRT RL SR7 CL5 RB SR7 TL TB\n.. RB ST6 RT X TL .. TB\n.. TB TR LR CR6 LR LR CR6\n.. TB .. .. .. .. .. .."

    /** Runs [code] for [level] with [rule] until its loop shows, then one loop more, and checks each way out's rate is exact. */
    private fun exactOverLoop(code: String, level: Level, rule: SpeedRule, check: (Sim) -> Unit = {}) {
        val g = buildGraph(decodeGrid(code).tiles!!, level)
        val sol = solve(g, level)
        assertTrue(sol.ok, sol.why)
        val s = Sim(g, level, rule)
        val f = CycleFinder(s)
        f.observe()
        while (f.cycle == null && s.tick < MAX_CYCLE_TICKS) { s.step(); f.observe(); check(s) }
        val c = f.cycle
        assertTrue(c != null, "${level.name} with $rule finds its loop")
        c!!
        val before = s.snap()
        repeat(c.length) { s.step(); check(s) }
        for (e in g.exits) {
            val got = Q.of((s.n[e].sunk - before.sunk[e]).toLong(), c.length.toLong())
            assertEquals(sol.flow[e], got, "${level.name} $rule way out $e")
        }
    }

    @Test fun `a copy goes on exactly as its original, at any speed`() {
        val level = levelNamed("Seventeenth")
        val g = buildGraph(decodeGrid(seventeenth).tiles!!, level)
        for (rule in listOf(null, SpeedRule(1, -1, 16, 16))) {
            val s = Sim(g, level, rule)
            repeat(37) { s.step() }
            val c = s.copy()
            repeat(300) {
                s.step(); c.step()
                assertEquals(s.stateKey(), c.stateKey())
                assertEquals(s.crossings.map { listOf(it.id, it.from, it.to, it.at) }, c.crossings.map { listOf(it.id, it.from, it.to, it.at) })
            }
        }
    }

    @Test fun `a marble keeps the way it came, from its input to its way out, at any speed`() {
        val level = levelNamed("Ninths")
        val g = buildGraph(decodeGrid(ninths).tiles!!, level)
        for (rule in listOf(null, SpeedRule(-1, 1))) {
            val s = Sim(g, level, rule).also { it.paths = true }
            var left = 0
            repeat(200) {
                s.step()
                for (c in s.crossings) if (g.nodes[c.to].kind == Kind.OUT) {
                    val p = c.item!!.path.toList()
                    // it starts at its input, each route goes on from the last one's cell, and it ends leaving
                    assertEquals(Kind.SRC, g.nodes[routeNode(p.first())].kind); assertEquals(-1, routePrev(p.first()))
                    assertEquals(route(c.from, c.to, -1), p.last())
                    for (r in p) { val n = routeNode(r); if (routeNext(r) >= 0) assertTrue(routeNext(r) in g.nodes[n].succ); if (routePrev(r) >= 0) assertTrue(n in g.nodes[routePrev(r)].succ) }
                    left++
                }
            }
            assertTrue(left > 10)
            val copy = s.copy()
            assertEquals(s.n.flatMap { n -> n.items.map { it.path.toList() } }, copy.n.flatMap { n -> n.items.map { it.path.toList() } })
            assertTrue(Sim(g, level, rule).also { repeat(50) { _ -> it.step() } }.n.all { n -> n.items.all { it.path.isEmpty() } })
        }
    }

    @Test fun `rates stay exact at any speed`() {
        for (rule in listOf(SpeedRule(-1, 0), SpeedRule(1, 0), SpeedRule(0, -1), SpeedRule(0, 1), SpeedRule(-1, 1), SpeedRule(1, -1, 4, 4))) {
            exactOverLoop(ninths, levelNamed("Ninths"), rule)
            exactOverLoop(seventeenth, levelNamed("Seventeenth"), rule)
        }
    }

    @Test fun `speeds follow the pieces' ratios, multiply along the path and stay within the limits`() {
        val seen = HashSet<Q>()
        exactOverLoop(seventeenth, levelNamed("Seventeenth"), SpeedRule(-1, 1, 6, 3)) { s ->
            for (n in s.n) for (it in n.items) {
                seen += it.speed
                assertTrue(it.speed >= Q.of(1, 6) && it.speed <= Q.of(3), "${it.speed}")
            }
        }
        // its first splitter is 3-way (⅓), the next 2-way (⅙ by then); convergers double; every speed is a product of them
        assertTrue(Q.of(1, 3) in seen && Q.of(1, 6) in seen && seen.any { it > Q.ONE }, seen.toString())
        fun smooth(x: java.math.BigInteger): Boolean { var m = x; for (p in listOf(2L, 3L)) while (m.mod(java.math.BigInteger.valueOf(p)).signum() == 0) m /= java.math.BigInteger.valueOf(p); return m == java.math.BigInteger.ONE }
        assertTrue(seen.all { smooth(it.n) && smooth(it.d) }, seen.toString())
    }

    @Test fun `slow marbles take several ticks over a cell, fast ones cross several in a tick`() {
        val level = levelNamed("Ninths")
        val g = buildGraph(decodeGrid(ninths).tiles!!, level)
        val slow = Sim(g, level, SpeedRule(-1, 0))
        var midway = false
        repeat(200) { slow.step(); if (slow.n.any { n -> n.items.any { !it.f.isZero } }) midway = true }
        assertTrue(midway, "a slow marble ends a tick between cells")
        val fast = Sim(g, level, SpeedRule(0, 1))
        var twice = false
        repeat(200) { fast.step(); if (fast.hops.groupBy { it.id }.values.any { it.size > 1 } || fast.hops.any { it.at > 0f }) twice = true }
        assertTrue(twice, "a fast marble sets off again within a tick")
    }

    @Test fun `with every speed the same, the sim plays as before`() {
        val level = levelNamed("Ninths")
        val g = buildGraph(decodeGrid(ninths).tiles!!, level)
        val a = Sim(g, level)
        val b = Sim(g, level, SpeedRule(0, 0))
        repeat(300) {
            a.step(); b.step()
            assertEquals(a.stateKey(), b.stateKey())
        }
    }

    @Test fun `a marble heading into a splitter is shown the branch it will be dealt`() {
        for ((code, name) in listOf(ninths to "Ninths", seventeenth to "Seventeenth")) for (rule in listOf(SpeedRule(-1, 0), SpeedRule(1, 1), SpeedRule(-1, 1))) {
            val level = levelNamed(name)
            val g = buildGraph(decodeGrid(code).tiles!!, level)
            val sim = Sim(g, level, rule)
            var checked = 0
            repeat(400) {
                // what each marble on its way to a splitter is due to be dealt, then whether it was
                val due = HashMap<Int, Pair<Int, Int>>()
                for (n in sim.n) for (it in n.items) if (it.next >= 0 && sim.n[it.next].kind == Kind.SPLIT) due[it.id] = it.next to it.then
                sim.step()
                for (n in sim.n) for (it in n.items) {
                    val (j, then) = due[it.id] ?: continue
                    val seg = it.track.firstOrNull { sg -> sg.node == j && sg.prev >= 0 && sg.t > 0f } ?: continue
                    assertEquals(then, seg.next, "$name $rule tick ${sim.tick} marble ${it.id}")
                    checked++
                }
            }
            assertTrue(checked > 20, "$name $rule checked $checked")
        }
    }

    @Test fun `a marble crosses into its next cell halfway between the two centres, once a move`() {
        // one cell a tick: every move crosses at half a tick
        val g0 = buildGraph(decodeGrid(ninths).tiles!!, levelNamed("Ninths"))
        val s0 = Sim(g0, levelNamed("Ninths"))
        repeat(200) {
            s0.step()
            assertEquals(s0.hops.size + s0.ghosts.size, s0.crossings.size)
            assertTrue(s0.crossings.all { it.at == 0.5f })
        }
        // at their own speeds: where its path has it at that moment is the halfway point
        for ((code, name) in listOf(ninths to "Ninths", seventeenth to "Seventeenth")) for (rule in listOf(SpeedRule(1, -1, 16, 16), SpeedRule(-1, 1), SpeedRule(1, 1))) {
            val g = buildGraph(decodeGrid(code).tiles!!, levelNamed(name))
            val s = Sim(g, levelNamed(name), rule)
            val last = HashMap<Int, Pair<Int, Int>>()   // each marble's last crossing
            var n = 0
            repeat(300) {
                s.step()
                var prev = -1f
                for (c in s.crossings) {
                    assertTrue(c.at in 0f..1f && c.at >= prev); prev = c.at
                    val seg = c.item!!.track.last { it.t <= c.at + 1e-6f && it.node == c.from && it.next == c.to }
                    assertEquals(0.5f, seg.along(c.at), 1e-4f, "$name $rule")
                    assertTrue(last.put(c.id, c.from to c.to) != (c.from to c.to) || g.nodes[c.from].succ.isEmpty(), "crossed once")
                    n++
                }
            }
            assertTrue(n > 200, "$name $rule crossed $n")
        }
    }
}
