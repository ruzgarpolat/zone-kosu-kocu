package com.zonekocu.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow

/** Koşu boyunca nabzı okur ve uyarır; ekran kapansa da çalışsın diye ön plan servisi. */
class RunService : Service(), SensorEventListener {

    data class Ui(
        val running: Boolean = false,
        val hr: Int = 0,
        val zone: Int = 0,
        val target: Int = 0, // 0: serbest (uyarısız)
        val startedAt: Long = 0,
        val endedAt: Long = 0,
        val noContact: Boolean = false,
        val stats: RunStats? = null, // koşu bitince özet için
    )

    companion object {
        val ui = MutableStateFlow(Ui())

        fun start(ctx: Context, target: Int) =
            ctx.startForegroundService(Intent(ctx, RunService::class.java).putExtra("target", target))

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, RunService::class.java))

        // Uzun ×3: yavaşla. Kısa ×2: hızlan.
        private val SLOW_DOWN = longArrayOf(0, 500, 200, 500, 200, 500)
        private val SPEED_UP = longArrayOf(0, 120, 120, 120)
    }

    private var started = false
    private lateinit var profile: HrProfile
    private var alerter: ZoneAlerter? = null
    private val stats = RunStats()
    private var wakeLock: PowerManager.WakeLock? = null
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (started) return START_NOT_STICKY
        started = true
        val target = intent?.getIntExtra("target", 0) ?: 0
        profile = Prefs.profile(this)
        alerter = if (target in 1..5) ZoneAlerter(profile.low(target), profile.high(target)) else null

        val channel = "run"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "Koşu", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Koşu sürüyor")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        ServiceCompat.startForeground(this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)

        val sensor = sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sensor == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        // Ekran kapalıyken işlemci uyumasın; aksi halde ölçümler gecikir ve uyarı geç gelir
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zonekocu:run")
            .apply { acquire(4 * 60 * 60 * 1000L) }

        ui.value = Ui(running = true, target = target, startedAt = System.currentTimeMillis())
        return START_NOT_STICKY
    }

    override fun onSensorChanged(e: SensorEvent) {
        val hr = e.values[0].toInt()
        if (hr <= 0 || e.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT) {
            ui.value = ui.value.copy(noContact = true)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val zone = profile.zoneOf(hr)
        stats.add(hr, zone, now)
        when (alerter?.update(hr, now)) {
            Cue.SLOW_DOWN -> buzz(SLOW_DOWN)
            Cue.SPEED_UP -> buzz(SPEED_UP)
            else -> {}
        }
        ui.value = ui.value.copy(hr = hr, zone = zone, noContact = false)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // Alarm türü: sessiz mod ve "rahatsız etme" açıkken de titresin
    @Suppress("DEPRECATION")
    private fun buzz(pattern: LongArray) = vibrator.vibrate(
        VibrationEffect.createWaveform(pattern, -1),
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
    )

    override fun onDestroy() {
        sensors.unregisterListener(this)
        wakeLock?.takeIf { it.isHeld }?.release()
        if (started) ui.value = ui.value.copy(running = false, endedAt = System.currentTimeMillis(), stats = stats)
        super.onDestroy()
    }
}

object Prefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("zonekocu", Context.MODE_PRIVATE)

    fun profile(ctx: Context) = prefs(ctx).let { HrProfile(it.getInt("max", 190), it.getInt("rest", 60)) }

    fun save(ctx: Context, p: HrProfile) = prefs(ctx).edit().putInt("max", p.max).putInt("rest", p.rest).apply()
}
