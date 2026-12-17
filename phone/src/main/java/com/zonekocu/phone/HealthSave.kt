package com.zonekocu.phone

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import java.time.ZoneId

object HealthSave {
    val PERMS = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
    )

    fun available(ctx: Context) = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(ctx: Context) =
        available(ctx) && HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions().containsAll(PERMS)

    /** Aynı koşu iki kez gelirse clientRecordId sayesinde üzerine yazılır, çift kayıt olmaz */
    suspend fun save(ctx: Context, r: Run) {
        val zone = ZoneId.systemDefault().rules.getOffset(r.start)
        val id = "zonekocu-${r.start.toEpochMilli()}"
        fun meta(kind: String) = Metadata.activelyRecorded(Device(type = Device.TYPE_WATCH), clientRecordId = "$id-$kind")
        val records = buildList<Record> {
            add(
                ExerciseSessionRecord(
                    startTime = r.start, startZoneOffset = zone, endTime = r.end, endZoneOffset = zone,
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
                    title = r.title, notes = r.notes(), metadata = meta("session"),
                ),
            )
            if (r.meters > 0) add(DistanceRecord(r.start, zone, r.end, zone, Length.meters(r.meters), meta("distance")))
            val samples = r.hr.filter { it.first in r.start..r.end }.map { HeartRateRecord.Sample(it.first, it.second) }
            if (samples.isNotEmpty()) add(HeartRateRecord(r.start, zone, r.end, zone, samples, meta("hr")))
        }
        HealthConnectClient.getOrCreate(ctx).insertRecords(records)
    }
}
