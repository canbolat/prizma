package com.nismedya.app

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("remind", "Program hatırlatma", NotificationManager.IMPORTANCE_HIGH))
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "remind") else Notification.Builder(c)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(i.getStringExtra("title").hashCode(), b.setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Birazdan başlıyor").setContentText(i.getStringExtra("title")).setContentIntent(open).setAutoCancel(true).build())
    }
}

fun isMetered(c: Context) = c.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
