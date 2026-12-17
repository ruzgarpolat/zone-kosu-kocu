package com.zonekocu.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Biten koşuyu saatteki Health Connect'e yazar (telefona geçip geçmediği deneniyor) */
object HealthWrite {
    val PERMS = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
    )

    fun available(ctx: Context) = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(ctx: Context) =
        available(ctx) && HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions().containsAll(PERMS)

    fun save(ctx: Context, title: String, start: Instant, end: Instant, meters: Double, hr: List<Pair<Instant, Int>>) {
        val app = ctx.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                if (!granted(app)) return@launch
                val zone = ZoneId.systemDefault().rules.getOffset(start)
                fun meta() = Metadata.activelyRecorded(Device(type = Device.TYPE_WATCH))
                val records = buildList {
                    add(
                        ExerciseSessionRecord(
                            startTime = start, startZoneOffset = zone, endTime = end, endZoneOffset = zone,
                            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, title = title, metadata = meta(),
                        ),
                    )
                    if (meters > 0) {
                        add(DistanceRecord(start, zone, end, zone, Length.meters(meters), meta()))
                    }
                    val samples = hr.filter { it.first in start..end }.map { HeartRateRecord.Sample(it.first, it.second.toLong()) }
                    if (samples.isNotEmpty()) add(HeartRateRecord(start, zone, end, zone, samples, meta()))
                }
                HealthConnectClient.getOrCreate(app).insertRecords(records)
            }.onFailure { Log.w("zonekocu", "Health Connect'e yazılamadı", it) }
        }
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
        if (info.userActivityState != UserActivityState.USER_ACTIVITY_EXERCISE) return
        if (RunService.ui.value.running) return // zaten bizim koşu sürüyor
        if (info.exerciseInfo?.exerciseType?.let { it in RUNS } == false) return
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
                .setContentText("Zone takibini başlatmak için dokun")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }
}
