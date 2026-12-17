package com.zonekocu.phone

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Tek ekran: Health Connect izni ve saatten gelen son koşular */
class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var button: Button
    private lateinit var list: TextView

    private val ask = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        refresh(retry = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, pad / 2)
        }
        status = text(16f, Color.parseColor("#EDEDED"))
        list = text(14f, Color.parseColor("#A1A1A6"))
        button = Button(this).apply {
            text = "Health Connect izni ver"
            setOnClickListener { ask.launch(HealthSave.PERMS) }
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#141415"))
                setPadding(pad, pad * 2, pad, pad)
                gravity = Gravity.TOP
                addView(text(24f, Color.parseColor("#EDEDED"), bold = true).apply { text = "Zone Koçu" })
                addView(
                    text(14f, Color.parseColor("#A1A1A6")).apply {
                        text = "Saatteki koşuların telefondaki Health Connect'e aktarılır. Kalori Takip de oradan okur. Bu uygulamayı açık tutman gerekmez."
                    },
                )
                addView(status)
                addView(button)
                addView(text(14f, Color.parseColor("#EDEDED"), bold = true).apply { text = "Saatten gelen son koşular"; setPadding(0, pad, 0, pad / 2) })
                addView(list)
            },
        )
    }

    override fun onResume() {
        super.onResume()
        refresh(retry = true)
    }

    private fun refresh(retry: Boolean) = lifecycleScope.launch {
        if (!HealthSave.available(this@MainActivity)) {
            status.text = "Bu telefonda Health Connect yok ya da güncel değil."
            button.visibility = android.view.View.GONE
        } else {
            val ok = HealthSave.granted(this@MainActivity)
            status.text = if (ok) "Health Connect bağlı" else "Health Connect izni gerekli"
            button.visibility = if (ok) android.view.View.GONE else android.view.View.VISIBLE
            // İzin yokken gelmiş koşuları şimdi yaz
            if (ok && retry) {
                val runs = Store.all(this@MainActivity)
                val fixed = runs.map { (json, saved) ->
                    if (saved) json to true
                    else json to runCatching { HealthSave.save(this@MainActivity, Run.parse(json)) }.isSuccess
                }
                if (fixed != runs) Store.save(this@MainActivity, fixed)
            }
        }
        val fmt = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale("tr"))
        val runs = Store.all(this@MainActivity).reversed()
        list.text = if (runs.isEmpty()) {
            "Henüz koşu gelmedi. Saatte bir koşu bitirince burada görünür."
        } else {
            runs.joinToString("\n") { (json, saved) ->
                val r = Run.parse(json)
                val min = (r.end.toEpochMilli() - r.start.toEpochMilli()) / 60_000
                val km = String.format(Locale("tr"), "%.2f", r.meters / 1000)
                "${fmt.format(r.start.atZone(ZoneId.systemDefault()))} · $min dk · $km km" + if (saved) "" else " · bekliyor"
            }
        }
    }
}
