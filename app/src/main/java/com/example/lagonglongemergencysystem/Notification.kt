package com.example.lagonglongemergencysystem

data class Notification(
    val id: String,
    val title: String,
    val message: String,
    val type: String,
    val isRead: Boolean,
    val created: String
)
