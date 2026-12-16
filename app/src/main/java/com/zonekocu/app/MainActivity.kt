package com.zonekocu.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

private val ZONE_COLORS = listOf(
    Color(0xFF9AA4B1), // zone altı / serbest
    Color(0xFF4A90FF),
    Color(0xFF2ECC71),
    Color(0xFFFFC107),
    Color(0xFFFF8A3D),
    Color(0xFFFF4D4D),
)

private fun mmss(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
fun App() {
    val ctx = LocalContext.current
    val run by RunService.ui.collectAsState()
    var profile by remember { mutableStateOf(Prefs.profile(ctx)) }
    var settings by remember { mutableStateOf(false) }
    var pendingTarget by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.BODY_SENSORS] == true) RunService.start(ctx, pendingTarget)
    }
    val perms = buildList {
        add(Manifest.permission.BODY_SENSORS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    when {
        run.running -> RunScreen(run, profile)
        run.stats != null -> SummaryScreen(run) { RunService.ui.value = RunService.Ui() }
        settings -> SettingsScreen(profile) {
            profile = it
            Prefs.save(ctx, it)
            settings = false
        }
        else -> HomeScreen(profile, onStart = {
            pendingTarget = it
            ask.launch(perms)
        }, onSettings = { settings = true })
    }
}

@Composable
fun HomeScreen(p: HrProfile, onStart: (Int) -> Unit, onSettings: () -> Unit) {
    val runs = listOf(2 to "Slow run", 3 to "Tempo", 4 to "Eşik", 0 to "Serbest")
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Zone Koçu", fontWeight = FontWeight.Bold) }
        items(runs) { (zone, name) ->
            Chip(
                onClick = { onStart(zone) },
                label = { Text(name) },
                secondaryLabel = { Text(if (zone == 0) "Uyarısız" else "Zone $zone · ${p.low(zone)}–${p.high(zone)}") },
                colors = ChipDefaults.chipColors(
                    backgroundColor = ZONE_COLORS[zone],
                    contentColor = Color.Black,
                    secondaryContentColor = Color.Black,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Chip(
                onClick = onSettings,
                label = { Text("Nabız ayarları") },
                secondaryLabel = { Text("Maks ${p.max} · Dinlenme ${p.rest}") },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun RunScreen(run: RunService.Ui, p: HrProfile) {
    val ctx = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val color = ZONE_COLORS[run.zone]
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = ((run.hr - p.rest).toFloat() / (p.max - p.rest)).coerceIn(0f, 1f),
            modifier = Modifier.fillMaxSize(),
            indicatorColor = color,
            strokeWidth = 10.dp,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    run.noContact -> "Saati sıkılaştır"
                    run.hr == 0 -> "Nabız aranıyor…"
                    run.zone == 0 -> "Zone altı"
                    else -> "ZONE ${run.zone}"
                },
                color = color,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
            Text(if (run.hr == 0) "--" else "${run.hr}", fontSize = 52.sp, fontWeight = FontWeight.Bold)
            Text(
                if (run.target == 0) "Serbest" else "Hedef Z${run.target} · ${p.low(run.target)}–${p.high(run.target)}",
                fontSize = 13.sp,
            )
            Text(mmss(now - run.startedAt), fontSize = 15.sp)
            Button(
                onClick = { RunService.stop(ctx) },
                colors = ButtonDefaults.secondaryButtonColors(),
                modifier = Modifier.padding(top = 4.dp).size(ButtonDefaults.SmallButtonSize),
            ) { Text("Bitir", fontSize = 11.sp) }
        }
    }
}

@Composable
fun SummaryScreen(run: RunService.Ui, onDone: () -> Unit) {
    val s = run.stats!!
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Koşu bitti", fontWeight = FontWeight.Bold) }
        item { Text("${mmss(run.endedAt - run.startedAt)} · ort. ${s.avgHr} bpm") }
        if (run.target > 0) {
            item {
                Text(
                    "Hedefte: %${s.percentIn(run.target)}",
                    color = ZONE_COLORS[run.target],
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
            }
        }
        items((5 downTo 0).toList()) { z ->
            Text(
                "${if (z == 0) "Altı" else "Z$z"}  ${mmss(s.msInZone[z])}  %${s.percentIn(z)}",
                color = ZONE_COLORS[z],
            )
        }
        item { Chip(onClick = onDone, label = { Text("Tamam") }, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
fun SettingsScreen(start: HrProfile, onSave: (HrProfile) -> Unit) {
    var p by remember { mutableStateOf(start) }
    ScalingLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Nabız ayarları", fontWeight = FontWeight.Bold) }
        item { NumberRow("Maks nabız", p.max) { p = p.copy(max = it.coerceIn(p.rest + 40, 230)) } }
        item { NumberRow("Dinlenme nabzı", p.rest) { p = p.copy(rest = it.coerceIn(30, p.max - 40)) } }
        item {
            Text(
                "Zone 2: ${p.low(2)}–${p.high(2)}\nBilmiyorsan maks ≈ 208 − 0,7 × yaş",
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
        }
        item { Chip(onClick = { onSave(p) }, label = { Text("Kaydet") }, modifier = Modifier.fillMaxWidth()) }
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
