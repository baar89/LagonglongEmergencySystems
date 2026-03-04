package com.example.lagonglongemergencysystem

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.MediaStore
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*

class RegisterStepTwoActivity : BaseActivity() {

    private var firstName: String? = null
    private var middleName: String? = null
    private var lastName: String? = null
    private var extension: String? = null
    private var age: String? = null
    private var contact: String? = null
    private var baranggay: String? = null
    private var municipality: String? = null
    private var province: String? = null

    private var selfieBitmap: Bitmap? = null
    private var idBitmap: Bitmap? = null

    private var isPasswordVisible = false
    private var isConfirmVisible = false

    // OTP Logic Variables
    private var generatedOTP: String? = null
    private var isEmailVerified = false
    private var verifiedEmail: String? = null

    private val requestCameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            Toast.makeText(this, "Camera access granted!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Permission Denied.", Toast.LENGTH_SHORT).show()
        }
    }

    private val takeSelfie = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val image = result.data?.extras?.get("data") as Bitmap
            selfieBitmap = image
            findViewById<ImageView>(R.id.iv_selfie_preview).apply {
                setImageBitmap(image)
                setPadding(0, 0, 0, 0)
                scaleType = ImageView.ScaleType.CENTER_CROP
                imageTintList = null
            }
        }
    }

    private val takeIdPhoto = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val image = result.data?.extras?.get("data") as Bitmap
            idBitmap = image
            findViewById<ImageView>(R.id.iv_id_preview).apply {
                setImageBitmap(image)
                setPadding(0, 0, 0, 0)
                scaleType = ImageView.ScaleType.CENTER_CROP
                imageTintList = null
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register_step_two)

        // Data from Step 1
        firstName = intent.getStringExtra("first_name")
        middleName = intent.getStringExtra("middle_name")
        lastName = intent.getStringExtra("last_name")
        extension = intent.getStringExtra("extension")
        age = intent.getStringExtra("age")
        contact = intent.getStringExtra("contact")
        baranggay = intent.getStringExtra("baranggay") ?: intent.getStringExtra("barangay")
        municipality = intent.getStringExtra("municipality")
        province = intent.getStringExtra("province")

        val etEmail = findViewById<EditText>(R.id.reg_email)
        val etOTP = findViewById<EditText>(R.id.reg_otp)
        val otpContainer = findViewById<LinearLayout>(R.id.otp_container)
        val btnSendOTP = findViewById<MaterialButton>(R.id.btn_send_otp)
        val btnVerifyOTP = findViewById<MaterialButton>(R.id.btn_verify_otp)
        
        val etPassword = findViewById<EditText>(R.id.reg_password)
        val etConfirmPassword = findViewById<EditText>(R.id.reg_confirm_password)
        val btnRegister = findViewById<MaterialButton>(R.id.btn_register)
        val btnBack = findViewById<MaterialButton>(R.id.btn_back)
        val btnSelfie = findViewById<MaterialButton>(R.id.btn_selfie)
        val btnIdPicture = findViewById<MaterialButton>(R.id.btn_id_picture_new)

        btnBack.setOnClickListener { finish() }

        // --- OTP FLOW ---
        btnSendOTP.setOnClickListener {
            val email = etEmail.text.toString().trim()
            if (email.isEmpty() || !email.lowercase().endsWith("@gmail.com")) {
                etEmail.error = "Please enter a valid @gmail.com"
                return@setOnClickListener
            }

            // 1. Generate OTP
            generatedOTP = String.format(Locale.US, "%06d", Random().nextInt(1000000))
            
            // 2. Show UI
            otpContainer.visibility = View.VISIBLE
            btnSendOTP.text = "RESEND"
            
            // 3. For testing, show OTP (Connect to your email service here)
            Toast.makeText(this, "Verification code sent!", Toast.LENGTH_LONG).show()
            
            // Call PocketBase hook to send real email
            sendEmailVerification(email, generatedOTP!!)
        }

        btnVerifyOTP.setOnClickListener {
            val input = etOTP.text.toString().trim()
            if (input == generatedOTP && generatedOTP != null) {
                isEmailVerified = true
                verifiedEmail = etEmail.text.toString().trim()
                otpContainer.visibility = View.GONE
                etEmail.isEnabled = false
                btnSendOTP.isEnabled = false
                btnSendOTP.text = "VERIFIED"
                Toast.makeText(this, "Email Verified!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Incorrect OTP", Toast.LENGTH_SHORT).show()
            }
        }

        // --- CAMERA CONTROLS ---
        btnSelfie.setOnClickListener { checkPermissionAndLaunchCamera(takeSelfie) }
        btnIdPicture.setOnClickListener { checkPermissionAndLaunchCamera(takeIdPhoto) }

        // --- PASSWORD VISIBILITY ---
        setupPasswordVisibility(etPassword)
        setupPasswordVisibility(etConfirmPassword)

        // --- POCKETBASE REGISTRATION ---
        btnRegister.setOnClickListener {
            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()
            val confirm = etConfirmPassword.text.toString().trim()

            // Validations
            if (!isEmailVerified || email != verifiedEmail) {
                Toast.makeText(this, "Please verify your email first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (password.length < 8) { etPassword.error = "Minimum 8 characters"; return@setOnClickListener }
            if (password != confirm) { etConfirmPassword.error = "Passwords do not match"; return@setOnClickListener }
            if (selfieBitmap == null || idBitmap == null) {
                Toast.makeText(this, "Please provide selfie and ID photo", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            showTermsAndConditionsDialog(email, password, confirm)
        }
    }

    private fun showTermsAndConditionsDialog(email: String, password: String, confirm: String) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_terms_conditions, null)
        val dialog = AlertDialog.Builder(this, R.style.CustomAlertDialog)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        val cbAgree = dialogView.findViewById<CheckBox>(R.id.cb_agree)
        val btnAccept = dialogView.findViewById<MaterialButton>(R.id.btn_accept)
        val btnDecline = dialogView.findViewById<MaterialButton>(R.id.btn_decline)

        // Initial state: grey out and disable
        btnAccept.isEnabled = false
        btnAccept.setBackgroundColor(ContextCompat.getColor(this, android.R.color.darker_gray))

        cbAgree.setOnCheckedChangeListener { _, isChecked ->
            btnAccept.isEnabled = isChecked
            if (isChecked) {
                btnAccept.setBackgroundColor(ContextCompat.getColor(this, R.color.primary_blue))
            } else {
                btnAccept.setBackgroundColor(ContextCompat.getColor(this, android.R.color.darker_gray))
            }
        }

        btnAccept.setOnClickListener {
            dialog.dismiss()
            performRegistration(email, password, confirm)
        }

        btnDecline.setOnClickListener {
            dialog.dismiss()
            Toast.makeText(this, "You must accept the terms to register", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun performRegistration(email: String, password: String, confirm: String) {
        val btnRegister = findViewById<MaterialButton>(R.id.btn_register)
        
        // Create Files
        val selfieFile = bitmapToFile(selfieBitmap!!, "selfie.jpg")
        val idFile = bitmapToFile(idBitmap!!, "id_card.jpg")
        val autoUsername = email.split("@")[0].replace(".", "_") + "_" + (1000..9999).random()

        // Get current date/time in ISO 8601 format for PocketBase
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val currentDateTime = sdf.format(Date())

        // Prepare PocketBase Request (Multipart for files)
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("username", autoUsername)
            .addFormDataPart("email", email)
            .addFormDataPart("emailVisibility", "true")
            .addFormDataPart("password", password)
            .addFormDataPart("passwordConfirm", confirm)
            .addFormDataPart("first_name", firstName ?: "")
            .addFormDataPart("middle_name", middleName ?: "")
            .addFormDataPart("extension", extension ?: "")
            .addFormDataPart("last_name", lastName ?: "")
            .addFormDataPart("age", age ?: "")
            .addFormDataPart("contact_number", contact ?: "")
            .addFormDataPart("baranggay", baranggay ?: "")
            .addFormDataPart("municipality", municipality ?: "")
            .addFormDataPart("province", province ?: "")
            .addFormDataPart("status", "pending")
            .addFormDataPart("date_time", currentDateTime) // Adding back the date_time field
            .addFormDataPart("selfie", "selfie.jpg", selfieFile.asRequestBody("image/jpeg".toMediaType()))
            .addFormDataPart("id_photo", "id_card.jpg", idFile.asRequestBody("image/jpeg".toMediaType()))
            .build()

        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/users/records")
            .post(requestBody)
            .build()

        btnRegister.isEnabled = false
        btnRegister.text = "CREATING ACCOUNT..."

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    btnRegister.isEnabled = true
                    btnRegister.text = "COMPLETE REGISTRATION"
                    Toast.makeText(applicationContext, "Connection Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                runOnUiThread {
                    btnRegister.isEnabled = true
                    btnRegister.text = "COMPLETE REGISTRATION"
                    if (response.isSuccessful) {
                        startActivity(Intent(this@RegisterStepTwoActivity, RegistrationSuccessActivity::class.java))
                        finish()
                    } else {
                        Log.e("POCKETBASE_ERROR", "Error ${response.code}: $body")
                        Toast.makeText(applicationContext, "Registration Failed. Please try again.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        })
    }

    private fun sendEmailVerification(email: String, otp: String) {
        val json = JSONObject().apply {
            put("email", email)
            put("otp", otp)
        }
        
        val body = json.toString().toRequestBody("application/json".toMediaType())
        
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/send-otp")
            .post(body)
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    Log.e("OTP_ERROR", "Failed to send OTP: ${e.message}")
                    Toast.makeText(applicationContext, "Network Error: Could not send OTP", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onResponse(call: Call, response: Response) {
                val responseBody = response.body?.string()
                runOnUiThread {
                    if (response.isSuccessful) {
                        Toast.makeText(applicationContext, "OTP sent to your email!", Toast.LENGTH_SHORT).show()
                    } else {
                        Log.e("OTP_ERROR", "Server Error ${response.code}: $responseBody")
                        Toast.makeText(applicationContext, "Server Error: Could not send OTP", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })
    }

    private fun setupPasswordVisibility(editText: EditText) {
        editText.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                if (event.rawX >= (editText.right - editText.compoundDrawables[2].bounds.width())) {
                    val selection = editText.selectionEnd
                    if (editText.transformationMethod is PasswordTransformationMethod) {
                        editText.transformationMethod = HideReturnsTransformationMethod.getInstance()
                    } else {
                        editText.transformationMethod = PasswordTransformationMethod.getInstance()
                    }
                    editText.setSelection(selection)
                    return@setOnTouchListener true
                }
            }
            false
        }
    }

    private fun bitmapToFile(bitmap: Bitmap, fileName: String): File {
        val file = File(cacheDir, fileName)
        val bos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, bos)
        FileOutputStream(file).apply { write(bos.toByteArray()); flush(); close() }
        return file
    }

    private fun checkPermissionAndLaunchCamera(launcher: androidx.activity.result.ActivityResultLauncher<Intent>) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        } else {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
}
