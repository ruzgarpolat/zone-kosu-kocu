package com.zonekocu.app

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.min

enum class Goal(val title: String, val desc: String) {
    START("Koşuya başlıyorum", "Kısa, rahat koşular"),
    ENDURANCE("Daha uzun koşmak", "Dayanıklılık"),
    SPEED("Daha hızlı koşmak", "Tempo ve interval"),
    FIT("Kilo vermek, formda kalmak", "Yağ yakımı ve kondisyon"),
}

enum class Kind(val title: String) {
    SLOW("Yavaş koşu"),
    LONG("Uzun koşu"),
    TEMPO("Tempo koşusu"),
    INTERVAL("Interval"),
    FREE("Serbest koşu"),
}

/** Bir antrenman aşaması: bu kadar dakika bu zone'da */
data class Step(val minutes: Int, val zone: Int, val label: String)

data class Workout(val kind: Kind, val steps: List<Step>) {
    val minutes get() = steps.sumOf { it.minutes }

    /** Kadranda/listede asıl hedef: en uzun ya da interval'de hızlı aşamanın zone'u */
    val mainZone get() = if (kind == Kind.INTERVAL) 4 else steps.maxByOrNull { it.minutes }?.zone ?: 0

    val subtitle: String
        get() = when (kind) {
            Kind.INTERVAL -> "${steps.count { it.zone == 4 }} × 3 dk Zone 4 · $minutes dk"
            Kind.TEMPO -> "${steps[1].minutes} dk Zone 3 · $minutes dk"
            Kind.FREE -> "Uyarısız"
            else -> "$minutes dk · Zone 2"
        }
}

/** Hafta ilerledikçe biraz artar; 8. haftadan sonra sabit kalır */
fun workout(kind: Kind, week: Int, goal: Goal? = null): Workout {
    val w = (week - 1).coerceIn(0, 7)
    return when (kind) {
        Kind.SLOW -> Workout(kind, listOf(Step(if (goal == Goal.START) min(20 + 3 * w, 40) else min(30 + 5 * w, 60), 2, "Zone 2")))
        Kind.LONG -> Workout(kind, listOf(Step(min(50 + 10 * w, 100), 2, "Zone 2")))
        Kind.TEMPO -> Workout(kind, listOf(Step(10, 2, "Isınma"), Step(min(15 + 2 * w, 30), 3, "Tempo"), Step(5, 2, "Soğuma")))
        Kind.INTERVAL -> {
            val reps = min(4 + (w + 1) / 2, 8) // 4 tekrardan 8. haftada 8'e
            val work = (1..reps).flatMap { listOf(Step(3, 4, "Hızlı $it/$reps"), Step(2, 2, "Dinlen")) }
            Workout(kind, listOf(Step(10, 2, "Isınma")) + work + Step(5, 2, "Soğuma"))
        }
        Kind.FREE -> Workout(kind, emptyList())
    }
}

fun plan(goal: Goal, week: Int): List<Workout> {
    fun x(n: Int, k: Kind) = List(n) { workout(k, week, goal) }
    return when (goal) {
        Goal.START -> x(3, Kind.SLOW)
        Goal.ENDURANCE -> x(3, Kind.SLOW) + x(1, Kind.LONG)
        Goal.SPEED -> x(2, Kind.SLOW) + x(1, Kind.TEMPO) + x(1, Kind.INTERVAL)
        Goal.FIT -> x(3, Kind.SLOW) + x(1, Kind.INTERVAL)
    }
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

/** Amacın seçildiği haftanın pazartesisinden bu yana kaçıncı hafta (1'den başlar) */
fun weekNumber(startMonday: LocalDate, today: LocalDate) =
    ((mondayOf(today).toEpochDay() - startMonday.toEpochDay()) / 7 + 1).toInt().coerceAtLeast(1)
