package com.nismedya.app

import android.app.*
import android.content.Intent
import android.os.Build
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class Jobs : Service() {
    class Task(val id: Int, val url: String) {
        val name = url.substringBefore('?').substringAfterLast('/')
        @Volatile var paused = false
        @Volatile var stopped = false
    }

    companion object {
        val tasks = java.util.concurrent.ConcurrentHashMap<Int, Task>()
        private var lastId = 1
        val headers = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val task = tasks[i?.getIntExtra("id", 0) ?: 0]
        when (i?.action) {
            "pause" -> task?.let { it.paused = !it.paused; notice(it) }
            "stop" -> task?.stopped = true
            else -> i?.getStringExtra("url")?.let { url ->
                val t = Task(++lastId, url)
                tasks[t.id] = t
                val minutes = i?.getIntExtra("minutes", 0) ?: 0
                if (minutes > 0) android.os.Handler(mainLooper).postDelayed({ t.stopped = true }, minutes * 60_000L)
                startForeground(1, build(null))
                notice(t)
                thread { work(t) }
            }
        }
        if (tasks.isEmpty()) stopSelf()
        return START_NOT_STICKY
    }

    private fun build(t: Task?): Notification {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("jobs", "İndirme ve kayıt", NotificationManager.IMPORTANCE_LOW))
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "jobs") else Notification.Builder(this)
        b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(t?.name ?: "Prizma")
            .setContentText(if (t?.paused == true) "Duraklatıldı" else "Sürüyor")
        if (t != null) for ((label, a) in listOf("Duraklat / Devam" to "pause", "Durdur" to "stop")) {
            val intent = Intent(this, Jobs::class.java).setAction(a).putExtra("id", t.id)
            val pending = PendingIntent.getService(this, t.id * 2 + if (a == "stop") 1 else 0, intent, PendingIntent.FLAG_IMMUTABLE)
            b.addAction(Notification.Action.Builder(null, label, pending).build())
        }
        return b.build()
    }

    private fun notice(t: Task) = getSystemService(NotificationManager::class.java).notify(t.id, build(t))

    private fun open(u: String, from: Long = 0, h: Map<String, String> = emptyMap()): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        h.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        return c
    }

    private fun hold(t: Task) { while (t.paused && !t.stopped) Thread.sleep(500) }

    private fun work(t: Task) {
        var message = "Tamamlandı"
        try {
            if (t.url.substringBefore('?').endsWith(".m3u8")) hls(t) else direct(t)
        } catch (e: Exception) {
            message = e.message ?: "Bağlantı kesildi"
        }
        android.os.Handler(mainLooper).post {
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            tasks.remove(t.id)
            getExternalFilesDir(null)?.listFiles()?.filter { it.isFile && it.length() == 0L && tasks.isEmpty() }?.forEach { it.delete() }
            getSystemService(NotificationManager::class.java).cancel(t.id)
            if (tasks.isEmpty()) { stopForeground(true); stopSelf() }
        }
    }

    private fun target(ext: String) = File(getExternalFilesDir(null), "prizma-${System.nanoTime()}.$ext")

    private fun direct(t: Task) {
        val url = t.url
        val file = target(url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "ts").take(4))
        while (!t.stopped) {
            hold(t)
            val c = open(url, file.length(), headers[t.url].orEmpty())
            val append = c.responseCode == 206
            var ended = false
            c.inputStream.use { input -> FileOutputStream(file, append).use { out ->
                val buffer = ByteArray(65536)
                while (!t.stopped && !t.paused) {
                    val n = input.read(buffer)
                    if (n < 0) { ended = true; break }
                    out.write(buffer, 0, n)
                }
            } }
            if (ended) break
        }
    }

    private fun fetch(u: String, h: Map<String, String>): ByteArray {
        var attempt = 0
        while (true) {
            try {
                return open(u, h = h).inputStream.use { it.readBytes() }
            } catch (e: java.io.IOException) {
                if (++attempt >= 3) throw e
                Thread.sleep(2000)
            }
        }
    }

    private fun hls(t: Task) {
        var url = t.url
        val h = headers[t.url].orEmpty()
        var text = open(url, h = h).inputStream.bufferedReader().use { it.readText() }
        if ("#EXT-X-STREAM-INF" in text) {
            val lines = text.lines().map { it.trim() }
            val best = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.maxByOrNull {
                Regex("[:,]BANDWIDTH=(\\d+)").find(lines[it])?.groupValues?.get(1)?.toLong() ?: 0L
            }!!
            url = URL(URL(url), lines[best + 1]).toString()
        }
        var next = 0L
        var file: File? = null
        while (!t.stopped) {
            hold(t)
            text = open(url, h = h).inputStream.bufferedReader().use { it.readText() }
            if (Regex("#EXT-X-KEY:METHOD=(?!NONE)").containsMatchIn(text)) throw Exception("Şifreli yayın kaydedilemez")
            if ("#EXT-X-BYTERANGE" in text) throw Exception("Bu yayın biçimi desteklenmiyor")
            val lines = text.lines().map { it.trim() }
            val map = Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            val out = file ?: target(if (map == null) "ts" else "mp4").also { f ->
                file = f
                if (map != null) f.appendBytes(open(URL(URL(url), map).toString(), h = h).inputStream.use { it.readBytes() })
            }
            var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLong() ?: 0L
            for (line in lines.filter { it.isNotEmpty() && !it.startsWith("#") }) {
                if (seq >= next && !t.stopped) {
                    hold(t)
                    out.appendBytes(fetch(URL(URL(url), line).toString(), h))
                    next = seq + 1
                }
                seq++
            }
            if ("#EXT-X-ENDLIST" in text) break
            Thread.sleep(3000)
        }
    }
}
