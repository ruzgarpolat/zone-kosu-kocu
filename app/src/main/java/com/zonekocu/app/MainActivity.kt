package com.zonekocu.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private val ambient = mutableStateOf(false)

    // Koşarken bilek inince ekran saat kadranına dönmesin; düşük güçlü sade görünümde kalsın
    private val ambientObserver = AmbientLifecycleObserver(
        this,
        object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                ambient.value = true
            }

            override fun onExitAmbient() {
                ambient.value = false
            }

            override fun onUpdateAmbient() {}
        },
    )

    private val quickstart = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ambientObserver)
        quickstart.value = intent?.getBooleanExtra("quickstart", false) == true
        setContent { MaterialTheme { App(ambient, quickstart) } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("quickstart", false)) quickstart.value = true
    }
}

// Sade: siyah zemin, beyaz yazı, gri ikincil; renk sadece zone'u anlatırken
private val GRAY = Color(0xFF9A9A9A)
private val DIM = Color(0xFF5E5E5E)
private val LINE = Color(0xFF262626)
private val ZONE_COLORS = listOf(
    Color(0xFF9AA4B1), // zone altı / serbest
    Color(0xFF378ADD),
    Color(0xFF1D9E75),
    Color(0xFFEF9F27),
    Color(0xFFD85A30),
    Color(0xFFE24B4A),
)
private val ALERT_BG = mapOf(Cue.SLOW_DOWN to Color(0xFF501313), Cue.SPEED_UP to Color(0xFF042C53))

private fun mmss(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
private fun km2(m: Double) = String.format(Locale("tr"), "%.2f", m / 1000)
private fun pace(sec: Int) = if (sec <= 0 || sec > 20 * 60) "--:--" else "%d:%02d".format(sec / 60, sec % 60)

@Composable
fun App(ambient: MutableState<Boolean>, quickstart: MutableState<Boolean>) {
    val ctx = LocalContext.current
    val run by RunService.ui.collectAsState()
    var profile by remember { mutableStateOf(Prefs.profile(ctx)) }
    var runner by remember { mutableStateOf(Prefs.runner(ctx)) }
    var screen by remember { mutableStateOf(if (runner == null) "setup" else "home") }
    var pending by remember { mutableStateOf<Workout?>(null) }
    var runsVersion by remember { mutableIntStateOf(0) } // koşu bitince tikleri yeniden hesapla
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val w = pending
        if (granted[Manifest.permission.BODY_SENSORS] == true && w != null) RunService.start(ctx, w)
    }
    val perms = buildList {
        add(Manifest.permission.BODY_SENSORS)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val start: (Workout) -> Unit = {
        pending = it
        ask.launch(perms)
    }
    val r = runner

    LaunchedEffect(quickstart.value) {
        if (!quickstart.value) return@LaunchedEffect
        quickstart.value = false
        if (!run.running) {
            start(r?.let { nextWorkout(it, weekNumber(Prefs.startMonday(ctx), LocalDate.now()), Prefs.runs(ctx)) } ?: workout(Kind.FREE, 1))
        }
    }

    BackHandler(enabled = !run.running && run.summary == null && screen != "home" && r != null) { screen = "home" }

    when {
        run.running -> RunScreen(run, profile, ambient.value)
        run.summary != null -> SummaryScreen(run.summary!!) {
            RunService.ui.value = RunService.Ui()
            runsVersion++
        }
        screen == "setup" || r == null -> SetupScreen {
            Prefs.setRunner(ctx, it)
            runner = it
            screen = if (Prefs.hrSet(ctx)) "home" else "hr"
        }
        screen == "hr" -> SettingsScreen(profile, Prefs.age(ctx)) { p, age ->
            Prefs.save(ctx, p, age)
            profile = p
            screen = "home"
        }
        screen == "route" -> RouteScreen(r!!, route(r), weekNumber(Prefs.startMonday(ctx), LocalDate.now()))
        else -> {
            val runs = remember(runsVersion) { Prefs.runs(ctx) }
            HomeScreen(
                r = r!!,
                links = { Links() },
                week = weekNumber(Prefs.startMonday(ctx), LocalDate.now()),
                runs = runs,
                p = profile,
                onStart = start,
                go = { screen = it },
            )
        }
    }
}

// ---------- Ortak parçalar ----------

/** Tek belirgin eylem: beyaz hap, siyah kalın yazı */
@Composable
fun PrimaryPill(text: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color.White)
            .clickable(onClick = onClick).padding(horizontal = 28.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

/** Düz liste satırı: kart yok, altında ince çizgi */
@Composable
fun ListRow(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) Text(subtitle, color = GRAY, fontSize = 12.sp)
            }
            trailing?.invoke()
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(LINE))
    }
}

@Composable
fun Label(text: String, size: TextUnit = 12.sp, color: Color = GRAY) =
    Text(text, color = color, fontSize = size, textAlign = TextAlign.Center)

@Composable
fun Big(text: String, size: TextUnit, color: Color = Color.White) =
    Text(text, color = color, fontSize = size, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, lineHeight = size)

/** Haftalık tikler: dolu beyaz = yapıldı */
@Composable
fun Ticks(done: Int, total: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.semantics { contentDescription = "$total koşudan $done yapıldı" },
    ) {
        repeat(total) { i ->
            Box(
                Modifier.size(9.dp).clip(CircleShape)
                    .then(if (i < done) Modifier.background(Color.White) else Modifier.border(1.5.dp, DIM, CircleShape)),
            )
        }
    }
}

// ---------- Sorular ----------

@Composable
fun SetupScreen(onDone: (Runner) -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var easy by remember { mutableDoubleStateOf(0.0) }
    var max by remember { mutableDoubleStateOf(0.0) }
    var days by remember { mutableIntStateOf(3) }
    var target by remember { mutableStateOf<Double?>(null) }
    var months by remember { mutableIntStateOf(3) }
    BackHandler(enabled = step > 0) { step = if (step == 5 && target == null) 3 else step - 1 }

    when (step) {
        0 -> Question("Aralıksız, rahat kaç km koşabiliyorsun?", listOf(
            "Henüz koşamıyorum" to 0.0, "1–2 km" to 1.5, "3–5 km" to 4.0, "5–10 km" to 7.0, "10 km üstü" to 12.0,
        )) { easy = it; step = 1 }
        1 -> Question("Kendini zorlasan en fazla kaç km?", listOf(
            "1–2 km" to 1.5, "3–5 km" to 4.0, "5–10 km" to 7.0, "10–15 km" to 12.0, "20 km üstü" to 21.0,
        ).filter { it.second >= easy }) { max = it; step = 2 }
        2 -> Question("Haftada kaç gün koşabilirsin?", (2..5).map { "$it gün" to it }) { days = it; step = 3 }
        3 -> Question("Hedefin ne?", listOf(
            "5 km" to 5.0, "10 km" to 10.0, "Yarı maraton · 21,1 km" to 21.1, "Maraton · 42,2 km" to 42.2,
            "Mesafe yok, formda kalmak" to -1.0,
        )) {
            target = it.takeIf { t -> t > 0 }
            step = if (target == null) 5 else 4
        }
        4 -> Question("Kaç ay içinde?", listOf(1, 2, 3, 4, 6, 9, 12).map { "$it ay" to it }) { months = it; step = 5 }
        else -> RouteResult(Runner(easy, max, days, target, months), onDone) { step = 3 }
    }
}

@Composable
fun <T> Question(title: String, options: List<Pair<String, T>>, onPick: (T) -> Unit) {
    ScalingLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 24.dp)) {
        item { Big(title, 17.sp) }
        items(options) { (label, value) -> ListRow(label) { onPick(value) } }
    }
}

@Composable
fun RouteResult(r: Runner, onDone: (Runner) -> Unit, onBackToGoal: () -> Unit) {
    val rt = route(r)
    val alt = if (rt.feasible) null else reachableTarget(r)
    ScalingLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 24.dp)) {
        if (rt.feasible) {
            item { Label(if (r.targetKm == null) "Formda kal" else "${fmtKm(r.targetKm)} km hedefi") }
            item { Big("${rt.weeks.size} hafta", 34.sp) }
            item {
                Label(
                    "Uzun koşu ${fmtKm(rt.weeks.first().longKm)} → ${fmtKm(rt.weeks.maxOf { it.longKm })} km\nHaftada ${r.days} gün",
                    13.sp,
                )
            }
            item { PrimaryPill("Başla") { onDone(r) } }
        } else {
            item { Big("Bu süre kısa", 22.sp) }
            item {
                Label(
                    "${fmtKm(r.targetKm!!)} km için ${r.months} ay sakatlık riski taşır. En az ${rt.monthsNeeded} ay öneririm.",
                    13.sp,
                )
            }
            item { PrimaryPill("${rt.monthsNeeded} ay yap") { onDone(r.copy(months = rt.monthsNeeded)) } }
            if (alt != null) item { ListRow("${r.months} ayda ${fmtKm(alt)} km", "Bu sürede yetişir") { onDone(r.copy(targetKm = alt)) } }
            item { ListRow("Hedefi değiştir", onClick = onBackToGoal) }
        }
        item {
            Label("Sakatlık ya da sağlık sorunun varsa önce bir uzmana danış.", 11.sp, DIM)
        }
    }
}

// ---------- Ana ekran ----------

@Composable
fun HomeScreen(
    r: Runner,
    links: @Composable () -> Unit,
    week: Int,
    runs: List<RunRecord>,
    p: HrProfile,
    onStart: (Workout) -> Unit,
    go: (String) -> Unit,
) {
    val rt = route(r)
    val finished = week > rt.weeks.size
    val w = rt.weeks[(week - 1).coerceIn(0, rt.weeks.size - 1)]
    val items = weekItems(r, week)
    val done = weekDone(items, runs)
    val next = items.indices.firstOrNull { !done[it] }?.let { items[it] }
    val groups = items.indices.groupBy { items[it].kind }

    ScalingLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 20.dp)) {
        item {
            Label(
                if (finished) "Rota tamamlandı"
                else "Hafta $week/${rt.weeks.size}" + (w.type.label.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
            )
        }
        when {
            finished -> {
                item { Big("Hedefine ulaştın", 22.sp) }
                item { PrimaryPill("Yeni hedef") { go("setup") } }
            }
            next == null -> {
                item { Big("Bu hafta tamam", 22.sp) }
                item { Label("Pazartesi yeni hafta başlıyor", 13.sp) }
            }
            else -> {
                item { Big(next.kind.title, 26.sp) }
                item {
                    Label(next.subtitle + if (next.km != null && next.kind != Kind.RACE) " · ${p.low(2)}–${p.high(2)}" else "", 13.sp)
                }
                item { PrimaryPill("Başla") { onStart(next) } }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
        item { Label("Bu hafta · ${done.count { it }}/${items.size}") }
        items(groups.entries.toList()) { (kind, idx) ->
            val first = items[idx.first()]
            ListRow(kind.title, first.subtitle, trailing = { Ticks(idx.count { done[it] }, idx.size) }) {
                onStart(items[idx.firstOrNull { !done[it] } ?: idx.first()])
            }
        }
        item { ListRow(Kind.FREE.title, "Uyarısız, sadece kayıt") { onStart(workout(Kind.FREE, week)) } }
        item {
            ListRow(
                "Yol haritası",
                (r.targetKm?.let { "${fmtKm(it)} km · " } ?: "Formda kal · ") + "${rt.weeks.size} hafta",
            ) { go("route") }
        }
        item { ListRow("Hedefi değiştir") { go("setup") } }
        item { ListRow("Nabız ayarları", "Maks ${p.max} · Dinlenme ${p.rest}") { go("hr") } }
        item { links() }
        runs.lastOrNull()?.let { last ->
            item {
                Label(
                    "Son: ${last.kind.title} · ${mmss(last.ms)}" + if (last.meters > 50) " · ${km2(last.meters)} km" else "",
                    11.sp,
                    DIM,
                )
            }
        }
    }
}

fun weekItems(r: Runner, week: Int): List<Workout> {
    val rt = route(r)
    return sessions(r, rt.weeks[(week - 1).coerceIn(0, rt.weeks.size - 1)], week)
}

fun weekDone(items: List<Workout>, runs: List<RunRecord>): List<Boolean> {
    val monday = mondayOf(LocalDate.now()).toEpochDay()
    return doneFlags(items, runs.filter { it.day >= monday && it.ms >= 5 * 60_000 && it.kind != Kind.FREE }.map { it.kind })
}

/** Bu haftanın sıradaki koşusu; hafta bittiyse serbest koşu */
fun nextWorkout(r: Runner, week: Int, runs: List<RunRecord>): Workout {
    val items = weekItems(r, week)
    val done = weekDone(items, runs)
    return items.indices.firstOrNull { !done[it] }?.let { items[it] } ?: workout(Kind.FREE, week)
}

/** Health Connect'e kayıt ve başka uygulamada koşu başlayınca haber verme */
@Composable
fun Links() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var hc by remember { mutableStateOf<Boolean?>(null) }
    var watch by remember { mutableStateOf(Prefs.watchOthers(ctx)) }
    LaunchedEffect(Unit) { hc = if (HealthWrite.available(ctx)) HealthWrite.granted(ctx) else null }
    val askHc = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { got ->
        hc = got.containsAll(HealthWrite.PERMS)
    }
    val askActivity = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) {
            ExerciseWatcher.register(ctx)
            Prefs.setWatchOthers(ctx, true)
            watch = true
        }
    }
    Column {
        if (HealthWrite.available(ctx)) {
            ListRow("Health Connect'e kaydet", if (hc == true) "Açık" else "Kapalı · açmak için dokun") {
                if (hc != true) askHc.launch(HealthWrite.PERMS) else scope.launch { hc = HealthWrite.granted(ctx) }
            }
        }
        ListRow("Strava vb. başlayınca haber ver", if (watch) "Açık" else "Kapalı") {
            if (watch) {
                ExerciseWatcher.unregister(ctx)
                Prefs.setWatchOthers(ctx, false)
                watch = false
            } else {
                askActivity.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }
    }
}

// ---------- Yol haritası ----------

@Composable
fun RouteScreen(r: Runner, rt: Route, week: Int) {
    val peak = rt.weeks.maxOf { it.longKm }
    val state = rememberScalingLazyListState(initialCenterItemIndex = (week + 1).coerceAtMost(rt.weeks.size + 1))
    ScalingLazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 20.dp)) {
        item { Big("Yol haritası", 18.sp) }
        item { Label((r.targetKm?.let { "${fmtKm(it)} km hedefi · " } ?: "") + "haftalık uzun koşu", 12.sp) }
        items(rt.weeks.indices.toList()) { i ->
            val wk = rt.weeks[i]
            val now = i + 1 == week
            val color = when {
                now -> Color.White
                i + 1 < week -> DIM
                wk.type == WeekType.RACE -> ZONE_COLORS[3]
                else -> Color(0xFF3A3A3A)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("H${i + 1}", fontSize = 11.sp, color = if (now) Color.White else GRAY, modifier = Modifier.width(30.dp))
                Box(Modifier.weight(1f)) {
                    Box(
                        Modifier.fillMaxWidth((wk.longKm / peak).toFloat().coerceIn(0.05f, 1f)).height(if (now) 8.dp else 6.dp)
                            .background(color, RoundedCornerShape(3.dp)),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    fmtKm(wk.longKm) + (wk.type.label.takeIf { it.isNotEmpty() }?.let { "\n$it" } ?: ""),
                    fontSize = 11.sp,
                    color = if (now) Color.White else GRAY,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(70.dp),
                )
            }
        }
    }
}

// ---------- Koşu ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RunScreen(run: RunService.Ui, p: HrProfile, ambient: Boolean) {
    val ctx = LocalContext.current
    val wo = run.workout
    val time = mmss(run.activeMs)
    val goalKm = wo?.km
    val main = if (goalKm != null) "${km2(run.meters)} / ${fmtKm(goalKm)} km" else time
    val second = if (goalKm != null) "$time · ${pace(run.paceSec)} /km" else "${km2(run.meters)} km · ${pace(run.paceSec)} /km"

    if (ambient) {
        // Düşük güç: siyah zemin, renk yok
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Label(if (run.zone == 0) "zone altı" else "Zone ${run.zone}", 14.sp)
            Text(if (run.hr == 0) "--" else "${run.hr}", color = Color.White, fontSize = 60.sp)
            Label(main, 14.sp)
        }
        return
    }

    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(hint) {
        if (hint) {
            delay(1500)
            hint = false
        }
    }
    val bg = if (run.paused) Color(0xFF1F1F1F) else ALERT_BG[run.cue] ?: Color.Black
    val target = run.target
    val step = wo?.steps?.getOrNull(run.step)
    Box(Modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) {
        Dial(p, run.hr, target, Modifier.fillMaxSize().padding(4.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    run.paused -> "Duraklatıldı"
                    run.noContact -> "Saati sıkılaştır"
                    run.hr == 0 -> "Nabız aranıyor"
                    run.cue == Cue.SLOW_DOWN -> "Yavaşla"
                    run.cue == Cue.SPEED_UP -> "Hızlan"
                    run.zone == 0 -> "Zone altı"
                    else -> "Zone ${run.zone}"
                },
                color = when (run.cue) {
                    Cue.SLOW_DOWN -> Color(0xFFF09595)
                    Cue.SPEED_UP -> Color(0xFF85B7EB)
                    else -> if (run.paused) GRAY else ZONE_COLORS[run.zone]
                },
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            Big(if (run.hr == 0) "--" else "${run.hr}", 58.sp)
            Text(main, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Label(
                when {
                    hint -> "Bitirmek için basılı tut"
                    run.done -> "Hedef tamam · $second"
                    step != null && (wo?.steps?.size ?: 0) > 1 -> "${step.label} · ${mmss(run.stepLeftMs)}"
                    else -> second
                },
                12.sp,
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (run.paused) "Devam" else "Durdur", Modifier.combinedClickable(onClick = { RunService.togglePause(ctx) }))
                Pill(
                    "Bitir",
                    Modifier.combinedClickable(
                        onClickLabel = "Basılı tutunca biter",
                        onClick = { hint = true },
                        onLongClick = { RunService.stop(ctx) },
                    ),
                )
            }
        }
    }
}

@Composable
fun Pill(text: String, modifier: Modifier) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF262626)).then(modifier)
            .size(width = 60.dp, height = 32.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 12.sp, color = Color.White) }
}

/** Kenarda ince 5 zone dilimi (270°), hedef kalın, nabız beyaz nokta */
@Composable
fun Dial(p: HrProfile, hr: Int, target: Int, modifier: Modifier) {
    Canvas(modifier) {
        val thin = 4.dp.toPx()
        val thick = 8.dp.toPx()
        val r = size.minDimension / 2 - thick
        val topLeft = Offset(center.x - r, center.y - r)
        val arc = Size(r * 2, r * 2)
        for (z in 1..5) {
            val on = z == target
            drawArc(
                color = ZONE_COLORS[z].copy(alpha = if (on || target == 0) 1f else 0.3f),
                startAngle = 135f + (z - 1) * 54f + 1.5f,
                sweepAngle = 51f,
                useCenter = false,
                topLeft = topLeft,
                size = arc,
                style = Stroke(if (on) thick else thin),
            )
        }
        if (hr > 0) {
            val a = Math.toRadians(135.0 + 270.0 * p.dial(hr))
            val c = Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat())
            drawCircle(Color.Black, radius = 8.dp.toPx(), center = c)
            drawCircle(Color.White, radius = 5.dp.toPx(), center = c)
        }
    }
}

// ---------- Özet ----------

@Composable
fun SummaryScreen(r: RunRecord, onDone: () -> Unit) {
    val total = r.zoneMs.sum().coerceAtLeast(1)
    val zoned = r.kind != Kind.FREE && r.kind != Kind.RACE
    ScalingLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 20.dp)) {
        item { Label(r.kind.title) }
        item { Big(if (r.meters > 50) "${km2(r.meters)} km" else mmss(r.ms), 32.sp) }
        item {
            Label(
                mmss(r.ms) + if (r.meters > 200) " · ${pace((r.ms / 1000 / (r.meters / 1000)).roundToInt())} /km" else "",
                13.sp,
            )
        }
        if (zoned) item { Text("%${r.pctTarget} hedef zone'da", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        items((1..5).toList()) { z ->
            val ms = r.zoneMs.getOrElse(z) { 0L }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Z$z", fontSize = 11.sp, color = GRAY, modifier = Modifier.width(24.dp))
                Box(Modifier.weight(1f)) {
                    Box(
                        Modifier.fillMaxWidth((ms.toFloat() / total).coerceAtLeast(0.02f)).height(6.dp)
                            .background(ZONE_COLORS[z], RoundedCornerShape(3.dp)),
                    )
                }
                Text(mmss(ms), fontSize = 11.sp, color = GRAY, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
            }
        }
        item { Label("ort. ${r.avgHr} · maks ${r.maxHr} bpm", 12.sp) }
        item { PrimaryPill("Tamam", onDone) }
    }
}

// ---------- Nabız ayarları ----------

@Composable
fun SettingsScreen(start: HrProfile, startAge: Int, onSave: (HrProfile, Int) -> Unit) {
    var p by remember { mutableStateOf(start) }
    var age by remember { mutableIntStateOf(startAge) }
    ScalingLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 20.dp)) {
        item { Big("Nabız ayarları", 17.sp) }
        item {
            NumberRow("Yaş", age) {
                age = it.coerceIn(10, 90)
                // Tanaka formülü: 220 − yaş'tan daha isabetli
                p = p.copy(max = (208 - 0.7 * age).roundToInt().coerceAtLeast(p.rest + 40))
            }
        }
        item { NumberRow("Maks nabız", p.max) { p = p.copy(max = it.coerceIn(p.rest + 40, 230)) } }
        item { NumberRow("Dinlenme nabzı", p.rest) { p = p.copy(rest = it.coerceIn(30, p.max - 40)) } }
        item {
            Label("Zone 2: ${p.low(2)}–${p.high(2)}\nDinlenme nabzı: Samsung Health › Nabız", 12.sp)
        }
        item { PrimaryPill("Kaydet") { onSave(p, age) } }
    }
}

@Composable
fun NumberRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Label(label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { onChange(value - 1) },
                colors = ButtonDefaults.secondaryButtonColors(),
                modifier = Modifier.size(ButtonDefaults.SmallButtonSize).semantics { contentDescription = "$label azalt" },
            ) { Text("−") }
            Big("$value", 26.sp)
            Button(
                onClick = { onChange(value + 1) },
                colors = ButtonDefaults.secondaryButtonColors(),
                modifier = Modifier.size(ButtonDefaults.SmallButtonSize).semantics { contentDescription = "$label artır" },
            ) { Text("+") }
        }
    }
}
