package com.nismedya.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.GZIPInputStream

data class Programme(val start: Long, val end: Long, val title: String)

fun loadEpg(url: String): Map<String, List<Programme>> {
    val c = URL(url).openConnection()
    c.connectTimeout = 15000
    c.readTimeout = 30000
    var input = BufferedInputStream(c.getInputStream())
    input.mark(2)
    val gzip = input.read() == 0x1f && input.read() == 0x8b
    input.reset()
    if (gzip) input = BufferedInputStream(GZIPInputStream(input))
    val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    val now = System.currentTimeMillis()
    val result = HashMap<String, MutableList<Programme>>()
    input.use {
        val p = Xml.newPullParser()
        p.setInput(it, null)
        var id: String? = null
        var from = 0L
        var to = 0L
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            if (p.name == "programme") {
                val start = p.getAttributeValue(null, "start")?.let { s -> runCatching { format.parse(s)?.time }.getOrNull() }
                val end = p.getAttributeValue(null, "stop")?.let { s -> runCatching { format.parse(s)?.time }.getOrNull() }
                id = if (start != null && end != null && end > now && start < now + 86_400_000) {
                    from = start; to = end; p.getAttributeValue(null, "channel")
                } else null
            } else if (p.name == "title") {
                id?.let { key -> result.getOrPut(key) { mutableListOf() }.add(Programme(from, to, p.nextText())) }
                id = null
            }
        }
    }
    return result
}
