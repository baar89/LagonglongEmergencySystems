package com.example.lagonglongemergencysystem

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class ReportsActivity : AppCompatActivity() {

    private var rvReports: RecyclerView? = null
    private var adapter: ReportAdapter? = null
    private var progressBar: ProgressBar? = null
    private var tvEmpty: TextView? = null
    private var notifRedDot: View? = null
    private var drawerLayout: DrawerLayout? = null
    
    private var allReports = mutableListOf<Report>()
    private var userId: String? = null
    private var userToken: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pollingRunnable = object : Runnable {
        override fun run() {
            if (userId != null && userToken != null) {
                checkUnreadNotifications()
                syncIncidentStatusNotifications()
                fetchUserReports(silent = true)
            }
            mainHandler.postDelayed(this, 5000) // 5 seconds for realtime
        }
    }

    private val requestNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            NotificationWorker.setupPeriodicWork(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_reports)

            drawerLayout = findViewById(R.id.drawer_layout)
            val sharedPref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
            userId = sharedPref.getString("USER_ID", null)
            userToken = sharedPref.getString("USER_TOKEN", null)

            rvReports = findViewById(R.id.rv_reports)
            progressBar = findViewById(R.id.progress_bar)
            tvEmpty = findViewById(R.id.tv_empty_reports)
            notifRedDot = findViewById(R.id.notif_red_dot)

            rvReports?.layoutManager = LinearLayoutManager(this)
            adapter = ReportAdapter(emptyList())
            rvReports?.adapter = adapter

            setupFilters()
            setupNavigation()
            
            findViewById<View>(R.id.btn_open_drawer)?.setOnClickListener {
                drawerLayout?.openDrawer(GravityCompat.START)
            }
            findViewById<ImageView>(R.id.btn_notifications)?.setOnClickListener { showNotificationsDialog() }

            // Safe logout listener
            findViewById<View>(R.id.btn_main_logout)?.setOnClickListener {
                logoutUser()
            }

            if (userId != null && userToken != null) {
                fetchUserReports()
                checkUnreadNotifications()
                checkNotificationPermission()
            } else {
                Log.e("REPORTS_ACT", "User ID or Token is null")
            }
        } catch (e: Exception) {
            Log.e("REPORTS_CRASH", "Error in onCreate", e)
            Toast.makeText(this, "Error loading reports screen", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                NotificationWorker.setupPeriodicWork(this)
            }
        } else {
            NotificationWorker.setupPeriodicWork(this)
        }
    }

    private fun logoutUser() {
        val pref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        val isRemembered = pref.getBoolean("REMEMBER_ME", false)
        val savedEmail = pref.getString("SAVED_EMAIL", "")
        val savedPassword = pref.getString("SAVED_PASSWORD", "")

        with(pref.edit()) {
            clear()
            if (isRemembered) {
                putBoolean("REMEMBER_ME", true)
                putString("SAVED_EMAIL", savedEmail)
                putString("SAVED_PASSWORD", savedPassword)
            }
            apply()
        }

        startActivity(Intent(this, LandingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    private fun setupNavigation() {
        findViewById<View>(R.id.nav_dashboard)?.setOnClickListener {
            finish()
        }
        findViewById<View>(R.id.nav_profile)?.setOnClickListener {
            Toast.makeText(this, "Profile coming soon", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.nav_reports)?.setOnClickListener {
            // Already here
        }
    }

    private fun checkUnreadNotifications() {
        val url = "${ApiClient.BASE_URL}/api/collections/notifications/records".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("filter", "(user='$userId' && is_read=false)")
            ?.addQueryParameter("fields", "id")
            ?.build()

        if (url == null) return

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
                        val json = JSONObject(body)
                        val totalItems = json.optInt("totalItems", 0)
                        runOnUiThread {
                            notifRedDot?.visibility = if (totalItems > 0) View.VISIBLE else View.GONE
                        }
                    } catch (e: Exception) { }
                }
            }
        })
    }

    private fun syncIncidentStatusNotifications() {
        val url = "${ApiClient.BASE_URL}/api/collections/incident_reports/records".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("filter", "(users='$userId' && status!='pending')")
            ?.addQueryParameter("sort", "-updated")
            ?.build()

        if (url == null) return

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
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
                            
                            val stateKey = "${incidentId}_$status"

                            if (!notifiedStates.contains(stateKey)) {
                                val title = if (status == "resolved") "Incident Resolved" else "Incident Update"
                                val msg = "Your report for $type is now $status."
                                createNotificationRecord(title, msg, status)
                                newNotifiedStates.add(stateKey)
                                hasNewNotif = true
                            }
                        }

                        if (hasNewNotif) {
                            pref.edit().putStringSet(notifiedKey, newNotifiedStates).apply()
                        }
                    } catch (e: Exception) { }
                }
            }
        })
    }

    private fun createNotificationRecord(title: String, message: String, type: String) {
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

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { }
            override fun onResponse(call: Call, response: Response) {
                if (response.isSuccessful) {
                    runOnUiThread { checkUnreadNotifications() }
                }
            }
        })
    }

    private fun showNotificationsDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_notifications)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        
        val layoutParams = WindowManager.LayoutParams()
        layoutParams.copyFrom(dialog.window?.attributes)
        layoutParams.width = (resources.displayMetrics.widthPixels * 0.95).toInt()
        dialog.window?.attributes = layoutParams

        val rvNotif = dialog.findViewById<RecyclerView>(R.id.rv_notifications)
        val tvEmptyNotif = dialog.findViewById<TextView>(R.id.tv_empty_notifications)
        val btnClose = dialog.findViewById<ImageView>(R.id.btn_close_notifications)
        val btnMarkAllRead = dialog.findViewById<TextView>(R.id.btn_mark_all_read)

        btnClose?.setOnClickListener { dialog.dismiss() }
        
        if (rvNotif != null && tvEmptyNotif != null) {
            fetchNotifications(rvNotif, tvEmptyNotif)
        }

        btnMarkAllRead?.setOnClickListener {
            markAllNotificationsAsReadInDB()
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun markAllNotificationsAsReadInDB() {
        val url = "${ApiClient.BASE_URL}/api/collections/notifications/records".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("filter", "(user='$userId' && is_read=false)")
            ?.addQueryParameter("fields", "id")
            ?.build()

        if (url == null) return

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { Toast.makeText(this@ReportsActivity, "Failed to connect to server", Toast.LENGTH_SHORT).show() }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
                        val json = JSONObject(body)
                        val items = json.getJSONArray("items")
                        if (items.length() == 0) {
                            runOnUiThread { 
                                notifRedDot?.visibility = View.GONE
                                Toast.makeText(this@ReportsActivity, "No unread notifications", Toast.LENGTH_SHORT).show() 
                            }
                            return
                        }
                        
                        for (i in 0 until items.length()) {
                            val id = items.getJSONObject(i).getString("id")
                            updateNotificationReadStatus(id)
                        }
                        
                        runOnUiThread {
                            notifRedDot?.visibility = View.GONE
                            Toast.makeText(this@ReportsActivity, "Marking all as read...", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        Log.e("MARK_READ", "Parse error", e)
                    }
                }
            }
        })
    }

    private fun updateNotificationReadStatus(id: String) {
        val json = JSONObject().apply { put("is_read", true) }
        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/notifications/records/$id")
            .addHeader("Authorization", "Bearer $userToken")
            .patch(body)
            .build()
            
        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e("UPDATE_READ", "Failed for $id", e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (response.isSuccessful) {
                    Log.d("UPDATE_READ", "Success for $id")
                } else {
                    Log.e("UPDATE_READ", "Error ${response.code} for $id")
                }
            }
        })
    }

    private fun fetchNotifications(recyclerView: RecyclerView, emptyText: TextView) {
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/notifications/records?filter=(user='$userId')&sort=-created")
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { emptyText.visibility = View.VISIBLE }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
                        val json = JSONObject(body)
                        val items = json.getJSONArray("items")
                        val notifList = mutableListOf<Notification>()
                        for (i in 0 until items.length()) {
                            val obj = items.getJSONObject(i)
                            notifList.add(Notification(
                                obj.getString("id"), obj.getString("title"),
                                obj.getString("message"), obj.optString("type", "resolved"),
                                obj.getBoolean("is_read"), obj.getString("created")
                            ))
                        }
                        runOnUiThread {
                            if (notifList.isEmpty()) {
                                emptyText.visibility = View.VISIBLE
                            } else {
                                emptyText.visibility = View.GONE
                                recyclerView.layoutManager = LinearLayoutManager(this@ReportsActivity)
                                recyclerView.adapter = NotificationAdapter(notifList)
                            }
                        }
                    } catch (e: Exception) {
                        runOnUiThread { emptyText.visibility = View.VISIBLE }
                    }
                }
            }
        })
    }

    private fun setupFilters() {
        val btnAll = findViewById<MaterialButton>(R.id.filter_all)
        val btnPending = findViewById<MaterialButton>(R.id.filter_pending)
        val btnOngoing = findViewById<MaterialButton>(R.id.filter_ongoing)
        val btnResolved = findViewById<MaterialButton>(R.id.filter_resolved)

        val filterButtons = listOfNotNull(btnAll, btnPending, btnOngoing, btnResolved)

        fun updateFilterUI(selected: MaterialButton) {
            filterButtons.forEach { btn ->
                if (btn == selected) {
                    btn.setBackgroundColor(ContextCompat.getColor(this, R.color.primary_blue))
                    btn.setTextColor(ContextCompat.getColor(this, R.color.white))
                    btn.strokeWidth = 0
                } else {
                    btn.setBackgroundColor(ContextCompat.getColor(this, R.color.white))
                    btn.setTextColor(ContextCompat.getColor(this, R.color.text_grey))
                    btn.strokeWidth = 1
                }
            }
        }

        btnAll?.setOnClickListener { updateFilterUI(btnAll); adapter?.updateList(allReports) }
        btnPending?.setOnClickListener { updateFilterUI(btnPending); adapter?.updateList(allReports.filter { it.status.lowercase() == "pending" }) }
        btnOngoing?.setOnClickListener { updateFilterUI(btnOngoing); adapter?.updateList(allReports.filter { it.status.lowercase() == "ongoing" }) }
        btnResolved?.setOnClickListener { updateFilterUI(btnResolved); adapter?.updateList(allReports.filter { it.status.lowercase() == "resolved" }) }
    }

    private fun fetchUserReports(silent: Boolean = false) {
        if (!silent) progressBar?.visibility = View.VISIBLE
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/incident_reports/records?filter=(users='$userId')&sort=-created")
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { if (!silent) progressBar?.visibility = View.GONE }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                runOnUiThread {
                    if (!silent) progressBar?.visibility = View.GONE
                    if (response.isSuccessful && body != null) {
                        try {
                            val json = JSONObject(body)
                            val items = json.getJSONArray("items")
                            val newReports = mutableListOf<Report>()
                            for (i in 0 until items.length()) {
                                val obj = items.getJSONObject(i)
                                newReports.add(Report(
                                    obj.getString("id"),
                                    obj.getString("type"),
                                    obj.getString("status"),
                                    obj.getString("created"),
                                    obj.optString("latitude", "0.0"),
                                    obj.optString("longitude", "0.0")
                                ))
                            }
                            allReports.clear()
                            allReports.addAll(newReports)
                            adapter?.updateList(allReports)
                            tvEmpty?.visibility = if (allReports.isEmpty()) View.VISIBLE else View.GONE
                        } catch (e: Exception) {
                            Log.e("FETCH_REPORTS", "JSON Error: ${e.message}")
                        }
                    }
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        mainHandler.post(pollingRunnable)
    }

    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(pollingRunnable)
    }
}
