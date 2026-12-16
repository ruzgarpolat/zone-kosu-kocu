package com.zonekocu.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ZonesTest {
    private val p = HrProfile(max = 190, rest = 60) // yedek nabız 130

    @Test fun zoneBounds() {
        assertEquals(138, p.low(2)) // 60 + 130 × 0.6
        assertEquals(150, p.high(2)) // 60 + 130 × 0.7 = 151 → 150
        assertEquals(151, p.low(3))
        assertEquals(190, p.high(5))
    }

    @Test fun zoneOf() {
        assertEquals(0, p.zoneOf(100))
        assertEquals(1, p.zoneOf(125))
        assertEquals(2, p.zoneOf(138))
        assertEquals(2, p.zoneOf(150))
        assertEquals(3, p.zoneOf(151))
        assertEquals(5, p.zoneOf(200))
    }

    @Test fun shortSpikeDoesNotAlert() {
        val a = ZoneAlerter(low = 138, high = 150)
        assertEquals(Cue.NONE, a.update(145, 0))
        assertEquals(Cue.NONE, a.update(155, 1_000))
        assertEquals(Cue.NONE, a.update(156, 4_000)) // 3 sn: henüz değil
        assertEquals(Cue.NONE, a.update(147, 5_000)) // içeri döndü
        assertEquals(Cue.NONE, a.update(145, 9_000))
    }

    @Test fun staysAboveAlertsThenRepeats() {
        val a = ZoneAlerter(low = 138, high = 150)
        a.update(145, 0)
        assertEquals(Cue.NONE, a.update(155, 1_000))
        assertEquals(Cue.SLOW_DOWN, a.update(156, 6_000))
        assertEquals(Cue.NONE, a.update(156, 10_000)) // tekrar için 20 sn bekler
        assertEquals(Cue.SLOW_DOWN, a.update(157, 26_000))
    }

    @Test fun mustDropBelowMarginToCountAsBack() {
        val a = ZoneAlerter(low = 138, high = 150)
        a.update(145, 0)
        a.update(155, 1_000)
        assertEquals(Cue.SLOW_DOWN, a.update(155, 6_000))
        a.update(149, 7_000) // 150'nin 2 altına inmedi: hâlâ "yüksek"
        assertEquals(Cue.SLOW_DOWN, a.update(150, 26_000))
        a.update(147, 27_000) // gerçekten döndü
        assertEquals(Cue.NONE, a.update(151, 28_000))
    }

    @Test fun noSpeedUpDuringWarmUp() {
        val a = ZoneAlerter(low = 138, high = 150)
        assertEquals(Cue.NONE, a.update(100, 0))
        assertEquals(Cue.NONE, a.update(110, 60_000)) // ısınma: hiç hedefe girmedi
        a.update(140, 120_000)
        a.update(130, 130_000)
        assertEquals(Cue.SPEED_UP, a.update(130, 136_000))
    }

    @Test fun dialPosition() {
        assertEquals(0f, p.dial(100), 0.001f)
        assertEquals(0.2f, p.dial(138), 0.001f) // zone 2'nin başı
        assertEquals(1f, p.dial(220), 0.001f)
    }

    @Test fun graceSilencesStepStart() {
        val a = ZoneAlerter(low = 138, high = 150, graceMs = 45_000)
        a.update(170, 0)
        assertEquals(Cue.NONE, a.update(170, 30_000)) // aşama yeni başladı
        assertEquals(Cue.SLOW_DOWN, a.update(170, 46_000))
        assertEquals(Cue.SLOW_DOWN, a.showing)
    }

    @Test fun showingHidesSpeedUpDuringWarmUp() {
        val a = ZoneAlerter(low = 138, high = 150)
        a.update(110, 0)
        assertEquals(Cue.NONE, a.showing)
    }

    @Test fun statsTargetAndPause() {
        val s = RunStats()
        s.add(140, 2, 0, inTarget = true)
        s.add(155, 3, 10_000, inTarget = false)
        s.pause()
        s.add(150, 2, 500_000, inTarget = true) // duraklama süresi sayılmaz
        s.add(150, 2, 520_000, inTarget = true)
        assertEquals(30_000L, s.msInTarget)
        assertEquals(30_000L, s.totalMs)
        assertEquals(155, s.maxHr)
    }

    @Test fun statsCountTimePerZone() {
        val s = RunStats()
        s.add(140, 2, 0)
        s.add(140, 2, 30_000)
        s.add(155, 3, 60_000)
        s.add(155, 3, 70_000)
        assertEquals(60_000L, s.msInZone[2])
        assertEquals(10_000L, s.msInZone[3])
        assertEquals(85, s.percentIn(2))
        assertEquals(147, s.avgHr)
    }
}
