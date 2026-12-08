package com.schwii.divvyrune.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LessonTest {
    @Test fun `every lesson starts unsolved and its last goal passes Check`() {
        for (l in LESSONS) {
            val start = decodeGrid(l.start).tiles
            assertNotNull(start, l.level.name)
            assertFalse(check(buildGraph(start!!, l.level), l.level).solved, "${l.level.name} starts solved")
            assertEquals(l.steps.first(), l.next(start), "${l.level.name}: the first step is next")
            val goal = l.steps.last().tiles
            val v = check(buildGraph(goal, l.level), l.level)
            assertTrue(v.solved, "${l.level.name}: ${v.reasons}")
            assertNull(l.next(goal))
        }
    }

    @Test fun `lessons are their own levels`() {
        assertTrue(LESSONS.all { it.level.lesson })
        assertEquals(LESSONS.size + LEVELS.size, (LESSONS.map { it.level.name } + LEVELS.map { it.name }).toSet().size)
        assertTrue(LEVELS.none { it.lesson })
    }
}
