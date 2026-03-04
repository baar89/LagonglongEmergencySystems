package com.example.lagonglongemergencysystem

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat

object NotificationHelper {
    private const val CHANNEL_ID = "emergency_alerts_v5"
    private const val CHANNEL_NAME = "Emergency Alerts"

    /**
     * Shows a system notification with strict deduplication.
     * @param notifId The unique ID from the database (e.g., notification record ID or report_id+status).
     * @param timestamp The time the event occurred in milliseconds.
     */
    @Synchronized
    fun showNotification(context: Context, title: String, message: String, notifId: String? = null, timestamp: Long? = null) {
        val sharedPref = context.getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        
        // 1. Strict Duplication Check
        if (notifId != null) {
            val notifiedSet = sharedPref.getStringSet("PUSH_NOTIFIED_IDS", mutableSetOf()) ?: mutableSetOf()
            if (notifiedSet.contains(notifId)) {
                Log.d("NotificationHelper", "Blocked duplicate notification: $notifId")
                return
            }
            
            // Mark as notified immediately using synchronous commit to prevent race conditions
            val newNotifiedSet = notifiedSet.toMutableSet()
            newNotifiedSet.add(notifId)
            sharedPref.edit().putStringSet("PUSH_NOTIFIED_IDS", newNotifiedSet).commit() 
        }

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 2. Channel Setup
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = notificationManager.getNotificationChannel(CHANNEL_ID) ?: NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical alerts for emergencies and updates"
                enableLights(true)
                lightColor = Color.RED
                enableVibration(true)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null)
                setShowBadge(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        
        val pendingIntent = PendingIntent.getActivity(
            context, System.currentTimeMillis().toInt(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 3. Build Notification
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(true)

        if (timestamp != null) {
            builder.setWhen(timestamp)
        }

        // Use the string's hashcode as a consistent ID for the system tray
        val systemId = notifId?.hashCode() ?: System.currentTimeMillis().toInt()
        notificationManager.notify(systemId, builder.build())
        Log.d("NotificationHelper", "Notification Posted: $title (ID: $notifId, When: $timestamp)")
    }
}
