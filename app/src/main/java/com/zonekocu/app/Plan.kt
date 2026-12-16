package com.zonekocu.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Sorulardan çıkan koşucu bilgisi */
data class Runner(
    val easyKm: Double, // aralıksız, rahat
    val maxKm: Double, // zorlasa
    val days: Int, // haftada kaç gün
    val targetKm: Double?, // null: mesafe hedefi yok, formda kal
    val months: Int,
)

enum class Kind(val title: String) {
    SLOW("Yavaş koşu"),
    LONG("Uzun koşu"),
    TEMPO("Tempo koşusu"),
    INTERVAL("Interval"),
    RACE("Hedef koşu"),
    FREE("Serbest koşu"),
}

/** Bir antrenman aşaması: bu kadar dakika bu zone'da; 0 dakika = süresiz */
data class Step(val minutes: Int, val zone: Int, val label: String)

/** [km] varsa mesafe hedefli koşu: o mesafeye gelince biter */
data class Workout(val kind: Kind, val steps: List<Step>, val km: Double? = null) {
    val minutes get() = steps.sumOf { it.minutes }

    /** Listede ve kadranda asıl hedef: interval'de hızlı aşama, diğerlerinde en uzun aşama */
    val mainZone get() = if (kind == Kind.INTERVAL) 4 else steps.maxByOrNull { it.minutes }?.zone ?: 0

    val subtitle: String
        get() = when {
            km != null && kind == Kind.RACE -> "${fmtKm(km)} km · serbest tempo"
            km != null -> "${fmtKm(km)} km · zone 2"
            kind == Kind.INTERVAL -> "${steps.count { it.zone == 4 }} × 3 dk zone 4 · $minutes dk"
            kind == Kind.TEMPO -> "${steps[1].minutes} dk zone 3 · $minutes dk"
            kind == Kind.FREE -> "Uyarısız, sadece kayıt"
            else -> "$minutes dk · zone 2"
        }
}

fun fmtKm(km: Double): String =
    if (km % 1.0 == 0.0) km.toInt().toString() else String.format(Locale("tr"), "%.1f", km)

/** Süreli antrenmanlar: hafta ilerledikçe biraz artar, 8. haftadan sonra sabit */
fun workout(kind: Kind, week: Int): Workout {
    val w = (week - 1).coerceIn(0, 7)
    return when (kind) {
        Kind.TEMPO -> Workout(kind, listOf(Step(10, 2, "Isınma"), Step(min(15 + 2 * w, 30), 3, "Tempo"), Step(5, 2, "Soğuma")))
        Kind.INTERVAL -> {
            val reps = min(4 + (w + 1) / 2, 8) // 4 tekrardan 8. haftada 8'e
            val work = (1..reps).flatMap { listOf(Step(3, 4, "Hızlı $it/$reps"), Step(2, 2, "Dinlen")) }
            Workout(kind, listOf(Step(10, 2, "Isınma")) + work + Step(5, 2, "Soğuma"))
        }
        Kind.FREE -> Workout(kind, emptyList())
        else -> Workout(kind, listOf(Step(30, 2, "Zone 2")))
    }
}

fun distanceRun(kind: Kind, km: Double) = Workout(kind, listOf(Step(0, 2, "Zone 2")), km)

enum class WeekType(val label: String) {
    BUILD(""),
    CUTBACK("toparlanma"),
    HOLD(""),
    TAPER("hafifleme"),
    RACE("hedef haftası"),
}

/** Bir haftanın uzun koşusu (km) */
data class Week(val longKm: Double, val type: WeekType)

data class Route(val weeks: List<Week>, val needed: Int, val available: Int?) {
    val feasible get() = available == null || needed <= available

    /** Yetişmiyorsa önerilecek süre */
    val monthsNeeded get() = ceil(needed * 12 / 52.0).toInt()
}

private fun half(x: Double) = (x * 2).roundToInt() / 2.0

/** Hedef mesafeyi antrenmanda koşmaya gerek yok: maratonda uzun koşu 32 km'de durur */
fun peakLong(target: Double) = when {
    target >= 40 -> 32.0
    target >= 20 -> 19.0
    else -> target
}

/** Başlangıç: rahat mesafe; "zorlasam" mesafesi yüksekse biraz daha yukarıdan */
fun startKm(r: Runner) = max(1.0, r.easyKm + (r.maxKm - r.easyKm).coerceAtLeast(0.0) * 0.3)

/**
 * Uzun koşu her hafta ~%10 (kısa mesafede en az 1 km) artar; her 4. hafta toparlanma
 * haftası (%80). Zirveye varınca biter.
 */
fun buildUp(start: Double, peak: Double): List<Week> {
    val out = mutableListOf<Week>()
    var cur = min(start, peak)
    while (out.size < 200) {
        if ((out.size + 1) % 4 == 0) {
            out += Week(half(cur * 0.8), WeekType.CUTBACK)
            continue
        }
        out += Week(half(cur), WeekType.BUILD)
        if (cur >= peak) break
        cur = min(peak, cur + max(cur * 0.1, 1.0))
    }
    return out
}

fun route(r: Runner): Route {
    val target = r.targetKm
    val start = startKm(r)
    if (target == null) {
        // Formda kal: uzun koşu yavaşça %50 artar, sonra 12 haftayı dolduracak kadar sabit kalır
        val peak = min(start * 1.5, start + 5)
        val b = buildUp(start, peak)
        val hold = List((12 - b.size).coerceAtLeast(0)) { holdWeek(it, peak) }
        val weeks = b + hold
        return Route(weeks, weeks.size, null)
    }
    val peak = peakLong(target)
    val b = buildUp(start, peak)
    val needed = b.size + 2 // + hafifleme + hedef haftası
    val available = (r.months * 52 / 12).coerceAtLeast(1)
    // Süre fazlaysa zirvede kalınır (her 4. hafta toparlanma)
    val hold = List((available - needed).coerceAtLeast(0)) { holdWeek(it, peak) }
    return Route(b + hold + Week(half(peak * 0.6), WeekType.TAPER) + Week(target, WeekType.RACE), needed, available)
}

private fun holdWeek(i: Int, peak: Double) =
    if (i % 4 == 3) Week(half(peak * 0.8), WeekType.CUTBACK) else Week(half(peak), WeekType.HOLD)

/** Süre yetmiyorsa bu sürede yetişebilecek en uzun standart mesafe */
fun reachableTarget(r: Runner): Double? =
    listOf(42.2, 21.1, 10.0, 5.0).firstOrNull { it < (r.targetKm ?: 0.0) && route(r.copy(targetKm = it)).feasible }

/** Haftanın koşuları: yavaşlar, (4+ gün ve yeterli seviyede) bir tempo/interval, bir uzun koşu */
fun sessions(r: Runner, w: Week, weekNum: Int): List<Workout> {
    val easyKm = if (w.longKm <= 2) w.longKm else max(1.5, half(w.longKm * 0.55))
    if (w.type == WeekType.RACE) {
        return List(min(2, r.days - 1)) { distanceRun(Kind.SLOW, half(easyKm * 0.6).coerceAtLeast(1.0)) } +
            Workout(Kind.RACE, emptyList(), w.longKm)
    }
    val quality = if (r.days >= 4 && r.easyKm >= 3 && w.type != WeekType.TAPER) 1 else 0
    val q = workout(if (weekNum % 2 == 0) Kind.INTERVAL else Kind.TEMPO, weekNum)
    return List((r.days - 1 - quality).coerceAtLeast(1)) { distanceRun(Kind.SLOW, easyKm) } +
        List(quality) { q } + distanceRun(Kind.LONG, w.longKm)
}

/** Bu hafta yapılan koşu türleri plandaki maddeleri sırayla tikler */
fun doneFlags(plan: List<Workout>, doneKinds: List<Kind>): List<Boolean> {
    val left = doneKinds.groupingBy { it }.eachCount().toMutableMap()
    return plan.map { w ->
        val n = left[w.kind] ?: 0
        if (n > 0) left[w.kind] = n - 1
        n > 0
    }
}

fun mondayOf(d: LocalDate): LocalDate = d.with(DayOfWeek.MONDAY)

/** Başlanan haftanın pazartesisinden bu yana kaçıncı hafta (1'den başlar) */
fun weekNumber(startMonday: LocalDate, today: LocalDate) =
    ((mondayOf(today).toEpochDay() - startMonday.toEpochDay()) / 7 + 1).toInt().coerceAtLeast(1)
