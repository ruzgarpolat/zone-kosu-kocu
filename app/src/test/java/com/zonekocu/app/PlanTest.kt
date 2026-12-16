package com.zonekocu.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlanTest {
    private val beginner = Runner(easyKm = 4.0, maxKm = 4.0, days = 3, targetKm = 10.0, months = 3)

    @Test fun tenKmInThreeMonthsFitsAndEndsWithRace() {
        val r = route(beginner)
        assertTrue(r.feasible)
        assertEquals(13, r.weeks.size) // 3 ay ≈ 13 hafta, fazlası zirvede tutulur
        assertEquals(WeekType.RACE, r.weeks.last().type)
        assertEquals(10.0, r.weeks.last().longKm, 0.0)
        assertEquals(WeekType.TAPER, r.weeks[r.weeks.size - 2].type)
        assertEquals(4.0, r.weeks.first().longKm, 0.0)
    }

    @Test fun longRunNeverJumpsMoreThanTenPercentOrOneKm() {
        val b = buildUp(4.0, 19.0).filter { it.type == WeekType.BUILD }
        b.zipWithNext().forEach { (a, c) -> assertTrue("${a.longKm} → ${c.longKm}", c.longKm - a.longKm <= maxOf(a.longKm * 0.1, 1.0) + 0.5) }
    }

    @Test fun everyFourthWeekIsCutback() {
        val b = buildUp(3.0, 15.0)
        assertEquals(WeekType.CUTBACK, b[3].type)
        assertEquals(WeekType.CUTBACK, b[7].type)
        assertTrue(b[3].longKm < b[4].longKm)
    }

    @Test fun marathonInThreeMonthsIsNotFeasibleAndSuggestsTenK() {
        val r = beginner.copy(targetKm = 42.2)
        val rt = route(r)
        assertFalse(rt.feasible)
        assertTrue(rt.monthsNeeded > 3)
        assertEquals(10.0, reachableTarget(r)!!, 0.0)
        assertEquals(32.0, rt.weeks.filter { it.type != WeekType.RACE }.maxOf { it.longKm }, 0.0) // antrenmanda uzun koşu 32'de durur
    }

    @Test fun keepFitHasNoRace() {
        val rt = route(beginner.copy(targetKm = null))
        assertTrue(rt.feasible)
        assertEquals(12, rt.weeks.size)
        assertTrue(rt.weeks.none { it.type == WeekType.RACE })
    }

    @Test fun startUsesSomeOfMaxDistance() {
        assertEquals(1.0, startKm(Runner(0.0, 0.0, 3, 5.0, 3)), 0.0) // hiç koşamayan 1 km'den başlar
        assertEquals(5.5, startKm(Runner(4.0, 9.0, 3, 10.0, 3)), 0.001)
    }

    @Test fun weekSessions() {
        val w = Week(8.0, WeekType.BUILD)
        assertEquals(listOf(Kind.SLOW, Kind.SLOW, Kind.LONG), sessions(beginner, w, 1).map { it.kind })
        val four = sessions(beginner.copy(days = 4), w, 2)
        assertEquals(listOf(Kind.SLOW, Kind.SLOW, Kind.INTERVAL, Kind.LONG), four.map { it.kind })
        assertEquals(4.5, four[0].km!!, 0.0) // uzun koşunun ~%55'i
        val race = sessions(beginner, Week(10.0, WeekType.RACE), 13)
        assertEquals(Kind.RACE, race.last().kind)
        assertEquals(10.0, race.last().km!!, 0.0)
    }

    @Test fun intervalStructure() {
        val w = workout(Kind.INTERVAL, 1)
        assertEquals(4, w.steps.count { it.zone == 4 })
        assertEquals(10 + 4 * 5 + 5, w.minutes)
        assertEquals("Hızlı 1/4", w.steps[1].label)
        assertEquals(8, workout(Kind.INTERVAL, 30).steps.count { it.zone == 4 })
    }

    @Test fun doneKindsTickMatchingItemsInOrder() {
        val p = sessions(beginner.copy(days = 4), Week(8.0, WeekType.BUILD), 2)
        assertEquals(listOf(true, true, false, false), doneFlags(p, listOf(Kind.SLOW, Kind.SLOW)))
        assertEquals(listOf(true, false, true, false), doneFlags(p, listOf(Kind.INTERVAL, Kind.SLOW, Kind.TEMPO)))
    }

    @Test fun kmFormat() {
        assertEquals("10", fmtKm(10.0))
        assertEquals("21,1", fmtKm(21.1))
    }

    @Test fun weekNumberCountsFromStartMonday() {
        val start = LocalDate.of(2026, 12, 14) // pazartesi
        assertEquals(1, weekNumber(start, LocalDate.of(2026, 12, 20)))
        assertEquals(2, weekNumber(start, LocalDate.of(2026, 12, 21)))
        assertEquals(1, weekNumber(start, LocalDate.of(2026, 12, 1)))
    }
}
