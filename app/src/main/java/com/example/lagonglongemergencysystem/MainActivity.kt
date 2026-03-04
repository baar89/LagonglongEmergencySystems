package com.example.lagonglongemergencysystem

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private var userId: String? = null
    private var userToken: String? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var currentPhotoPath: String? = null
    private var currentVideoPath: String? = null
    private var selectedIncidentType: String? = null
    private var photoUri: Uri? = null
    private var videoUri: Uri? = null

    // State to track if we should upload after a settings resolution
    private var isReporting = false

    private lateinit var loadingOverlay: RelativeLayout
    private lateinit var successPopup: RelativeLayout
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var notifRedDot: View
    
    private lateinit var rvRecentReports: RecyclerView
    private lateinit var tvEmptyRecent: TextView
    private lateinit var recentAdapter: ReportAdapter
    private val recentReportsList = mutableListOf<Report>()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pollingRunnable = object : Runnable {
        override fun run() {
            if (userId != null && userToken != null) {
                checkUnreadNotifications()
                fetchRecentReports()
            }
            mainHandler.postDelayed(this, 5000) // 5 seconds for realtime feel
        }
    }

    private val locationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == LocationManager.PROVIDERS_CHANGED_ACTION) {
                val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val isGpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                if (!isGpsEnabled) {
                    checkLocationSettings()
                }
            }
        }
    }

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) launchVideoCamera()
        else Toast.makeText(this, "Photo required for report", Toast.LENGTH_SHORT).show()
    }

    private val takeVideoLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            // Show the confirmation dialog before acquiring location and uploading
            showConfirmationDialog()
        }
    }

    private val requestCameraPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        if (permissions[Manifest.permission.CAMERA] == true) launchCamera()
    }

    private val requestLocationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) checkLocationSettings()
    }

    private val requestNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            EmergencyPollingService.start(this)
        }
    }

    private val resolutionLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            if (isReporting) {
                getCurrentLocationAndUpload()
                isReporting = false
            }
        } else if (isReporting) {
            Toast.makeText(this, "Location must be enabled to send report", Toast.LENGTH_LONG).show()
            isReporting = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        drawerLayout = findViewById(R.id.drawer_layout)
        loadingOverlay = findViewById(R.id.layout_loading)
        successPopup = findViewById(R.id.layout_success_popup)
        notifRedDot = findViewById(R.id.notif_red_dot)
        
        rvRecentReports = findViewById(R.id.rv_recent_reports)
        tvEmptyRecent = findViewById(R.id.tv_empty_recent)

        val sharedPref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        userId = intent.getStringExtra("USER_ID") ?: sharedPref.getString("USER_ID", null)
        userToken = intent.getStringExtra("USER_TOKEN") ?: sharedPref.getString("USER_TOKEN", null)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        // Setup Recent Reports RecyclerView
        rvRecentReports.layoutManager = LinearLayoutManager(this)
        recentAdapter = ReportAdapter(emptyList())
        rvRecentReports.adapter = recentAdapter

        // Setup Drawer Toggle
        findViewById<ImageView>(R.id.btn_open_drawer).setOnClickListener {
            drawerLayout.openDrawer(GravityCompat.START)
        }

        // Setup Notification Bell
        findViewById<ImageView>(R.id.btn_notifications).setOnClickListener {
            showNotificationsDialog()
        }

        findViewById<Button>(R.id.btn_report_menu).setOnClickListener { view ->
            val popup = PopupMenu(this, view)
            popup.menu.add("Fire")
            popup.menu.add("Accident")
            popup.menu.add("Landslide")
            popup.setOnMenuItemClickListener { item ->
                selectedIncidentType = item.title.toString().lowercase(Locale.ROOT)
                checkCameraPermissionAndLaunch()
                true
            }
            popup.show()
        }

        // Setup Navigation
        findViewById<View>(R.id.nav_reports).setOnClickListener {
            startActivity(Intent(this, ReportsActivity::class.java))
        }
        
        findViewById<View>(R.id.btn_view_all_reports).setOnClickListener {
            startActivity(Intent(this, ReportsActivity::class.java))
        }

        findViewById<View>(R.id.nav_profile).setOnClickListener {
            Toast.makeText(this, "Profile coming soon", Toast.LENGTH_SHORT).show()
        }

        // Logout in Drawer
        findViewById<View>(R.id.btn_main_logout).setOnClickListener {
            logoutUser()
        }

        findViewById<Button>(R.id.btn_success_close).setOnClickListener {
            successPopup.visibility = View.GONE
            fetchRecentReports() 
        }

        // Fetch User Data
        if (userId != null && userToken != null) {
            fetchUserData()
            fetchRecentReports()
            checkNotificationPermission()
            
            // Start the background polling service
            EmergencyPollingService.start(this)
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                EmergencyPollingService.start(this)
            }
        } else {
            EmergencyPollingService.start(this)
        }
    }

    private fun showConfirmationDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_confirm_report)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        
        val layoutParams = WindowManager.LayoutParams()
        layoutParams.copyFrom(dialog.window?.attributes)
        layoutParams.width = (resources.displayMetrics.widthPixels * 0.90).toInt()
        dialog.window?.attributes = layoutParams

        val cbAccept = dialog.findViewById<CheckBox>(R.id.cb_accept_terms)
        val btnConfirm = dialog.findViewById<Button>(R.id.btn_confirm_submit)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_cancel_submit)

        cbAccept.setOnCheckedChangeListener { _, isChecked ->
            btnConfirm.isEnabled = isChecked
            btnConfirm.alpha = if (isChecked) 1.0f else 0.5f
        }

        btnConfirm.setOnClickListener {
            dialog.dismiss()
            isReporting = true
            checkLocationPermissionAndSettings()
        }

        btnCancel.setOnClickListener {
            dialog.dismiss()
            Toast.makeText(this, "Report cancelled", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun fetchRecentReports() {
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/incident_reports/records?filter=(users='$userId')&sort=-created&perPage=3")
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e("FETCH_RECENT", "Failed: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
                        val json = JSONObject(body)
                        val items = json.getJSONArray("items")
                        val reports = mutableListOf<Report>()
                        for (i in 0 until items.length()) {
                            val obj = items.getJSONObject(i)
                            reports.add(Report(
                                obj.getString("id"),
                                obj.getString("type"),
                                obj.getString("status"),
                                obj.getString("created"),
                                obj.optString("latitude", "0.0"),
                                obj.optString("longitude", "0.0")
                            ))
                        }
                        runOnUiThread {
                            recentReportsList.clear()
                            recentReportsList.addAll(reports)
                            recentAdapter.updateList(recentReportsList)
                            tvEmptyRecent.visibility = if (reports.isEmpty()) View.VISIBLE else View.GONE
                        }
                    } catch (e: Exception) {
                        Log.e("FETCH_RECENT", "Error: ${e.message}")
                    }
                }
            }
        })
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
                            notifRedDot.visibility = if (totalItems > 0) View.VISIBLE else View.GONE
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
            override fun onFailure(call: Call, e: IOException) {
                Log.e("CREATE_NOTIF", "Failed: ${e.message}")
            }
            override fun onResponse(call: Call, response: Response) {
                val responseBody = response.body?.string()
                if (response.isSuccessful && responseBody != null) {
                    val createdId = try {
                        JSONObject(responseBody).getString("id")
                    } catch (e: Exception) { null }

                    runOnUiThread { 
                        checkUnreadNotifications() 
                        
                        // Add the created ID to the exclusion set synchronously to avoid race with service
                        if (createdId != null) {
                            val pref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
                            val notifiedSet = pref.getStringSet("PUSH_NOTIFIED_IDS", mutableSetOf()) ?: mutableSetOf()
                            val newNotifiedSet = notifiedSet.toMutableSet()
                            newNotifiedSet.add(createdId)
                            pref.edit().putStringSet("PUSH_NOTIFIED_IDS", newNotifiedSet).commit() // Synchronous write
                        }

                        // Show notification for manual events (e.g., Report Submitted)
                        NotificationHelper.showNotification(this@MainActivity, title, message)
                    }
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
        val tvEmpty = dialog.findViewById<TextView>(R.id.tv_empty_notifications)
        val btnClose = dialog.findViewById<ImageView>(R.id.btn_close_notifications)
        val btnMarkAllRead = dialog.findViewById<TextView>(R.id.btn_mark_all_read)

        btnClose.setOnClickListener { dialog.dismiss() }
        fetchNotifications(rvNotif, tvEmpty)
        
        btnMarkAllRead?.setOnClickListener {
            markAllNotificationsAsReadInDB()
            dialog.dismiss()
        }
        
        dialog.show()
    }

    private fun markAllNotificationsAsReadInDB() {
        // First fetch unread notification IDs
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
                runOnUiThread { Toast.makeText(this@MainActivity, "Failed to connect to server", Toast.LENGTH_SHORT).show() }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
                        val json = JSONObject(body)
                        val items = json.getJSONArray("items")
                        if (items.length() == 0) {
                            runOnUiThread { 
                                notifRedDot.visibility = View.GONE
                                Toast.makeText(this@MainActivity, "No unread notifications", Toast.LENGTH_SHORT).show() 
                            }
                            return
                        }
                        
                        for (i in 0 until items.length()) {
                            val id = items.getJSONObject(i).getString("id")
                            updateNotificationReadStatus(id)
                        }
                        
                        runOnUiThread {
                            notifRedDot.visibility = View.GONE
                            Toast.makeText(this@MainActivity, "Marking all as read...", Toast.LENGTH_SHORT).show()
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
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {}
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
                                obj.getString("id"),
                                obj.getString("title"),
                                obj.getString("message"),
                                obj.optString("type", "resolved"),
                                obj.getBoolean("is_read"),
                                obj.getString("created")
                            ))
                        }
                        runOnUiThread {
                            if (notifList.isEmpty()) {
                                emptyText.visibility = View.VISIBLE
                            } else {
                                emptyText.visibility = View.GONE
                                recyclerView.layoutManager = LinearLayoutManager(this@MainActivity)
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

    private fun fetchUserData() {
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/users/records/$userId")
            .addHeader("Authorization", "Bearer $userToken")
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    try {
                        val userJson = JSONObject(body)
                        val firstName = userJson.optString("first_name", "")
                        val lastName = userJson.optString("last_name", "")
                        val baranggay = userJson.optString("baranggay", "")
                        val municipality = userJson.optString("municipality", "")
                        val selfie = userJson.optString("selfie", "")

                        runOnUiThread {
                            val fullName = "$firstName $lastName"
                            findViewById<TextView>(R.id.tv_welcome_name).text = "Welcome back, $firstName!"
                            findViewById<TextView>(R.id.tv_profile_name).text = fullName
                            findViewById<TextView>(R.id.tv_profile_address).text = "$baranggay, $municipality"

                            if (selfie.isNotEmpty()) {
                                val selfieUrl = "${ApiClient.BASE_URL}/api/files/users/$userId/$selfie"
                                loadSelfie(selfieUrl)
                            }
                        }
                    } catch (e: Exception) { }
                }
            }
        })
    }

    private fun loadSelfie(url: String) {
        val request = Request.Builder().url(url).build()
        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { }
            override fun onResponse(call: Call, response: Response) {
                val inputStream = response.body?.byteStream()
                if (response.isSuccessful && inputStream != null) {
                    val bitmap = BitmapFactory.decodeStream(inputStream)
                    runOnUiThread {
                        findViewById<ImageView>(R.id.iv_user_avatar).setImageBitmap(bitmap)
                    }
                }
            }
        })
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
        
        // Stop the service on logout
        stopService(Intent(this, EmergencyPollingService::class.java))

        startActivity(Intent(this, LandingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(locationReceiver, IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION))
        mainHandler.post(pollingRunnable)
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(locationReceiver)
        mainHandler.removeCallbacks(pollingRunnable)
    }

    override fun onResume() {
        super.onResume()
        checkLocationPermissionAndSettings()
    }

    private fun checkCameraPermissionAndLaunch() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCamera()
        } else {
            requestCameraPermission.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    private fun launchCamera() {
        val photoFile: File? = try { createImageFile() } catch (ex: IOException) { null }
        photoFile?.also {
            val uri = FileProvider.getUriForFile(this, "com.example.lagonglongemergencysystem.fileprovider", it)
            photoUri = uri
            takePictureLauncher.launch(uri)
        }
    }

    private fun launchVideoCamera() {
        val videoFile: File? = try { createVideoFile() } catch (ex: IOException) { null }
        videoFile?.also {
            val uri = FileProvider.getUriForFile(this, "com.example.lagonglongemergencysystem.fileprovider", it)
            videoUri = uri
            val videoIntent = Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                putExtra(MediaStore.EXTRA_SIZE_LIMIT, 20971520L) 
                putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0)  
            }
            takeVideoLauncher.launch(videoIntent)
        }
    }

    private fun checkLocationPermissionAndSettings() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            checkLocationSettings()
        } else {
            requestLocationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun checkLocationSettings() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10000).build()
        val builder = LocationSettingsRequest.Builder().addLocationRequest(locationRequest)
        val settingsClient = LocationServices.getSettingsClient(this)
        val task = settingsClient.checkLocationSettings(builder.build())

        task.addOnSuccessListener {
            if (isReporting) {
                getCurrentLocationAndUpload()
                isReporting = false
            }
        }

        task.addOnFailureListener { exception ->
            if (exception is ResolvableApiException) {
                try {
                    val intentSenderRequest = IntentSenderRequest.Builder(exception.resolution).build()
                    resolutionLauncher.launch(intentSenderRequest)
                } catch (sendEx: IntentSender.SendIntentException) { }
            } else if (isReporting) {
                Toast.makeText(this, "Enable location to send report", Toast.LENGTH_LONG).show()
                isReporting = false
            }
        }
    }

    private fun isGooglePlayServicesAvailable(): Boolean {
        val googleApiAvailability = GoogleApiAvailability.getInstance()
        val resultCode = googleApiAvailability.isGooglePlayServicesAvailable(this)
        return resultCode == ConnectionResult.SUCCESS
    }

    private fun getCurrentLocationAndUpload() {
        loadingOverlay.visibility = View.VISIBLE
        try {
            if (isGooglePlayServicesAvailable()) {
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { location ->
                        if (location != null) uploadToPocketBase(location)
                        else getFallbackLocation()
                    }
                    .addOnFailureListener { getFallbackLocation() }
            } else {
                getFallbackLocation()
            }
        } catch (e: Exception) {
            getFallbackLocation()
        }
    }

    private fun getFallbackLocation() {
        val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            val isGpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            if (!isGpsEnabled) {
                loadingOverlay.visibility = View.GONE
                checkLocationSettings() 
                return
            }

            var location: Location? = null
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                location = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: 
                           locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            }

            if (location != null) uploadToPocketBase(location)
            else {
                loadingOverlay.visibility = View.GONE
                Toast.makeText(this, "Acquiring location...", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            loadingOverlay.visibility = View.GONE
        }
    }

    private fun uploadToPocketBase(location: Location) {
        val imgFile = File(currentPhotoPath ?: "")
        val vidFile = File(currentVideoPath ?: "")

        if (userId == null || userToken == null) {
            loadingOverlay.visibility = View.GONE
            Toast.makeText(this, "Session expired", Toast.LENGTH_LONG).show()
            return
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .build()

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val currentDateTime = sdf.format(Date())

        val requestBodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("users", userId!!)
            .addFormDataPart("type", selectedIncidentType ?: "fire")
            .addFormDataPart("status", "pending")
            .addFormDataPart("latitude", String.format(Locale.US, "%.6f", location.latitude))
            .addFormDataPart("longitude", String.format(Locale.US, "%.6f", location.longitude))
            .addFormDataPart("date_time", currentDateTime)

        val compressedImage = compressImage(imgFile.absolutePath)
        if (compressedImage != null) {
            requestBodyBuilder.addFormDataPart("incident_image", "photo.jpg", compressedImage.toRequestBody("image/jpeg".toMediaType()))
        } else if (imgFile.exists()) {
            requestBodyBuilder.addFormDataPart("incident_image", "photo.jpg", imgFile.asRequestBody("image/jpeg".toMediaType()))
        }

        if (vidFile.exists() && vidFile.length() > 0) {
            if (vidFile.length() <= 20971520L) {
                requestBodyBuilder.addFormDataPart("incident_video", "video.mp4", vidFile.asRequestBody("video/mp4".toMediaType()))
            }
        }

        val baseUrl = ApiClient.BASE_URL.removeSuffix("/")
        val request = Request.Builder()
            .url("$baseUrl/api/collections/incident_reports/records")
            .addHeader("Authorization", "Bearer $userToken")
            .post(requestBodyBuilder.build())
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    loadingOverlay.visibility = View.GONE
                    Toast.makeText(this@MainActivity, "Upload failed", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                runOnUiThread {
                    loadingOverlay.visibility = View.GONE
                    if (response.isSuccessful) {
                        createNotificationRecord(
                            "Report Submitted",
                            "Your ${selectedIncidentType ?: "incident"} report has been submitted successfully.",
                            "submitted"
                        )
                        successPopup.visibility = View.VISIBLE 
                    } else {
                        Toast.makeText(this@MainActivity, "Server Error: ${response.code}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })
    }

    private fun compressImage(filePath: String): ByteArray? {
        return try {
            val options = BitmapFactory.Options().apply { inSampleSize = 4 }
            val bitmap = BitmapFactory.decodeFile(filePath, options) ?: return null
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 40, stream)
            stream.toByteArray()
        } catch (e: Exception) { null }
    }

    @Throws(IOException::class)
    private fun createImageFile(): File {
        val file = File.createTempFile("IMG_", ".jpg", getExternalFilesDir(Environment.DIRECTORY_PICTURES))
        currentPhotoPath = file.absolutePath
        return file
    }

    @Throws(IOException::class)
    private fun createVideoFile(): File {
        val file = File.createTempFile("VID_", ".mp4", getExternalFilesDir(Environment.DIRECTORY_MOVIES))
        currentVideoPath = file.absolutePath
        return file
    }
}
