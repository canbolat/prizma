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
    private var wake: android.os.PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null

    class Task(val id: Int, val url: String) {
        val name = url.substringBefore('?').substringAfterLast('/')
        @Volatile var paused = false
        @Volatile var bytes = 0L
        @Volatile var percent = -1
        @Volatile var stopped = false
    }

    companion object {
        val tasks = java.util.concurrent.ConcurrentHashMap<Int, Task>()
        private var lastId = 1
        val results = java.util.concurrent.CopyOnWriteArrayList<String>()
        val names = java.util.concurrent.ConcurrentHashMap<String, String>()
        val quality = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val cookies = java.util.concurrent.ConcurrentHashMap<String, String>()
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
                try {
                    val power = getSystemService(POWER_SERVICE) as android.os.PowerManager
                    wake = power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Prizma:job").apply { acquire(6 * 60 * 60 * 1000L) }
                    val wm = applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager
                    wifi = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Prizma:job").apply { acquire() }
                    startForeground(1, build(null))
                    notice(t)
                    thread { work(t) }
                } catch (e: Exception) {
                    saveError(this, android.util.Log.getStackTraceString(e))
                    tasks.remove(t.id)
                    results.add(0, "${t.name}: başlatılamadı (${e.javaClass.simpleName})")
                }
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
        if (t != null) for ((label, a) in listOf(tr("Duraklat / Devam") to "pause", tr("Durdur") to "stop")) {
            val intent = Intent(this, Jobs::class.java).setAction(a).putExtra("id", t.id)
            val pending = PendingIntent.getService(this, t.id * 2 + if (a == "stop") 1 else 0, intent, PendingIntent.FLAG_IMMUTABLE)
            b.addAction(Notification.Action.Builder(null, label, pending).build())
        }
        return b.build()
    }

    private fun notice(t: Task) = getSystemService(NotificationManager::class.java).notify(t.id, build(t))

    private fun open(u: String, from: Long = 0, h: Map<String, String> = emptyMap()): HttpURLConnection =
        openUrl(u, if (from > 0) h + ("Range" to "bytes=$from-") else h)

    private fun waitingWifi() = getSharedPreferences("prizma", MODE_PRIVATE).getBoolean("wifi", false) && isMetered(this)

    private fun hold(t: Task) {
        while ((t.paused || waitingWifi()) && !t.stopped) Thread.sleep(1000)
        if (getExternalFilesDir(null)!!.usableSpace < 100_000_000L) throw Exception("Depolama alanı doldu")
    }

    private fun fileName(t: Task): String {
        val name = (names[t.url] ?: "kayit").replace(Regex("[\\\\/:*?\"<>|#%]+"), " ").trim().take(60).ifEmpty { "kayit" }
        return name + "_" + java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.US).format(java.util.Date())
    }

    private fun work(t: Task) {
        var message = tr("Tamamlandı")
        try {
            if (t.url.substringBefore('?').endsWith(".mpd")) dash(t) else if (isPlaylist(t)) hls(t) else direct(t)
        } catch (e: Throwable) {
            saveError(this, android.util.Log.getStackTraceString(e))
            message = e.message ?: "Bağlantı kesildi"
        }
        android.os.Handler(mainLooper).post {
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            tasks.remove(t.id)
            results.add(0, "${t.name}: $message")
            getExternalFilesDir(null)?.listFiles()?.filter { it.isFile && it.length() == 0L && tasks.isEmpty() }?.forEach { it.delete() }
            getSystemService(NotificationManager::class.java).cancel(t.id)
            if (tasks.isEmpty()) {
                stopForeground(true)
                stopSelf()
                wake?.let { if (it.isHeld) it.release() }
                wifi?.let { if (it.isHeld) it.release() }
            }
        }
    }

    private fun headersFor(t: Task, address: String): Map<String, String> {
        val h = headers[t.url].orEmpty()
        val cookie = cookies[t.url]
        return if (cookie != null && URL(address).host == URL(t.url).host) h + ("Cookie" to cookie) else h
    }

    private fun isPlaylist(t: Task): Boolean {
        if (t.url.substringBefore('?').endsWith(".m3u8")) return true
        val c = open(t.url, h = headersFor(t, t.url))
        val start = ByteArray(7)
        val n = c.inputStream.use { java.io.DataInputStream(it).read(start) }
        c.disconnect()
        return n > 0 && String(start, 0, n) == "#EXTM3U"
    }

    private fun publish(file: File) {
        val chosen = getSharedPreferences("prizma", MODE_PRIVATE).getString("folder", "") != ""
        if (!saveCopy(this, file) && chosen) results.add(0, "${file.name}: seçilen klasöre kopyalanamadı")
    }

    private fun target(t: Task, ext: String) = File(getExternalFilesDir(null), "${fileName(t)}.$ext")

    private fun direct(t: Task) {
        val url = t.url
        val file = target(t, url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "ts").take(4))
        while (!t.stopped) {
            hold(t)
            val c = open(url, file.length(), headersFor(t, url))
            val append = c.responseCode == 206
            val length = c.contentLengthLong
            t.bytes = if (append) file.length() else 0L
            val total = if (length > 0) t.bytes + length else 0L
            var ended = false
            c.inputStream.use { input -> FileOutputStream(file, append).use { out ->
                val buffer = ByteArray(65536)
                var checked = 0
                while (!t.stopped && !t.paused) {
                    if (++checked % 200 == 0 && (waitingWifi() || file.parentFile!!.usableSpace < 100_000_000L)) break
                    val n = input.read(buffer)
                    if (n < 0) { ended = true; break }
                    out.write(buffer, 0, n)
                    t.bytes += n
                    if (total > 0) t.percent = (t.bytes * 100 / total).toInt()
                }
            } }
            if (ended) break
        }
        publish(file)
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

    private fun dash(t: Task) {
        val xml = open(t.url, h = headersFor(t, t.url)).inputStream.bufferedReader().use { it.readText() }
        val base = fileName(t)
        for (track in parseDash(xml, t.url)) {
            val file = File(getExternalFilesDir(null), "$base.${if (track.audio) "ses" else "mp4"}")
            for ((index, u) in track.urls.withIndex()) {
                hold(t)
                if (t.stopped) break
                // tek dosyalık izler parça parça diske yazılır
                open(u, h = headersFor(t, u)).inputStream.use { input -> FileOutputStream(file, true).use { t.bytes += input.copyTo(it) } }
                if (!track.audio) t.percent = (index + 1) * 100 / track.urls.size
            }
        }
        finish(base, true)
    }

    private fun hls(t: Task) {
        var url = t.url
        var audio: String? = null
        val text = open(url, h = headersFor(t, url)).inputStream.bufferedReader().use { it.readText() }
        if ("#EXT-X-STREAM-INF" in text) {
            val lines = text.lines().map { it.trim() }
            val wanted = quality[t.url]
            val best = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.maxByOrNull {
                Regex("[:,]BANDWIDTH=(\\d+)").find(lines[it])?.groupValues?.get(1)?.toLong().let { b -> if (wanted != null) -Math.abs((b ?: 0L) - wanted) else b ?: 0L }
            }!!
            val group = Regex("AUDIO=\"([^\"]+)\"").find(lines[best])?.groupValues?.get(1)
            if (group != null) {
                val tracks = lines.filter { it.startsWith("#EXT-X-MEDIA:") && "TYPE=AUDIO" in it && "GROUP-ID=\"$group\"" in it && "URI=" in it }
                val track = tracks.firstOrNull { "DEFAULT=YES" in it } ?: tracks.firstOrNull()
                audio = track?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }?.let { URL(URL(url), it).toString() }
            }
            url = URL(URL(url), lines[best + 1]).toString()
        }
        val base = fileName(t)
        var audioError: Exception? = null
        val side = audio?.let { a -> thread {
            try { segments(t, a, base, "ses") } catch (e: Exception) { audioError = e }
        } }
        segments(t, url, base, null)
        side?.join()
        finish(base, side != null)
        audioError?.let { throw Exception("Görüntü kaydedildi, ses kaydedilemedi") }
    }

    private fun finish(base: String, separate: Boolean) {
        val files = getExternalFilesDir(null)!!.listFiles().orEmpty().filter { it.nameWithoutExtension == base }
        val video = files.firstOrNull { it.extension != "ses" } ?: return
        val audio = files.firstOrNull { it.extension == "ses" }
        if (separate && audio != null) {
            val temp = File(video.parentFile, "$base.tmp")
            if (mux(video, audio, temp)) {
                val merged = File(video.parentFile, "$base.mp4")
                video.delete()
                audio.delete()
                temp.renameTo(merged)
                publish(merged)
                return
            }
            publish(audio)
        }
        publish(video)
    }

    private fun segments(t: Task, url: String, base: String, suffix: String?) {
        var next = 0L
        var file: File? = null
        while (!t.stopped) {
            hold(t)
            val text = open(url, h = headersFor(t, url)).inputStream.bufferedReader().use { it.readText() }
            if (Regex("#EXT-X-KEY:METHOD=(?!NONE)").containsMatchIn(text)) throw Exception(tr("Şifreli yayın kaydedilemez"))
            if ("#EXT-X-BYTERANGE" in text) throw Exception("Bu yayın biçimi desteklenmiyor")
            val lines = text.lines().map { it.trim() }
            val map = Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            val out = file ?: File(getExternalFilesDir(null), "$base.${suffix ?: if (map == null) "ts" else "mp4"}").also { f ->
                file = f
                if (map != null) f.appendBytes(fetch(URL(URL(url), map).toString(), headersFor(t, url)))
            }
            var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLong() ?: 0L
            for (line in lines.filter { it.isNotEmpty() && !it.startsWith("#") }) {
                if (seq >= next && !t.stopped) {
                    hold(t)
                    val data = fetch(URL(URL(url), line).toString(), headersFor(t, url))
                    out.appendBytes(data)
                    t.bytes += data.size
                    if (suffix == null && "#EXT-X-ENDLIST" in text) {
                        val count = lines.count { it.isNotEmpty() && !it.startsWith("#") }
                        t.percent = ((seq - (lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLong() ?: 0L) + 1) * 100 / count).toInt()
                    }
                    next = seq + 1
                }
                seq++
            }
            if ("#EXT-X-ENDLIST" in text) break
            Thread.sleep(3000)
        }
    }
}
