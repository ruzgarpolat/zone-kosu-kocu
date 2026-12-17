package com.zonekocu.app

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Biten koşuyu telefondaki Zone Koçu yardımcısına yollar; o da telefonun Health Connect'ine yazar.
 * DataItem kullanılıyor: telefon o an bağlı değilse Wear OS bağlanınca kendisi teslim eder.
 */
object PhoneSync {
    fun send(ctx: Context, title: String, start: Instant, end: Instant, meters: Double, hr: List<Pair<Instant, Int>>, zoneMs: List<Long>) {
        val json = JSONObject()
            .put("title", title)
            .put("start", start.toEpochMilli())
            .put("end", end.toEpochMilli())
            .put("meters", meters)
            .put("hr", JSONArray(hr.map { JSONArray().put(it.first.toEpochMilli()).put(it.second) }))
            .put("zoneMs", JSONArray(zoneMs))
        val req = PutDataMapRequest.create("/run/${start.toEpochMilli()}").apply {
            dataMap.putString("json", json.toString())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(ctx.applicationContext).putDataItem(req)
            .addOnFailureListener { Log.w("zonekocu", "Telefona yollanamadı", it) }
    }
}
