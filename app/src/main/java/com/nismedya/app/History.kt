package com.nismedya.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Her liste için son taramaların geçmişini saklar (liste adına göre, en fazla 30 kayıt)
object Scans {
    private fun prefs(c: Context) = c.getSharedPreferences("prizma", Context.MODE_PRIVATE)

    fun add(c: Context, list: String, alive: Boolean, channels: Int, dead: Int, ms: Long) {
        val all = JSONArray(prefs(c).getString("scans", "[]"))
        val row = JSONObject().put("list", list).put("alive", alive).put("channels", channels)
            .put("dead", dead).put("ms", ms).put("time", System.currentTimeMillis())
        val kept = (0 until all.length()).map { all.getJSONObject(it) }.filter { it.getString("list") == list }.takeLast(29)
        val others = (0 until all.length()).map { all.getJSONObject(it) }.filter { it.getString("list") != list }
        prefs(c).edit().putString("scans", JSONArray(others + kept + row).toString()).apply()
    }

    fun forList(c: Context, list: String): List<JSONObject> {
        val all = JSONArray(prefs(c).getString("scans", "[]"))
        return (0 until all.length()).map { all.getJSONObject(it) }.filter { it.getString("list") == list }.sortedBy { it.getLong("time") }
    }

    fun trend(c: Context, list: String): String {
        val rows = forList(c, list).takeLast(7)
        if (rows.size < 2) return ""
        val fails = rows.count { !it.getBoolean("alive") }
        return when {
            fails == 0 -> "Son ${rows.size} taramada sorun yok"
            fails == rows.size -> "Son ${rows.size} taramadır düşük"
            else -> "Son ${rows.size} taramanın $fails tanesinde sorun vardı"
        }
    }
}

// IPTV Check sırasında ölü bulunan kanal adreslerini listeler (işaretleme burada basitçe boş döner,
// gerçek işaretleme checkAllLists tarafında deadMarks üzerinden yapılır)
fun deadChannels(c: Context): List<String> {
    val raw = c.getSharedPreferences("prizma", Context.MODE_PRIVATE).getString("dead", "") ?: ""
    return raw.split("\n").filter { it.isNotEmpty() }
}

fun markDead(c: Context, urls: List<String>) {
    val existing = deadChannels(c).toMutableSet()
    existing.addAll(urls)
    c.getSharedPreferences("prizma", Context.MODE_PRIVATE).edit().putString("dead", existing.take(5000).joinToString("\n")).apply()
}
