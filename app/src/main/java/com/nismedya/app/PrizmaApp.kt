package com.nismedya.app

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log

class PrizmaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            saveError(this, Log.getStackTraceString(error))
            previous?.uncaughtException(thread, error)
        }
    }
}

fun saveError(c: Context, text: String) {
    c.getSharedPreferences("prizma", Context.MODE_PRIVATE).edit().putString("error", text.take(4000)).commit()
}

fun lastError(c: Context): String {
    val saved = c.getSharedPreferences("prizma", Context.MODE_PRIVATE).getString("error", "") ?: ""
    val system = if (Build.VERSION.SDK_INT >= 30) c.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(null, 0, 3).joinToString("\n") { "Kapanma kodu ${it.reason}: ${it.description}" } else ""
    return (saved + "\n\n" + system).trim()
}
