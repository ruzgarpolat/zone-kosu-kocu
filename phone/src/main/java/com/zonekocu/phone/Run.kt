package com.zonekocu.phone

import org.json.JSONObject
import java.time.Instant

/** Saatten gelen koşu */
data class Run(
    val title: String,
    val start: Instant,
    val end: Instant,
    val meters: Double,
    val hr: List<Pair<Instant, Long>>,
    val zoneMs: List<Long>, // 0: zone altı, 1..5: zone 1..5
) {
    /** Kalori Takip bu satırı okuyup zone dağılımını gösterir: "zones:0,12,1500,..." (saniye) */
    fun notes() = "zones:" + zoneMs.joinToString(",") { (it / 1000).toString() }

    companion object {
        fun parse(json: String): Run {
            val o = JSONObject(json)
            val hr = o.optJSONArray("hr")
            val z = o.optJSONArray("zoneMs")
            return Run(
                title = o.optString("title", "Zone Koçu"),
                start = Instant.ofEpochMilli(o.getLong("start")),
                end = Instant.ofEpochMilli(o.getLong("end")),
                meters = o.optDouble("meters", 0.0),
                hr = (0 until (hr?.length() ?: 0)).map {
                    val p = hr!!.getJSONArray(it)
                    Instant.ofEpochMilli(p.getLong(0)) to p.getLong(1)
                },
                zoneMs = (0 until (z?.length() ?: 0)).map { z!!.getLong(it) },
            )
        }
    }
}
