package com.example.lagonglongemergencysystem

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val sharedPref = context.getSharedPreferences("UserSession", Context.MODE_PRIVATE)
            val isLoggedIn = sharedPref.getBoolean("IS_LOGGED_IN", false)
            
            if (isLoggedIn) {
                // Ensure the polling service starts after boot
                EmergencyPollingService.start(context)
                // Ensure periodic work is also re-registered
                NotificationWorker.setupPeriodicWork(context)
            }
        }
    }
}
