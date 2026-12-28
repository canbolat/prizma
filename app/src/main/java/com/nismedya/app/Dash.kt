package com.nismedya.app

import org.w3c.dom.Element
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

class Track(val audio: Boolean, val urls: List<String>)

private fun Element.kids(tag: String) = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { it.tagName == tag }

private fun seconds(s: String): Double {
    val m = Regex("P(?:(\\d+)D)?T?(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?").find(s) ?: return 0.0
    val (d, h, min, sec) = m.destructured
    return (d.toIntOrNull() ?: 0) * 86400.0 + (h.toIntOrNull() ?: 0) * 3600 + (min.toIntOrNull() ?: 0) * 60 + (sec.toDoubleOrNull() ?: 0.0)
}

// Sabit (canlı olmayan), şifresiz DASH: en yüksek görüntü ve ses izini seçer
fun parseDash(xml: String, address: String): List<Track> {
    if ("<ContentProtection" in xml) throw Exception("Şifreli yayın kaydedilemez")
    val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream()).documentElement
    if (root.getAttribute("type") == "dynamic") throw Exception("Canlı DASH yayını kaydedilemiyor")
    val periods = root.kids("Period")
    if (periods.size != 1) throw Exception("Bu yayın biçimi desteklenmiyor")
    val period = periods[0]
    val total = seconds(period.getAttribute("duration").ifEmpty { root.getAttribute("mediaPresentationDuration") })
    fun base(from: String, e: Element) = e.kids("BaseURL").firstOrNull()?.let { URL(URL(from), it.textContent.trim()).toString() } ?: from
    val periodBase = base(base(address, root), period)
    return listOf("video", "audio").mapNotNull { kind ->
        val set = period.kids("AdaptationSet").firstOrNull { s ->
            (s.getAttribute("contentType") + s.getAttribute("mimeType") + s.kids("Representation").firstOrNull()?.getAttribute("mimeType")).contains(kind)
        } ?: return@mapNotNull null
        val rep = set.kids("Representation").maxByOrNull { it.getAttribute("bandwidth").toLongOrNull() ?: 0L } ?: return@mapNotNull null
        val from = base(base(periodBase, set), rep)
        val template = rep.kids("SegmentTemplate").firstOrNull() ?: set.kids("SegmentTemplate").firstOrNull()
        if (template == null) {
            if (rep.kids("BaseURL").isEmpty()) throw Exception("Bu yayın biçimi desteklenmiyor")
            return@mapNotNull Track(kind == "audio", listOf(from))
        }
        var number = template.getAttribute("startNumber").toLongOrNull() ?: 1L
        fun fill(pattern: String, n: Long, t: Long) = Regex("\\$(RepresentationID|Number|Bandwidth|Time)(?:%0(\\d+)d)?\\$").replace(pattern) {
            val value = when (it.groupValues[1]) {
                "RepresentationID" -> rep.getAttribute("id")
                "Number" -> n.toString()
                "Bandwidth" -> rep.getAttribute("bandwidth")
                else -> t.toString()
            }
            value.padStart(it.groupValues[2].toIntOrNull() ?: 0, '0')
        }
        fun url(p: String, n: Long, t: Long) = URL(URL(from), fill(p, n, t)).toString()
        val urls = mutableListOf<String>()
        template.getAttribute("initialization").let { if (it.isNotEmpty()) urls.add(url(it, 0, 0)) }
        val media = template.getAttribute("media")
        val scale = template.getAttribute("timescale").toDoubleOrNull() ?: 1.0
        val timeline = template.kids("SegmentTimeline").firstOrNull()
        if (timeline != null) {
            var time = 0L
            for (s in timeline.kids("S")) {
                time = s.getAttribute("t").toLongOrNull() ?: time
                val d = s.getAttribute("d").toLong()
                var repeat = s.getAttribute("r").toLongOrNull() ?: 0L
                if (repeat < 0) repeat = ((total * scale - time) / d).toLong()
                for (i in 0..repeat) { urls.add(url(media, number++, time)); time += d }
            }
        } else {
            val d = template.getAttribute("duration").toDoubleOrNull() ?: throw Exception("Bu yayın biçimi desteklenmiyor")
            val count = Math.ceil(total * scale / d).toInt()
            for (i in 0 until count) urls.add(url(media, number++, (i * d).toLong()))
        }
        Track(kind == "audio", urls)
    }
}
