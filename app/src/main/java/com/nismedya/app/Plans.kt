package com.nismedya.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

object Plans {
    private fun prefs(c: Context) = c.getSharedPreferences("prizma", Context.MODE_PRIVATE)

    fun all(c: Context): List<JSONObject> {
        val a = JSONArray(prefs(c).getString("plans", "[]"))
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.getLong("time") > System.currentTimeMillis() }
    }

    private fun save(c: Context, list: List<JSONObject>) = prefs(c).edit().putString("plans", JSONArray(list).toString()).apply()

    private fun pending(c: Context, p: JSONObject): PendingIntent {
        val time = p.getLong("time")
        val i = Intent(c, Jobs::class.java).setData(Uri.parse(p.getString("url") + "#" + time))
            .putExtra("url", p.getString("url")).putExtra("minutes", p.getInt("minutes"))
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(c, 0, i, PendingIntent.FLAG_IMMUTABLE)
        else PendingIntent.getService(c, 0, i, PendingIntent.FLAG_IMMUTABLE)
    }

    fun set(c: Context, p: JSONObject): Boolean {
        val alarms = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) return false
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, p.getLong("time"), pending(c, p))
        return true
    }

    fun add(c: Context, name: String, url: String, time: Long, minutes: Int): Boolean {
        val p = JSONObject().put("name", name).put("url", url).put("time", time).put("minutes", minutes)
        if (!set(c, p)) return false
        save(c, all(c) + p)
        return true
    }

    fun cancel(c: Context, p: JSONObject) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, p))
        save(c, all(c).filter { it.toString() != p.toString() })
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED) Plans.all(c).forEach { Plans.set(c, it) }
    }
}
