package com.example.lagonglongemergencysystem

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class LoginActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        val etEmail = findViewById<EditText>(R.id.et_login_email)
        val etPassword = findViewById<EditText>(R.id.et_login_password)
        val cbRememberMe = findViewById<CheckBox>(R.id.cbRememberMe)
        val btnLogin = findViewById<MaterialButton>(R.id.btn_login_submit)
        val tvRegisterNow = findViewById<TextView>(R.id.tvRegisterNow)
        val tvForgotPassword = findViewById<TextView>(R.id.tvForgotPassword)

        // Check if Remember Me was previously checked
        val sharedPref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
        val isRemembered = sharedPref.getBoolean("REMEMBER_ME", false)
        if (isRemembered) {
            etEmail.setText(sharedPref.getString("SAVED_EMAIL", ""))
            etPassword.setText(sharedPref.getString("SAVED_PASSWORD", ""))
            cbRememberMe.isChecked = true
        }

        tvRegisterNow.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        tvForgotPassword.setOnClickListener {
            Toast.makeText(this, "Forgot password clicked", Toast.LENGTH_SHORT).show()
        }

        btnLogin.setOnClickListener {
            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()
            val rememberMe = cbRememberMe.isChecked

            if (email.isEmpty() || password.isEmpty()) {
                Toast.makeText(this, "Please enter all details", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            
            // Save remember me preference
            with(sharedPref.edit()) {
                putBoolean("REMEMBER_ME", rememberMe)
                if (rememberMe) {
                    putString("SAVED_EMAIL", email)
                    putString("SAVED_PASSWORD", password)
                } else {
                    remove("SAVED_EMAIL")
                    remove("SAVED_PASSWORD")
                }
                apply()
            }

            loginUser(email, password)
        }
    }

    private fun loginUser(email: String, pass: String) {
        val json = JSONObject()
        json.put("identity", email)
        json.put("password", pass)

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = json.toString().toRequestBody(mediaType)

        // Using centralized API URL and properly configured client
        val request = Request.Builder()
            .url("${ApiClient.BASE_URL}/api/collections/users/auth-with-password")
            .post(body)
            .build()

        ApiClient.getClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    Log.e("LOGIN_FAILED", "Network Error: ${e.message}", e)
                    Toast.makeText(this@LoginActivity, "Connection Error: Check server", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val responseData = response.body?.string()

                runOnUiThread {
                    if (response.isSuccessful && responseData != null) {
                        try {
                            val jsonResponse = JSONObject(responseData)
                            val token = jsonResponse.getString("token")
                            val userObj = jsonResponse.getJSONObject("record")
                            val status = userObj.getString("status")
                            val userId = userObj.getString("id")

                            if (status == "verified") {
                                // SAVE SESSION TO SHAREDPREFERENCES
                                val sharedPref = getSharedPreferences("UserSession", Context.MODE_PRIVATE)
                                with(sharedPref.edit()) {
                                    putString("USER_ID", userId)
                                    putString("USER_TOKEN", token)
                                    putBoolean("IS_LOGGED_IN", true)
                                    apply()
                                }

                                Toast.makeText(this@LoginActivity, "Login Successful!", Toast.LENGTH_SHORT).show()

                                val intent = Intent(this@LoginActivity, MainActivity::class.java)
                                intent.putExtra("USER_ID", userId)
                                intent.putExtra("USER_TOKEN", token)
                                startActivity(intent)
                                finish()
                            } else {
                                // Redirection to PendingApprovalActivity
                                val intent = Intent(this@LoginActivity, PendingApprovalActivity::class.java)
                                startActivity(intent)
                                finish()
                            }
                        } catch (e: Exception) {
                            Log.e("LOGIN_ERROR", e.toString())
                            Toast.makeText(this@LoginActivity, "Error processing server response", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Log.e("LOGIN_FAILED", "Server Error ${response.code}: $responseData")
                        Toast.makeText(this@LoginActivity, "Invalid login credentials", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })
    }
}
