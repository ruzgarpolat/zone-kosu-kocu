package com.zonekocu.phone

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking

/** Saat koşuyu yolladığında Wear OS bu servisi uyandırır; uygulamanın açık olması gerekmez */
class RunReceiver : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        // Arka plan iş parçacığında çağrılır, beklemek sorun değil
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED || e.dataItem.uri.path?.startsWith("/run") != true) continue
            val json = DataMapItem.fromDataItem(e.dataItem).dataMap.getString("json") ?: continue
            val uri = e.dataItem.uri
            val ok = runCatching {
                runBlocking {
                    if (!HealthSave.granted(this@RunReceiver)) error("Health Connect izni yok")
                    HealthSave.save(this@RunReceiver, Run.parse(json))
                }
            }.onFailure { Log.w("zonekocu", "Koşu Health Connect'e yazılamadı", it) }.isSuccess
            Log.i("zonekocu", "Saatten koşu geldi, kaydedildi=$ok")
            Store.add(this, json, ok)
            // Yazıldıysa saatteki kopyayı sil; yazılamadıysa (izin yok) telefonda tutulur, izin verilince tekrar denenir
            if (ok) Tasks.await(Wearable.getDataClient(this).deleteDataItems(uri))
        }
    }
}
