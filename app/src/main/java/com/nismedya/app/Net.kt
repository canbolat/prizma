package com.nismedya.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

fun openUrl(address: String, headers: Map<String, String> = emptyMap()): HttpURLConnection {
    var url = URL(if ("://" in address.trim()) address.trim() else "http://${address.trim()}")
    repeat(6) {
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val code = c.responseCode
        if (code in listOf(301, 302, 303, 307, 308)) {
            url = URL(url, c.getHeaderField("Location") ?: throw IOException("Yönlendirme adresi yok"))
            c.disconnect()
        } else if (code >= 400) {
            throw IOException("Sunucu hata kodu verdi: $code")
        } else return c
    }
    throw IOException("Çok fazla yönlendirme")
}
