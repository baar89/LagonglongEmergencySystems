package com.example.lagonglongemergencysystem

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ReportAdapter(private var reports: List<Report>) :
    RecyclerView.Adapter<ReportAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val typeIcon: ImageView = view.findViewById(R.id.iv_report_type_icon)
        val title: TextView = view.findViewById(R.id.tv_report_title)
        val subtitle: TextView = view.findViewById(R.id.tv_report_subtitle)
        val statusBadge: TextView = view.findViewById(R.id.statusBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_report, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val report = reports[position]
        holder.title.text = report.type.replaceFirstChar { it.uppercase() }
        
        // Database field is 'created'. Formatting it slightly for readability
        val datePart = if (report.created.length > 10) report.created.substring(0, 10) else report.created
        holder.subtitle.text = "$datePart • ID: ${report.id.takeLast(4)}"
        
        holder.statusBadge.text = report.status.uppercase()

        // Set Icon based on report type
        when (report.type.lowercase()) {
            "fire" -> {
                holder.typeIcon.setImageResource(R.drawable.fire_icon)
                holder.typeIcon.imageTintList = null // Remove tint for custom png icon
            }
            else -> {
                holder.typeIcon.setImageResource(R.drawable.loc)
                holder.typeIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#94A3B8"))
            }
        }

        // Style based on status values from your database (resolved, ongoing, pending)
        when (report.status.lowercase()) {
            "pending" -> {
                holder.statusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FEF3C7"))
                holder.statusBadge.setTextColor(Color.parseColor("#92400E"))
            }
            "ongoing" -> { // Fixed to match database value 'ongoing'
                holder.statusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#DBEAFE"))
                holder.statusBadge.setTextColor(Color.parseColor("#1E40AF"))
            }
            "resolved" -> {
                holder.statusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#DCFCE7"))
                holder.statusBadge.setTextColor(Color.parseColor("#166534"))
            }
        }
    }

    override fun getItemCount() = reports.size

    fun updateList(newList: List<Report>) {
        reports = newList
        notifyDataSetChanged()
    }
}
