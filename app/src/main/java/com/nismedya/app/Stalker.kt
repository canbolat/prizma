package com.nismedya.app

import android.net.Uri
import org.json.JSONObject
import java.net.URL

class Stalker(private val portal: String, private val mac: String) {
    private var base = ""
    private var token = ""

    private fun get(query: String): JSONObject {
        val c = URL("$base?$query&JsHttpRequest=1-xml").openConnection()
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp Safari/533.3")
        c.setRequestProperty("X-User-Agent", "Model: MAG250; Link: WiFi")
        c.setRequestProperty("Cookie", "mac=${Uri.encode(mac)}; stb_lang=en; timezone=Europe/Istanbul")
        if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $token")
        return JSONObject(c.getInputStream().bufferedReader().use { it.readText() })
    }

    private fun connect() {
        val address = if ("://" in portal.trim()) portal.trim() else "http://${portal.trim()}"
        val root = address.trimEnd('/').removeSuffix("/c")
        for (path in listOf("/portal.php", "/server/load.php", "/stalker_portal/server/load.php")) {
            base = root + path
            val found = runCatching { get("type=stb&action=handshake&token=").getJSONObject("js").getString("token") }.getOrNull()
            if (found != null) {
                token = found
                runCatching { get("type=stb&action=get_profile") }
                return
            }
        }
        throw Exception("Portala bağlanılamadı")
    }

    fun playlist(): String {
        connect()
        val genres = HashMap<String, String>()
        val g = get("type=itv&action=get_genres").getJSONArray("js")
        for (i in 0 until g.length()) genres[g.getJSONObject(i).getString("id")] = g.getJSONObject(i).getString("title")
        val list = get("type=itv&action=get_all_channels").getJSONObject("js").getJSONArray("data")
        val out = StringBuilder("#EXTM3U stalker-portal=\"$portal\" stalker-mac=\"$mac\"\n")
        for (i in 0 until list.length()) {
            val c = list.getJSONObject(i)
            val group = (genres[c.optString("tv_genre_id")] ?: "Diğer").replace("\"", "'")
            out.append("#EXTINF:-1 group-title=\"$group\",${c.optString("name")}\n")
            out.append("stalker://${Uri.encode(c.optString("cmd"))}\n")
        }
        runCatching {
            var page = 1
            var pages = 1
            while (page <= pages && page <= 30) {
                val js = get("type=vod&action=get_ordered_list&p=$page").getJSONObject("js")
                val per = js.optInt("max_page_items", 14).coerceAtLeast(1)
                pages = (js.optInt("total_items") + per - 1) / per
                val data = js.getJSONArray("data")
                for (i in 0 until data.length()) {
                    val v = data.getJSONObject(i)
                    if (v.optString("is_series") == "1") continue
                    out.append("#EXTINF:-1 group-title=\"Filmler\",${v.optString("name")}\n")
                    out.append("stalker://vod/${Uri.encode(v.optString("cmd"))}\n")
                }
                page++
            }
        }
        return out.toString()
    }

    fun link(url: String): String {
        connect()
        val vod = url.startsWith("stalker://vod/")
        val cmd = Uri.encode(Uri.decode(url.removePrefix(if (vod) "stalker://vod/" else "stalker://")))
        val type = if (vod) "vod" else "itv"
        return get("type=$type&action=create_link&cmd=$cmd").getJSONObject("js").getString("cmd").substringAfterLast(' ')
    }
}
