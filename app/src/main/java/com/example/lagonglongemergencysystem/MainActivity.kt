package com.example.lagonglongemergencysystem

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.PopupMenu
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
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

    // Indicator UI
    private lateinit var loadingOverlay: RelativeLayout
    private lateinit var successPopup: RelativeLayout

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) launchVideoCamera()
        else Toast.makeText(this, "Photo required for report", Toast.LENGTH_SHORT).show()
    }

    private val takeVideoLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        checkLocationPermissionAndUpload()
    }

    private val requestCameraPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        if (permissions[Manifest.permission.CAMERA] == true) launchCamera()
    }

    private val requestLocationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) getCurrentLocationAndUpload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        loadingOverlay = findViewById(R.id.layout_loading)
        successPopup = findViewById(R.id.layout_success_popup)

        val sharedPref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        userId = intent.getStringExtra("USER_ID") ?: sharedPref.getString("USER_ID", null)
        userToken = intent.getStringExtra("USER_TOKEN") ?: sharedPref.getString("USER_TOKEN", null)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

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

        findViewById<Button>(R.id.btn_main_logout).setOnClickListener {
            val pref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
            pref.edit().clear().apply()
            startActivity(Intent(this, LandingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
            finish()
        }

        // Close button for Success Popup
        findViewById<Button>(R.id.btn_success_close).setOnClickListener {
            successPopup.visibility = View.GONE
        }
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

    private fun checkLocationPermissionAndUpload() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            getCurrentLocationAndUpload()
        } else {
            requestLocationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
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
                        else {
                            getFallbackLocation()
                        }
                    }
                    .addOnFailureListener {
                        getFallbackLocation()
                    }
            } else {
                getFallbackLocation()
            }
        } catch (e: Exception) {
            Log.e("LOCATION_ERROR", "FusedLocation error, trying fallback", e)
            getFallbackLocation()
        }
    }

    private fun getFallbackLocation() {
        val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            val isGpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val isNetworkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

            if (!isGpsEnabled && !isNetworkEnabled) {
                loadingOverlay.visibility = View.GONE
                Toast.makeText(this, "Please enable GPS/Location in settings", Toast.LENGTH_LONG).show()
                return
            }

            // Try GPS first, then Network
            var location: Location? = null
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                if (isGpsEnabled) {
                    location = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                }
                if (location == null && isNetworkEnabled) {
                    location = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                }
            }

            if (location != null) {
                uploadToPocketBase(location)
            } else {
                loadingOverlay.visibility = View.GONE
                Toast.makeText(this, "Could not get accurate location. Try opening Maps first.", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            loadingOverlay.visibility = View.GONE
            Log.e("FALLBACK_LOCATION", "Error getting fallback location", e)
            Toast.makeText(this, "Location Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun uploadToPocketBase(location: Location) {
        val imgFile = File(currentPhotoPath ?: "")
        val vidFile = File(currentVideoPath ?: "")

        if (userId == null || userToken == null) {
            loadingOverlay.visibility = View.GONE
            Toast.makeText(this, "Session expired, please login again", Toast.LENGTH_LONG).show()
            return
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .build()

        val requestBodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("users", userId!!)
            .addFormDataPart("type", selectedIncidentType ?: "fire")
            .addFormDataPart("status", "pending")
            .addFormDataPart("latitude", String.format(Locale.US, "%.6f", location.latitude))
            .addFormDataPart("longitude", String.format(Locale.US, "%.6f", location.longitude))

        val compressedImage = compressImage(imgFile.absolutePath)
        if (compressedImage != null) {
            requestBodyBuilder.addFormDataPart("incident_image", "photo.jpg", compressedImage.toRequestBody("image/jpeg".toMediaType()))
        } else if (imgFile.exists()) {
            requestBodyBuilder.addFormDataPart("incident_image", "photo.jpg", imgFile.asRequestBody("image/jpeg".toMediaType()))
        }

        if (vidFile.exists() && vidFile.length() > 0) {
            if (vidFile.length() <= 20971520L) {
                requestBodyBuilder.addFormDataPart("incident_video", "video.mp4", vidFile.asRequestBody("video/mp4".toMediaType()))
            } else {
                runOnUiThread { Toast.makeText(this, "Video too large (Max 20MB), skipping...", Toast.LENGTH_SHORT).show() }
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
                    Toast.makeText(this@MainActivity, "Upload failed: Network error", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                runOnUiThread {
                    loadingOverlay.visibility = View.GONE
                    if (response.isSuccessful) {
                        successPopup.visibility = View.VISIBLE 
                    } else {
                        Log.e("POCKETBASE_ERROR", "Code: ${response.code} | Response: $body")
                        Toast.makeText(this@MainActivity, "Server Error: ${response.code}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })
    }

    private fun compressImage(filePath: String): ByteArray? {
        return try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = 4
            }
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