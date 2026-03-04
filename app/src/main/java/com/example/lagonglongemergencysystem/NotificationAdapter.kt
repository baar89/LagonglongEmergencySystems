package com.example.lagonglongemergencysystem

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class NotificationAdapter(private var notifications: List<Notification>) :
    RecyclerView.Adapter<NotificationAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.tv_notif_title)
        val message: TextView = view.findViewById(R.id.tv_notif_message)
        val time: TextView = view.findViewById(R.id.tv_notif_time)
        val iconBg: View = view.findViewById(R.id.view_notif_icon_bg)
        val icon: ImageView = view.findViewById(R.id.iv_notif_icon)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_notification, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val notif = notifications[position]
        holder.title.text = notif.title
        holder.message.text = notif.message
        holder.time.text = formatNotificationTime(notif.created)

        if (notif.isRead) {
            holder.itemView.alpha = 0.6f
        } else {
            holder.itemView.alpha = 1.0f
        }
    }

    private fun formatNotificationTime(dateStr: String): String {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            val date = sdf.parse(dateStr)
            
            val outputSdf = SimpleDateFormat("h:mm a", Locale.getDefault())
            outputSdf.timeZone = TimeZone.getDefault()
            
            if (date != null) outputSdf.format(date).uppercase() else "NOW"
        } catch (e: Exception) {
            try {
                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val date = sdf.parse(dateStr)
                val outputSdf = SimpleDateFormat("h:mm a", Locale.getDefault())
                if (date != null) outputSdf.format(date).uppercase() else "NOW"
            } catch (e2: Exception) {
                "NOW"
            }
        }
    }

    override fun getItemCount() = notifications.size

    fun updateList(newList: List<Notification>) {
        notifications = newList
        notifyDataSetChanged()
    }
}
