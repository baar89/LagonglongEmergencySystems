package com.example.lagonglongemergencysystem

data class Report(
    val id: String,
    val type: String,
    val status: String,
    val created: String, // Matches your database 'created' field
    val latitude: String,
    val longitude: String
)
