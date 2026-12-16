package com.zonekocu.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class PlanTest {
    @Test fun speedPlanIsTwoSlowTempoInterval() {
        val p = plan(Goal.SPEED, 1)
        assertEquals(listOf(Kind.SLOW, Kind.SLOW, Kind.TEMPO, Kind.INTERVAL), p.map { it.kind })
        assertEquals(30, p[0].minutes)
    }

    @Test fun progressionGrowsThenCaps() {
        assertEquals(30, workout(Kind.SLOW, 1).minutes)
        assertEquals(40, workout(Kind.SLOW, 3).minutes)
        assertEquals(60, workout(Kind.SLOW, 20).minutes)
        assertEquals(20, workout(Kind.SLOW, 1, Goal.START).minutes)
    }

    @Test fun intervalStructure() {
        val w = workout(Kind.INTERVAL, 1)
        assertEquals(4, w.steps.count { it.zone == 4 })
        assertEquals(10 + 4 * 5 + 5, w.minutes)
        assertEquals("Hızlı 1/4", w.steps[1].label)
        assertEquals(8, workout(Kind.INTERVAL, 30).steps.count { it.zone == 4 })
        assertEquals(4, w.mainZone)
    }

    @Test fun doneKindsTickMatchingItemsInOrder() {
        val p = plan(Goal.FIT, 1) // 3 yavaş + 1 interval
        assertEquals(listOf(true, true, false, false), doneFlags(p, listOf(Kind.SLOW, Kind.SLOW)))
        assertEquals(listOf(true, false, false, true), doneFlags(p, listOf(Kind.INTERVAL, Kind.SLOW, Kind.TEMPO)))
    }

    @Test fun weekNumberCountsFromStartMonday() {
        val start = LocalDate.of(2026, 12, 14) // pazartesi
        assertEquals(1, weekNumber(start, LocalDate.of(2026, 12, 20)))
        assertEquals(2, weekNumber(start, LocalDate.of(2026, 12, 21)))
        assertEquals(1, weekNumber(start, LocalDate.of(2026, 12, 1))) // saat geri alınırsa
    }
}
