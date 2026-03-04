package com.example.lagonglongemergencysystem

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class EmergencyPollingService : Service() {

    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.d("EmergencyService", "Service Created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("EmergencyService", "Service Started")
        startForegroundService()
        startPolling()
        return START_STICKY
    }

    private fun startForegroundService() {
        val channelId = "emergency_monitor_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Emergency Monitor",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Monitoring for emergency updates"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Emergency Alert System")
            .setContentText("Monitoring for status updates...")
            .setSmallIcon(R.drawable.app_logo)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(1001, notification)
            }
        } catch (e: Exception) {
            startForeground(1001, notification)
        }
    }

    private var isPolling = false
    private fun startPolling() {
        if (isPolling) return
        isPolling = true
        
        scheduler.scheduleWithFixedDelay({
            try {
                pollForEverything()
            } catch (e: Exception) {
                Log.e("EmergencyService", "Polling Error: ${e.message}")
            }
        }, 0, 20, TimeUnit.SECONDS)
    }

    private fun pollForEverything() {
        val sharedPref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        val userId = sharedPref.getString("USER_ID", null) ?: return
        val userToken = sharedPref.getString("USER_TOKEN", null) ?: return

        syncIncidentStatus(userId, userToken)
        checkNewNotifications(userId, userToken)
        enforceNotificationLimit(userId, userToken)
    }

    private fun syncIncidentStatus(userId: String, userToken: String) {
        val url = ApiClient.BASE_URL.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegments("api/collections/incident_reports/records")
            ?.addQueryParameter("filter", "(users='$userId' && status!='pending')")
            ?.addQueryParameter("sort", "-updated")
            ?.build() ?: return

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string()
            if (response.isSuccessful && body != null) {
                val json = JSONObject(body)
                val items = json.getJSONArray("items")
                val pref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
                val notifiedKey = "NOTIFIED_INCIDENTS_V2"
                val notifiedStates = pref.getStringSet(notifiedKey, mutableSetOf()) ?: mutableSetOf()
                val newNotifiedStates = notifiedStates.toMutableSet()
                var hasNewNotif = false

                for (i in 0 until items.length()) {
                    val incident = items.getJSONObject(i)
                    val incidentId = incident.getString("id")
                    val status = incident.getString("status")
                    val type = incident.getString("type")
                    val updated = incident.getString("updated")
                    val stateKey = "${incidentId}_$status"

                    if (!notifiedStates.contains(stateKey)) {
                        val title = if (status == "resolved") "Incident Resolved" else "Incident Update"
                        val msg = "Your report for $type is now $status."
                        val timestamp = parsePocketBaseDate(updated)

                        val createdId = createNotificationRecordSync(userId, userToken, title, msg, status)
                        NotificationHelper.showNotification(this, title, msg, createdId ?: stateKey, timestamp)

                        newNotifiedStates.add(stateKey)
                        hasNewNotif = true
                    }
                }

                if (hasNewNotif) {
                    pref.edit().putStringSet(notifiedKey, newNotifiedStates).apply()
                }
            }
        }
    }

    private fun checkNewNotifications(userId: String, userToken: String) {
        val url = ApiClient.BASE_URL.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegments("api/collections/notifications/records")
            ?.addQueryParameter("filter", "(user='$userId' && is_read=false)")
            ?.addQueryParameter("sort", "-created")
            ?.build() ?: return

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string()
            if (response.isSuccessful && body != null) {
                val json = JSONObject(body)
                val items = json.getJSONArray("items")
                val pref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
                val notifiedSet = pref.getStringSet("PUSH_NOTIFIED_IDS", mutableSetOf()) ?: mutableSetOf()
                
                for (i in 0 until items.length()) {
                    val notif = items.getJSONObject(i)
                    val id = notif.getString("id")
                    val created = notif.getString("created")
                    
                    if (!notifiedSet.contains(id)) {
                        val timestamp = parsePocketBaseDate(created)
                        NotificationHelper.showNotification(
                            this,
                            notif.getString("title"),
                            notif.getString("message"),
                            id,
                            timestamp
                        )
                    }
                }
            }
        }
    }

    private fun enforceNotificationLimit(userId: String, userToken: String) {
        val url = ApiClient.BASE_URL.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegments("api/collections/notifications/records")
            ?.addQueryParameter("filter", "(user='$userId')")
            ?.addQueryParameter("sort", "created") // Oldest first
            ?.addQueryParameter("perPage", "50")
            ?.build() ?: return

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string()
            if (response.isSuccessful && body != null) {
                val json = JSONObject(body)
                val totalItems = json.getInt("totalItems")
                if (totalItems >= 20) {
                    val items = json.getJSONArray("items")
                    if (items.length() > 0) {
                        val oldestId = items.getJSONObject(0).getString("id")
                        deleteNotification(oldestId, userToken)
                    }
                }
            }
        }
    }

    private fun deleteNotification(id: String, userToken: String) {
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/notifications/records/$id")
            .addHeader("Authorization", "Bearer $userToken")
            .delete()
            .build()
        
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                Log.d("EmergencyService", "Deleted oldest notification: $id")
            }
        }
    }

    private fun parsePocketBaseDate(dateStr: String): Long? {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            sdf.parse(dateStr)?.time
        } catch (e: Exception) {
            try {
                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                sdf.parse(dateStr)?.time
            } catch (e2: Exception) { null }
        }
    }

    private fun createNotificationRecordSync(userId: String, userToken: String, title: String, message: String, type: String): String? {
        val json = JSONObject().apply {
            put("user", userId)
            put("title", title)
            put("message", message)
            put("type", type)
            put("is_read", false)
        }
        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/notifications/records")
            .addHeader("Authorization", "Bearer $userToken")
            .post(body)
            .build()
        
        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val responseBody = response.body?.string()
                    if (responseBody != null) {
                        JSONObject(responseBody).getString("id")
                    } else null
                } else null
            }
        } catch (e: Exception) {
            Log.e("EmergencyService", "Error creating notification record", e)
            null
        }
    }

    override fun onDestroy() {
        Log.d("EmergencyService", "Service Destroyed")
        scheduler.shutdownNow()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, EmergencyPollingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
