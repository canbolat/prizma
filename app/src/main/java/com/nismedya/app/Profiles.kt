package com.nismedya.app

import android.content.Context

// Profile adı boşsa ana (varsayılan) profildir; anahtarlar profil adına göre öneklenir
object Profiles {
    fun prefix(c: Context): String {
        val name = c.getSharedPreferences("prizma", Context.MODE_PRIVATE).getString("profile", "") ?: ""
        return if (name.isEmpty()) "" else "p:$name:"
    }

    fun list(c: Context): List<String> {
        val raw = c.getSharedPreferences("prizma", Context.MODE_PRIVATE).getString("profiles", "") ?: ""
        return raw.split("\n").filter { it.isNotEmpty() }
    }

    fun add(c: Context, name: String) {
        val list = (list(c) + name).distinct()
        c.getSharedPreferences("prizma", Context.MODE_PRIVATE).edit().putString("profiles", list.joinToString("\n")).apply()
    }

    fun switch(c: Context, name: String) {
        if (name.isNotEmpty()) add(c, name)
        c.getSharedPreferences("prizma", Context.MODE_PRIVATE).edit().putString("profile", name).apply()
    }
}
