package com.nismedya.app

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

class CrashActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val text = TextView(this)
        text.setTextIsSelectable(true)
        text.setPadding(32, 64, 32, 64)
        text.text = "Prizma bir hata verdi. Bu ekranın görüntüsünü gönderin.\n\n" + intent.getStringExtra("trace")
        setContentView(ScrollView(this).apply { addView(text) })
    }
}
