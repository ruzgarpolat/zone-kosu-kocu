package com.zonekocu.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Bitmiş bir koşu: özet ekranı ve haftalık plan tikleri için */
data class RunRecord(
    val day: Long, // epochDay
    val kind: Kind,
    val ms: Long,
    val meters: Double,
    val avgHr: Int,
    val maxHr: Int,
    val pctTarget: Int,
    val zoneMs: List<Long>,
)

/** Koşu boyunca nabzı ve konumu okur, uyarır; ekran kapansa da çalışsın diye ön plan servisi. */
class RunService : Service(), SensorEventListener, LocationListener {

    data class Ui(
        val running: Boolean = false,
        val paused: Boolean = false,
        val workout: Workout? = null,
        val step: Int = 0,
        val stepLeftMs: Long = 0,
        val done: Boolean = false, // tüm aşamalar bitti, koşu serbest devam ediyor
        val hr: Int = 0,
        val zone: Int = 0,
        val cue: Cue = Cue.NONE,
        val activeMs: Long = 0,
        val meters: Double = 0.0,
        val paceSec: Int = 0, // km başına saniye; 0: bilinmiyor
        val noContact: Boolean = false,
        val summary: RunRecord? = null,
    ) {
        /** Şu anki hedef zone; serbest koşuda 0 */
        val target get() = workout?.steps?.let { it.getOrNull(step.coerceAtMost(it.size - 1))?.zone } ?: 0
    }

    companion object {
        val ui = MutableStateFlow(Ui())
        private var next: Workout? = null

        fun start(ctx: Context, w: Workout) {
            next = w
            ctx.startForegroundService(Intent(ctx, RunService::class.java))
        }

        fun togglePause(ctx: Context) = ctx.startService(Intent(ctx, RunService::class.java).setAction("pause"))

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, RunService::class.java))

        // Uzun ×3: yavaşla. Kısa ×2: hızlan. Orta ×3: yeni aşama. Tek uzun: antrenman bitti.
        private val SLOW_DOWN = longArrayOf(0, 500, 200, 500, 200, 500)
        private val SPEED_UP = longArrayOf(0, 120, 120, 120)
        private val STEP = longArrayOf(0, 250, 150, 250, 150, 250)
        private val DONE = longArrayOf(0, 900)
    }

    private var started = false
    private lateinit var profile: HrProfile
    private lateinit var workout: Workout
    private var alerter: ZoneAlerter? = null
    private val stats = RunStats()
    private var wakeLock: PowerManager.WakeLock? = null
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }
    private val handler = Handler(Looper.getMainLooper())

    private var activeBefore = 0L // duraklatmalardan önce biriken süre
    private var resumedAt = 0L
    private var paused = false
    private var step = 0
    private var meters = 0.0
    private var lastLoc: Location? = null
    private var speed = 0.0 // m/sn, yumuşatılmış
    private var kmDone = false
    private val startedAt = java.time.Instant.now()
    private val hrSamples = mutableListOf<Pair<java.time.Instant, Int>>() // Health Connect için, ~5 sn'de bir
    private var lastSample = 0L

    private val tick = object : Runnable {
        override fun run() {
            advance()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?) = null

    private fun activeMs() = activeBefore + if (paused) 0 else SystemClock.elapsedRealtime() - resumedAt

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "pause") {
            if (started) togglePause()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        started = true
        workout = next ?: Workout(Kind.FREE, emptyList())
        profile = Prefs.profile(this)
        alerter = alerterFor(0)

        val gps = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val channel = "run"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "Koşu", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("${workout.kind.title} sürüyor")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or
            (if (gps) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        ServiceCompat.startForeground(this, 1, notification, type)

        val sensor = sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sensor == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        if (gps) locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        // Ekran kapalıyken işlemci uyumasın; aksi halde ölçümler gecikir ve uyarı geç gelir
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zonekocu:run")
            .apply { acquire(5 * 60 * 60 * 1000L) }

        resumedAt = SystemClock.elapsedRealtime()
        ui.value = Ui(running = true, workout = workout)
        handler.post(tick)
        return START_NOT_STICKY
    }

    private fun alerterFor(i: Int): ZoneAlerter? {
        val z = workout.steps.getOrNull(i)?.zone ?: return null
        return ZoneAlerter(profile.low(z), profile.high(z), graceMs = if (i == 0) 0 else 45_000)
    }

    private fun togglePause() {
        val now = SystemClock.elapsedRealtime()
        if (paused) {
            resumedAt = now
        } else {
            activeBefore += now - resumedAt
            stats.pause()
            lastLoc = null // duraklarken yürünen yol sayılmasın
        }
        paused = !paused
        advance()
    }

    /** Aşama geçişleri ve ekranın saniyelik güncellemesi */
    private fun advance() {
        val active = activeMs()
        val steps = workout.steps
        var end = 0L
        var idx = steps.size
        for ((i, s) in steps.withIndex()) {
            end = if (s.minutes == 0) Long.MAX_VALUE else end + s.minutes * 60_000L // 0 dk: süresiz
            if (active < end) {
                idx = i
                break
            }
        }
        if (idx != step && !paused) {
            if (idx >= steps.size) {
                buzz(DONE) // son aşamanın uyarıcısı kalır: koşmaya devam edersen yine izler
            } else {
                alerter = alerterFor(idx)
                buzz(STEP)
            }
            step = idx
        }
        val goal = workout.km
        if (goal != null && !kmDone && meters >= goal * 1000) {
            kmDone = true
            buzz(DONE)
        }
        ui.value = ui.value.copy(
            paused = paused,
            step = step,
            done = kmDone || (steps.isNotEmpty() && step >= steps.size),
            stepLeftMs = (end - active).coerceAtLeast(0),
            activeMs = active,
            meters = meters,
            paceSec = if (speed > 0.8) (1000 / speed).toInt() else 0,
            cue = if (paused) Cue.NONE else alerter?.showing ?: Cue.NONE,
        )
    }

    override fun onSensorChanged(e: SensorEvent) {
        val hr = e.values[0].toInt()
        if (hr <= 0 || e.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT) {
            ui.value = ui.value.copy(noContact = true)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastSample >= 5000) {
            hrSamples += java.time.Instant.now() to hr
            lastSample = now
        }
        val zone = profile.zoneOf(hr)
        if (!paused) {
            val target = ui.value.target
            stats.add(hr, zone, now, inTarget = target > 0 && zone == target)
            when (alerter?.update(hr, now)) {
                Cue.SLOW_DOWN -> buzz(SLOW_DOWN)
                Cue.SPEED_UP -> buzz(SPEED_UP)
                else -> {}
            }
        }
        ui.value = ui.value.copy(hr = hr, zone = zone, noContact = false, cue = if (paused) Cue.NONE else alerter?.showing ?: Cue.NONE)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onLocationChanged(l: Location) {
        if (paused || l.accuracy > 25) return // kötü fix mesafeyi şişirir
        lastLoc?.let { meters += it.distanceTo(l) }
        lastLoc = l
        if (l.hasSpeed()) speed = if (speed == 0.0) l.speed.toDouble() else speed * 0.7 + l.speed * 0.3
    }

    // Alarm türü: sessiz mod ve "rahatsız etme" açıkken de titresin
    @Suppress("DEPRECATION")
    private fun buzz(pattern: LongArray) = vibrator.vibrate(
        VibrationEffect.createWaveform(pattern, -1),
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
    )

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        sensors.unregisterListener(this)
        locations.removeUpdates(this)
        wakeLock?.takeIf { it.isHeld }?.release()
        if (started) {
            val r = RunRecord(
                day = LocalDate.now().toEpochDay(),
                kind = workout.kind,
                ms = activeMs(),
                meters = meters,
                avgHr = stats.avgHr,
                maxHr = stats.maxHr,
                pctTarget = stats.percentInTarget,
                zoneMs = stats.msInZone.toList(),
            )
            if (r.ms >= 60_000) { // yanlışlıkla başlatılanlar geçmişi kirletmesin
                Prefs.addRun(this, r)
                val end = java.time.Instant.now()
                val title = "Zone Koçu · ${workout.kind.title}"
                HealthWrite.save(this, title, startedAt, end, meters, hrSamples.toList())
                PhoneSync.send(this, title, startedAt, end, meters, hrSamples.toList(), r.zoneMs)
            }
            ui.value = ui.value.copy(running = false, summary = r)
        }
        super.onDestroy()
    }
}

object Prefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("zonekocu", Context.MODE_PRIVATE)

    fun profile(ctx: Context) = prefs(ctx).let { HrProfile(it.getInt("max", 190), it.getInt("rest", 60)) }

    fun age(ctx: Context) = prefs(ctx).getInt("age", 30)

    fun save(ctx: Context, p: HrProfile, age: Int) =
        prefs(ctx).edit().putInt("max", p.max).putInt("rest", p.rest).putInt("age", age).putBoolean("hrSet", true).apply()

    fun hrSet(ctx: Context) = prefs(ctx).getBoolean("hrSet", false)

    fun runner(ctx: Context): Runner? = prefs(ctx).let {
        if (!it.contains("days")) return null
        Runner(
            easyKm = it.getFloat("easy", 0f).toDouble(),
            maxKm = it.getFloat("maxKm", 0f).toDouble(),
            days = it.getInt("days", 3),
            targetKm = it.getFloat("target", -1f).toDouble().takeIf { t -> t > 0 },
            months = it.getInt("months", 3),
        )
    }

    fun watchOthers(ctx: Context) = prefs(ctx).getBoolean("watchOthers", false)

    fun setWatchOthers(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("watchOthers", on).apply()

    fun startMonday(ctx: Context): LocalDate = LocalDate.ofEpochDay(prefs(ctx).getLong("start", 0))

    /** Yeni hedef: rota bu haftanın pazartesisinden başlar */
    fun setRunner(ctx: Context, r: Runner) = prefs(ctx).edit()
        .putFloat("easy", r.easyKm.toFloat())
        .putFloat("maxKm", r.maxKm.toFloat())
        .putInt("days", r.days)
        .putFloat("target", (r.targetKm ?: -1.0).toFloat())
        .putInt("months", r.months)
        .putLong("start", mondayOf(LocalDate.now()).toEpochDay())
        .apply()

    fun runs(ctx: Context): List<RunRecord> = runCatching {
        val a = JSONArray(prefs(ctx).getString("runs", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val z = o.getJSONArray("z")
            RunRecord(
                o.getLong("d"), Kind.valueOf(o.getString("k")), o.getLong("ms"), o.getDouble("m"),
                o.getInt("hr"), o.getInt("mx"), o.getInt("p"), (0 until z.length()).map { z.getLong(it) },
            )
        }
    }.getOrDefault(emptyList())

    fun addRun(ctx: Context, r: RunRecord) {
        val all = (runs(ctx) + r).takeLast(200)
        val a = JSONArray()
        all.forEach {
            a.put(
                JSONObject().put("d", it.day).put("k", it.kind.name).put("ms", it.ms).put("m", it.meters)
                    .put("hr", it.avgHr).put("mx", it.maxHr).put("p", it.pctTarget).put("z", JSONArray(it.zoneMs)),
            )
        }
        prefs(ctx).edit().putString("runs", a.toString()).apply()
    }
}
