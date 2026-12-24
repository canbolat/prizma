package com.nismedya.app

import android.app.*
import android.content.Intent
import android.os.Build
import android.os.IBinder

class Background : Service() {
    companion object { var session: androidx.media3.session.MediaSession? = null }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("audio", "Arka planda çalma", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = androidx.core.app.NotificationCompat.Builder(this, "audio")
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Prizma")
            .setContentText("Arka planda çalma açık").setContentIntent(open)
        session?.let { n.setStyle(androidx.media3.session.MediaStyleNotificationHelper.MediaStyle(it)) }
        startForeground(999_999, n.build())
        return START_NOT_STICKY
    }
}
