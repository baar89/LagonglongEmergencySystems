package com.example.lagonglongemergencysystem

import android.content.Context
import android.util.Log
import androidx.work.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class NotificationWorker(context: Context, workerParams: WorkerParameters) : Worker(context, workerParams) {

    override fun doWork(): Result {
        val sharedPref = applicationContext.getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        
        // Use a persistent way to check if user is logged in even after app close
        val userId = sharedPref.getString("USER_ID", null)
        val userToken = sharedPref.getString("USER_TOKEN", null)
        
        if (userId == null || userToken == null) {
            Log.d("NOTIF_WORKER", "User not logged in, skipping background check")
            return Result.success()
        }

        val url = "${ApiClient.BASE_URL}/api/collections/notifications/records?filter=(user='$userId' && is_read=false)&sort=-created&perPage=5"
        
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        try {
            val response = client.newCall(request).execute()
            val body = response.body?.string()
            
            if (response.isSuccessful && body != null) {
                val json = JSONObject(body)
                val items = json.getJSONArray("items")
                
                val notifiedSet = sharedPref.getStringSet("PUSH_NOTIFIED_IDS", mutableSetOf()) ?: mutableSetOf()
                val newNotifiedSet = notifiedSet.toMutableSet()
                var hasNew = false

                for (i in 0 until items.length()) {
                    val notif = items.getJSONObject(i)
                    val id = notif.getString("id")
                    val created = notif.getString("created")
                    
                    if (!notifiedSet.contains(id)) {
                        val timestamp = parsePocketBaseDate(created)
                        NotificationHelper.showNotification(
                            applicationContext,
                            notif.getString("title"),
                            notif.getString("message"),
                            id,
                            timestamp
                        )
                        newNotifiedSet.add(id)
                        hasNew = true
                    }
                }

                if (hasNew) {
                    sharedPref.edit().putStringSet("PUSH_NOTIFIED_IDS", newNotifiedSet).apply()
                }
            }
        } catch (e: Exception) {
            Log.e("NOTIF_WORKER", "Error fetching push notifications", e)
            return Result.retry() // Retry later if network fails
        }

        return Result.success()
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

    companion object {
        fun setupPeriodicWork(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            // Periodic work is the key for "outside the app" notifications
            val workRequest = PeriodicWorkRequestBuilder<NotificationWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "emergency_push_sync",
                ExistingPeriodicWorkPolicy.KEEP, // Keep existing so we don't reset the timer
                workRequest
            )
            Log.d("NOTIF_WORKER", "Periodic work scheduled")
        }
    }
}
