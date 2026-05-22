package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.session.MediaSession
import android.os.Build
import android.os.IBinder

class AudioService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val action = intent?.action
            if (action != null && action.startsWith("action_")) {
                // Forward the action to MainActivity via a local broadcast
                val broadcast = Intent("audio_control_action")
                broadcast.setPackage(packageName)
                broadcast.putExtra("action", action)
                sendBroadcast(broadcast)
                return START_NOT_STICKY
            }

            val channelId = "audio_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "Media Playback",
                    NotificationManager.IMPORTANCE_LOW
                )
                val manager = getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(channel)
            }

            @Suppress("DEPRECATION")
            val token = intent?.getParcelableExtra<MediaSession.Token>("session_token")
            
            val playPauseIntent = PendingIntent.getService(this, 1, Intent(this, AudioService::class.java).apply { this.action = "action_play_pause" }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val skipNextIntent = PendingIntent.getService(this, 2, Intent(this, AudioService::class.java).apply { this.action = "action_next" }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val skipPrevIntent = PendingIntent.getService(this, 3, Intent(this, AudioService::class.java).apply { this.action = "action_prev" }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

            val builder = Notification.Builder(this, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("جاري تشغيل الموسيقى")
                .setContentText("التطبيق يعمل في الخلفية")
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_previous, "Previous", skipPrevIntent)
                .addAction(android.R.drawable.ic_media_play, "Play/Pause", playPauseIntent)
                .addAction(android.R.drawable.ic_media_next, "Next", skipNextIntent)

            if (token != null) {
                builder.setStyle(
                    Notification.MediaStyle()
                        .setMediaSession(token)
                        .setShowActionsInCompactView(0, 1, 2)
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    101, 
                    builder.build(), 
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(101, builder.build())
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return START_NOT_STICKY
    }
}
