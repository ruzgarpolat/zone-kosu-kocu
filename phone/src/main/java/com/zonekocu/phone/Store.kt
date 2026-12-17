package com.zonekocu.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Son gelen koşular: ekranda göstermek ve izin sonradan verilince bekleyenleri yazmak için */
object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("phone", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Pair<String, Boolean>> {
        val a = JSONArray(prefs(ctx).getString("runs", "[]"))
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("json") to o.getBoolean("ok") } }
    }

    @Synchronized
    fun add(ctx: Context, json: String, ok: Boolean) {
        val start = JSONObject(json).getLong("start")
        val list = all(ctx).filter { JSONObject(it.first).getLong("start") != start } + (json to ok)
        save(ctx, list.takeLast(20))
    }

    @Synchronized
    fun save(ctx: Context, list: List<Pair<String, Boolean>>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("json", it.first).put("ok", it.second)) }
        prefs(ctx).edit().putString("runs", a.toString()).apply()
    }
}
