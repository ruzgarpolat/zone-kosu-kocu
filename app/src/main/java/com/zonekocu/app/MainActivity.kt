package com.zonekocu.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ambientObserver)
        setContent { MaterialTheme { App(ambient) } }
    }
}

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
private fun km(m: Double) = String.format(Locale("tr"), "%.2f km", m / 1000)
private fun pace(sec: Int) = if (sec <= 0 || sec > 20 * 60) "--:-- /km" else "%d:%02d /km".format(sec / 60, sec % 60)

@Composable
fun App(ambient: MutableState<Boolean>) {
    val ctx = LocalContext.current
    val run by RunService.ui.collectAsState()
    var profile by remember { mutableStateOf(Prefs.profile(ctx)) }
    var goal by remember { mutableStateOf(Prefs.goal(ctx)) }
    var screen by remember { mutableStateOf(if (goal == null) "goal" else "home") }
    var pending by remember { mutableStateOf<Workout?>(null) }
    var runsVersion by remember { mutableIntStateOf(0) } // koşu bitince planı yeniden hesapla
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

    when {
        run.running -> RunScreen(run, profile, ambient.value)
        run.summary != null -> SummaryScreen(run.summary!!) {
            RunService.ui.value = RunService.Ui()
            runsVersion++
        }
        screen == "goal" -> GoalScreen {
            Prefs.setGoal(ctx, it)
            goal = it
            screen = if (Prefs.hrSet(ctx)) "home" else "hr"
        }
        screen == "hr" -> SettingsScreen(profile, Prefs.age(ctx)) { p, age ->
            Prefs.save(ctx, p, age)
            profile = p
            screen = "home"
        }
        else -> {
            val g = goal ?: Goal.START
            val week = weekNumber(Prefs.startMonday(ctx), LocalDate.now())
            val runs = remember(runsVersion) { Prefs.runs(ctx) }
            HomeScreen(
                goal = g,
                week = week,
                runs = runs,
                p = profile,
                onStart = {
                    pending = it
                    ask.launch(perms)
                },
                onGoal = { screen = "goal" },
                onHr = { screen = "hr" },
            )
        }
    }
}

@Composable
fun GoalScreen(onPick: (Goal) -> Unit) {
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Amacın ne?", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        items(Goal.entries) { g ->
            Chip(
                onClick = { onPick(g) },
                label = { Text(g.title) },
                secondaryLabel = { Text(g.desc) },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun HomeScreen(
    goal: Goal,
    week: Int,
    runs: List<RunRecord>,
    p: HrProfile,
    onStart: (Workout) -> Unit,
    onGoal: () -> Unit,
    onHr: () -> Unit,
) {
    val items = plan(goal, week)
    val monday = mondayOf(LocalDate.now()).toEpochDay()
    val doneKinds = runs.filter { it.day >= monday && it.ms >= 10 * 60_000 && it.kind != Kind.FREE }.map { it.kind }
    val done = doneFlags(items, doneKinds)
    // Önce yapılmamışlar; ilki "sıradaki"
    val order = items.indices.sortedBy { done[it] }
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Hafta $week · ${done.count { it }}/${items.size}", fontWeight = FontWeight.Bold)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    done.sortedDescending().forEach { d ->
                        Box(
                            Modifier.size(width = 18.dp, height = 5.dp)
                                .background(if (d) ZONE_COLORS[2] else Color(0xFF3A3A3A), RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }
        }
        items(order) { i ->
            val w = items[i]
            val d = done[i]
            Chip(
                onClick = { onStart(w) },
                icon = { Check(d) },
                label = { Text(w.kind.title) },
                secondaryLabel = { Text(w.subtitle + if (w.kind == Kind.SLOW || w.kind == Kind.LONG) " · ${p.low(2)}–${p.high(2)}" else "") },
                colors = if (d) ChipDefaults.secondaryChipColors() else ChipDefaults.chipColors(
                    backgroundColor = ZONE_COLORS[w.mainZone],
                    contentColor = Color.Black,
                    secondaryContentColor = Color.Black,
                    iconColor = Color.Black,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Chip(
                onClick = { onStart(workout(Kind.FREE, week)) },
                label = { Text(Kind.FREE.title) },
                secondaryLabel = { Text("Uyarısız, sadece kayıt") },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        runs.lastOrNull()?.let { r ->
            item {
                Text(
                    "Son: ${r.kind.title} · ${mmss(r.ms)}" + if (r.kind != Kind.FREE) " · %${r.pctTarget} hedefte" else "",
                    fontSize = 12.sp,
                    color = Color(0xFFB3B3B3),
                    textAlign = TextAlign.Center,
                )
            }
        }
        item {
            Chip(
                onClick = onGoal,
                label = { Text("Amacım") },
                secondaryLabel = { Text(goal.title) },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Chip(
                onClick = onHr,
                label = { Text("Nabız ayarları") },
                secondaryLabel = { Text("Maks ${p.max} · Dinlenme ${p.rest}") },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Plandaki maddenin yanındaki tik */
@Composable
fun Check(done: Boolean) {
    Box(
        Modifier.size(22.dp).clip(CircleShape)
            .then(if (done) Modifier.background(ZONE_COLORS[2]) else Modifier.border(2.dp, Color.Black, CircleShape))
            .semantics { contentDescription = if (done) "Bu hafta yapıldı" else "Yapılmadı" },
        contentAlignment = Alignment.Center,
    ) { if (done) Text("✓", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RunScreen(run: RunService.Ui, p: HrProfile, ambient: Boolean) {
    val ctx = LocalContext.current
    val step = run.workout?.steps?.getOrNull(run.step)
    val time = mmss(run.activeMs)

    if (ambient) {
        // Düşük güç: siyah zemin, ince yazı, renk yok
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(if (run.zone == 0) "zone altı" else "Zone ${run.zone}", color = Color.Gray, fontSize = 16.sp)
            Text(if (run.hr == 0) "--" else "${run.hr}", color = Color.White, fontSize = 52.sp)
            Text("$time · ${km(run.meters)}", color = Color.Gray, fontSize = 14.sp)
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
    val bg = if (run.paused) Color(0xFF2C2C2C) else ALERT_BG[run.cue] ?: Color.Black
    val target = run.target
    Box(Modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) {
        Dial(p, run.hr, target, Modifier.fillMaxSize().padding(3.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    run.paused -> "Duraklatıldı"
                    run.noContact -> "Saati sıkılaştır"
                    run.hr == 0 -> "Nabız aranıyor…"
                    run.cue == Cue.SLOW_DOWN -> "Yavaşla"
                    run.cue == Cue.SPEED_UP -> "Hızlan"
                    run.zone == 0 -> "Zone altı"
                    else -> "Zone ${run.zone} · ${ZONE_NAMES[run.zone]}"
                },
                color = when (run.cue) {
                    Cue.SLOW_DOWN -> Color(0xFFF09595)
                    Cue.SPEED_UP -> Color(0xFF85B7EB)
                    else -> ZONE_COLORS[run.zone]
                },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )
            Text(if (run.hr == 0) "--" else "${run.hr}", fontSize = 46.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(
                when {
                    hint -> "Bitirmek için basılı tut"
                    run.done -> "Antrenman tamam"
                    step != null && run.workout!!.steps.size > 1 -> "${step.label} · ${mmss(run.stepLeftMs)}"
                    target > 0 -> "hedef ${p.low(target)}–${p.high(target)}"
                    else -> "serbest"
                },
                fontSize = 12.sp,
                color = Color(0xFFD1D1D1),
            )
            Text("$time · ${km(run.meters)}", fontSize = 14.sp, color = Color.White)
            Text(pace(run.paceSec), fontSize = 12.sp, color = Color(0xFFB3B3B3))
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF3A3A3A)).then(modifier)
            .size(width = 58.dp, height = 30.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 11.sp, color = Color.White) }
}

/** Kenarda 5 zone dilimi (270°), hedef kalın, nabız bir ibreyle */
@Composable
fun Dial(p: HrProfile, hr: Int, target: Int, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 7.dp.toPx()
        val thick = 11.dp.toPx()
        val r = size.minDimension / 2 - thick
        val topLeft = Offset(center.x - r, center.y - r)
        val arc = Size(r * 2, r * 2)
        for (z in 1..5) {
            val on = z == target
            drawArc(
                color = ZONE_COLORS[z].copy(alpha = if (on || target == 0) 1f else 0.35f),
                startAngle = 135f + (z - 1) * 54f + 1.5f,
                sweepAngle = 51f,
                useCenter = false,
                topLeft = topLeft,
                size = arc,
                style = Stroke(if (on) thick else stroke),
            )
        }
        if (hr > 0) {
            val a = Math.toRadians(135.0 + 270.0 * p.dial(hr))
            val c = Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat())
            drawCircle(Color.Black, radius = 9.dp.toPx(), center = c)
            drawCircle(Color.White, radius = 6.dp.toPx(), center = c)
        }
    }
}

@Composable
fun SummaryScreen(r: RunRecord, onDone: () -> Unit) {
    val total = r.zoneMs.sum().coerceAtLeast(1)
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "${r.kind.title} · ${mmss(r.ms)}" + if (r.meters > 50) " · ${km(r.meters)}" else "",
                fontSize = 12.sp,
                color = Color(0xFFB3B3B3),
                textAlign = TextAlign.Center,
            )
        }
        if (r.kind != Kind.FREE) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("%${r.pctTarget}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = ZONE_COLORS[2])
                    Text("hedef zone'da", fontSize = 12.sp)
                }
            }
        }
        items((1..5).toList() + listOf(0)) { z ->
            val ms = r.zoneMs.getOrElse(z) { 0L }
            if (z == 0 && ms == 0L) return@items
            Row(Modifier.fillMaxWidth(0.85f), verticalAlignment = Alignment.CenterVertically) {
                Text(if (z == 0) "Altı" else "Z$z", fontSize = 11.sp, color = Color(0xFFB3B3B3), modifier = Modifier.width(28.dp))
                Box(Modifier.weight(1f)) {
                    Box(
                        Modifier.fillMaxWidth((ms.toFloat() / total).coerceAtLeast(0.02f)).height(9.dp)
                            .background(ZONE_COLORS[z], RoundedCornerShape(3.dp)),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(mmss(ms), fontSize = 11.sp, modifier = Modifier.width(38.dp), textAlign = TextAlign.End)
            }
        }
        item {
            Text(
                "ort. ${r.avgHr} · maks ${r.maxHr} bpm" +
                    if (r.meters > 200) "\nort. tempo ${pace((r.ms / 1000 / (r.meters / 1000)).roundToInt())}" else "",
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
        }
        item { Chip(onClick = onDone, label = { Text("Tamam") }, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
fun SettingsScreen(start: HrProfile, startAge: Int, onSave: (HrProfile, Int) -> Unit) {
    var p by remember { mutableStateOf(start) }
    var age by remember { mutableIntStateOf(startAge) }
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Nabız ayarları", fontWeight = FontWeight.Bold) }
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
            Text(
                "Zone 2: ${p.low(2)}–${p.high(2)}\nDinlenme nabzını Samsung Health'te görebilirsin",
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
        }
        item { Chip(onClick = { onSave(p, age) }, label = { Text("Kaydet") }, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
fun NumberRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { onChange(value - 1) },
                modifier = Modifier.size(ButtonDefaults.SmallButtonSize).semantics { contentDescription = "$label azalt" },
            ) { Text("−") }
            Text("$value", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Button(
                onClick = { onChange(value + 1) },
                modifier = Modifier.size(ButtonDefaults.SmallButtonSize).semantics { contentDescription = "$label artır" },
            ) { Text("+") }
        }
    }
}
