package com.zonekocu.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.InsertRecordsResponse
import android.health.connect.datatypes.Device
import android.health.connect.datatypes.DistanceRecord
import android.health.connect.datatypes.ExerciseSessionRecord
import android.health.connect.datatypes.ExerciseSessionType
import android.health.connect.datatypes.HeartRateRecord
import android.health.connect.datatypes.Metadata
import android.health.connect.datatypes.Record
import android.health.connect.datatypes.units.Length
import android.os.Build
import android.os.OutcomeReceiver
import androidx.core.content.ContextCompat
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import java.time.Instant
import java.time.ZoneId

/**
 * Biten koşuyu saatteki Health Connect'e yazar. Jetpack istemcisi saatte "yok" dediği için
 * doğrudan Android 14+ platform API'si kullanılıyor.
 */
object HealthWrite {
    val PERMS = arrayOf(
        "android.permission.health.WRITE_EXERCISE",
        "android.permission.health.WRITE_DISTANCE",
        "android.permission.health.WRITE_HEART_RATE",
    )

    fun available() = Build.VERSION.SDK_INT >= 34

    fun granted(ctx: Context) = available() &&
        PERMS.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    fun save(ctx: Context, title: String, start: Instant, end: Instant, meters: Double, hr: List<Pair<Instant, Int>>) {
        if (Build.VERSION.SDK_INT < 34 || !granted(ctx)) return
        val app = ctx.applicationContext
        runCatching {
            val hc = app.getSystemService(HealthConnectManager::class.java) ?: return
            fun meta() = Metadata.Builder()
                .setDevice(Device.Builder().setType(Device.DEVICE_TYPE_WATCH).build())
                .setRecordingMethod(Metadata.RECORDING_METHOD_ACTIVELY_RECORDED)
                .build()
            val records = buildList<Record> {
                add(
                    ExerciseSessionRecord.Builder(meta(), start, end, ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING)
                        .setTitle(title).build(),
                )
                if (meters > 0) add(DistanceRecord.Builder(meta(), start, end, Length.fromMeters(meters)).build())
                val samples = hr.filter { it.first in start..end }.map { HeartRateRecord.HeartRateSample(it.second.toLong(), it.first) }
                if (samples.isNotEmpty()) add(HeartRateRecord.Builder(meta(), start, end, samples).build())
            }
            hc.insertRecords(
                records, app.mainExecutor,
                object : OutcomeReceiver<InsertRecordsResponse, HealthConnectException> {
                    override fun onResult(r: InsertRecordsResponse) { Log.i("zonekocu", "Health Connect'e yazıldı: ${r.records.size}") }
                    override fun onError(e: HealthConnectException) { Log.w("zonekocu", "Health Connect'e yazılamadı", e) }
                },
            )
        }.onFailure { Log.w("zonekocu", "Health Connect'e yazılamadı", it) }
    }
}

/** Başka bir uygulama (Strava, Samsung Health…) koşu başlatınca haber verir */
class ExerciseWatcher : PassiveListenerService() {
    companion object {
        private val RUNS = setOf(ExerciseType.RUNNING, ExerciseType.RUNNING_TREADMILL)

        fun register(ctx: Context) {
            val config = PassiveListenerConfig.builder().setShouldUserActivityInfoBeRequested(true).build()
            HealthServices.getClient(ctx).passiveMonitoringClient.setPassiveListenerServiceAsync(ExerciseWatcher::class.java, config)
        }

        fun unregister(ctx: Context) {
            HealthServices.getClient(ctx).passiveMonitoringClient.clearPassiveListenerServiceAsync()
        }
    }

    override fun onUserActivityInfoReceived(info: UserActivityInfo) {
        val prefs = getSharedPreferences("zonekocu", MODE_PRIVATE)
        if (info.userActivityState != UserActivityState.USER_ACTIVITY_EXERCISE) {
            // Strava'nın koşusu bitti: onunla açtığımız koşuyu da bitir (elle başlatılanlara dokunma)
            if (prefs.getBoolean("autoRun", false)) {
                prefs.edit().putBoolean("autoRun", false).apply()
                if (RunService.ui.value.running) RunService.stop(this)
            }
            return
        }
        if (RunService.ui.value.running) return // zaten bizim koşu sürüyor
        if (info.exerciseInfo?.exerciseType?.let { it in RUNS } == false) return
        prefs.edit().putBoolean("autoRun", true).apply()
        val channel = "watch"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channel, "Koşu başladı", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).putExtra("quickstart", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(
            7,
            NotificationCompat.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle("Koşu başladı")
                .setContentText("Zone takibi başlıyor")
                .setContentIntent(open)
                .setFullScreenIntent(open, true) // izin varsa Android uygulamayı kendisi açar, koşu hemen başlar
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }
}
