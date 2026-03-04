package com.example.lagonglongemergencysystem

import android.content.Intent
import android.os.AsyncTask
import android.os.Bundle
import android.view.View
import android.widget.*
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class RegisterActivity : BaseActivity() {

    private val municipalityMap = HashMap<String, String>()
    private lateinit var spinnerMunicipality: Spinner
    private lateinit var spinnerBarangay: Spinner
    private lateinit var scrollView: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        scrollView = findViewById(R.id.registerScrollView)
        val etFirstName = findViewById<EditText>(R.id.reg_first_name)
        val etMiddleName = findViewById<EditText>(R.id.reg_middle_name)
        val etLastName = findViewById<EditText>(R.id.reg_last_name)
        val etExtension = findViewById<EditText>(R.id.reg_extension)
        val etAge = findViewById<EditText>(R.id.reg_age)
        val etContact = findViewById<EditText>(R.id.reg_contact)

        spinnerMunicipality = findViewById(R.id.spinner_municipality)
        spinnerBarangay = findViewById(R.id.spinner_barangay)

        val btnNext = findViewById<Button>(R.id.btn_next)

        FetchMunicipalitiesTask().execute()

        spinnerMunicipality.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                val selectedMuniName = parent.getItemAtPosition(position).toString()
                val municipalityCode = municipalityMap[selectedMuniName]
                if (municipalityCode != null) {
                    FetchBarangaysTask().execute(municipalityCode)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>) {}
        }

        btnNext.setOnClickListener {
            val firstName = etFirstName.text.toString().trim()
            val middleName = etMiddleName.text.toString().trim()
            val lastName = etLastName.text.toString().trim()
            val extension = etExtension.text.toString().trim()
            val ageStr = etAge.text.toString().trim()
            val contact = etContact.text.toString().trim()
            val selectedMuni = spinnerMunicipality.selectedItem?.toString() ?: ""
            val selectedBrgy = spinnerBarangay.selectedItem?.toString() ?: ""

            if (firstName.isEmpty()) {
                etFirstName.error = "First name is required"
                scrollToView(etFirstName)
                return@setOnClickListener
            }
            if (lastName.isEmpty()) {
                etLastName.error = "Last name is required"
                scrollToView(etLastName)
                return@setOnClickListener
            }
            if (ageStr.isEmpty()) {
                etAge.error = "Age is required"
                scrollToView(etAge)
                return@setOnClickListener
            }
            
            val age = ageStr.toIntOrNull()
            if (age == null || age < 15) {
                etAge.error = "Must be at least 15 years old"
                scrollToView(etAge)
                return@setOnClickListener
            }

            if (contact.isEmpty()) {
                etContact.error = "Contact number is required"
                scrollToView(etContact)
                return@setOnClickListener
            }

            if (selectedMuni.isEmpty()) {
                Toast.makeText(this, "Please select a municipality", Toast.LENGTH_SHORT).show()
                scrollToView(spinnerMunicipality)
                return@setOnClickListener
            }

            if (selectedBrgy.isEmpty()) {
                Toast.makeText(this, "Please select a barangay", Toast.LENGTH_SHORT).show()
                scrollToView(spinnerBarangay)
                return@setOnClickListener
            }

            val intent = Intent(this, RegisterStepTwoActivity::class.java)
            intent.putExtra("first_name", firstName)
            intent.putExtra("middle_name", middleName)
            intent.putExtra("last_name", lastName)
            intent.putExtra("extension", extension)
            intent.putExtra("age", ageStr)
            intent.putExtra("contact", contact)
            intent.putExtra("baranggay", selectedBrgy)
            intent.putExtra("municipality", selectedMuni)
            intent.putExtra("province", "Misamis Oriental")
            startActivity(intent)
        }
    }

    private fun scrollToView(view: View) {
        view.requestFocus()
        scrollView.smoothScrollTo(0, view.top)
    }

    inner class FetchMunicipalitiesTask : AsyncTask<Void, Void, ArrayList<String>>() {
        override fun doInBackground(vararg params: Void?): ArrayList<String> {
            val names = ArrayList<String>()
            try {
                val url = URL("https://psgc.gitlab.io/api/provinces/104300000/municipalities.json")
                val conn = url.openConnection() as HttpURLConnection
                val response = BufferedReader(InputStreamReader(conn.inputStream)).readText()
                val jsonArray = JSONArray(response)
                for (i in 0 until jsonArray.length()) {
                    val jsonObj = jsonArray.getJSONObject(i)
                    val name = jsonObj.getString("name")
                    municipalityMap[name] = jsonObj.getString("code")
                    names.add(name)
                }
                names.sort()
            } catch (e: Exception) { e.printStackTrace() }
            return names
        }

        override fun onPostExecute(result: ArrayList<String>) {
            if (result.isNotEmpty()) {
                val adapter = ArrayAdapter(this@RegisterActivity, R.layout.spinner_item, result)
                adapter.setDropDownViewResource(R.layout.spinner_dropdown_item)
                spinnerMunicipality.adapter = adapter
            }
        }
    }

    inner class FetchBarangaysTask : AsyncTask<String, Void, ArrayList<String>>() {
        override fun doInBackground(vararg params: String?): ArrayList<String> {
            val bNames = ArrayList<String>()
            try {
                val url = URL("https://psgc.gitlab.io/api/municipalities/${params[0]}/barangays.json")
                val conn = url.openConnection() as HttpURLConnection
                val response = BufferedReader(InputStreamReader(conn.inputStream)).readText()
                val jsonArray = JSONArray(response)
                for (i in 0 until jsonArray.length()) {
                    bNames.add(jsonArray.getJSONObject(i).getString("name"))
                }
                bNames.sort()
            } catch (e: Exception) { e.printStackTrace() }
            return bNames
        }

        override fun onPostExecute(result: ArrayList<String>) {
            val adapter = ArrayAdapter(this@RegisterActivity, R.layout.spinner_item, result)
            adapter.setDropDownViewResource(R.layout.spinner_dropdown_item)
            spinnerBarangay.adapter = adapter
        }
    }
}
