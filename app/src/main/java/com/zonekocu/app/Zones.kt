package com.zonekocu.app

/**
 * Karvonen zone'ları: sınır = dinlenme + (maks - dinlenme) × yüzde.
 * Zone 1: %50–60, Zone 2: %60–70, Zone 3: %70–80, Zone 4: %80–90, Zone 5: %90+. Altı: 0.
 */
data class HrProfile(val max: Int = 190, val rest: Int = 60) {
    private fun bound(pct: Int) = rest + (max - rest) * pct / 100

    /** Zone'un alt sınırı (dahil) */
    fun low(zone: Int) = bound(40 + 10 * zone)

    /** Zone'un üst sınırı (dahil) */
    fun high(zone: Int) = if (zone >= 5) max else bound(50 + 10 * zone) - 1

    fun zoneOf(hr: Int) = (1..5).count { hr >= low(it) }
}

enum class Cue { NONE, SLOW_DOWN, SPEED_UP }

/**
 * Hedef zone dışında belli bir süre kalınca uyarır. Yokuştaki anlık sıçramada ötmez;
 * içeri girmek için sınırın [margin] kadar içine inmek gerekir, yoksa sınırda sürekli titrer.
 * "Hızlan" uyarısı ancak bir kez hedefe girildikten sonra başlar (ısınmada ötmesin).
 */
class ZoneAlerter(
    private val low: Int,
    private val high: Int,
    private val delayMs: Long = 5_000,
    private val repeatMs: Long = 20_000,
    private val margin: Int = 2,
) {
    private var state = Cue.NONE
    private var since = 0L
    private var lastCue: Long? = null
    private var reached = false

    fun update(hr: Int, now: Long): Cue {
        val next = when {
            state == Cue.SLOW_DOWN && hr > high - margin -> Cue.SLOW_DOWN
            state == Cue.SPEED_UP && hr < low + margin -> Cue.SPEED_UP
            hr > high -> Cue.SLOW_DOWN
            hr < low -> Cue.SPEED_UP
            else -> Cue.NONE
        }
        if (next == Cue.NONE) reached = true
        if (next != state) {
            state = next
            since = now
            lastCue = null
        }
        if (state == Cue.NONE || (state == Cue.SPEED_UP && !reached)) return Cue.NONE
        if (now - since < delayMs) return Cue.NONE
        if (lastCue?.let { now - it < repeatMs } == true) return Cue.NONE
        lastCue = now
        return state
    }
}

/** Her nabız ölçümünde bir önceki ölçümden bu yana geçen süreyi o anki zone'a yazar */
class RunStats {
    val msInZone = LongArray(6)
    private var lastT: Long? = null
    private var lastZone = 0
    private var hrSum = 0L
    private var hrCount = 0

    fun add(hr: Int, zone: Int, now: Long) {
        lastT?.let { msInZone[lastZone] += now - it }
        lastT = now
        lastZone = zone
        hrSum += hr
        hrCount++
    }

    val avgHr get() = if (hrCount == 0) 0 else (hrSum / hrCount).toInt()
    val totalMs get() = msInZone.sum()
    fun percentIn(zone: Int) = if (totalMs == 0L) 0 else (msInZone[zone] * 100 / totalMs).toInt()
}
