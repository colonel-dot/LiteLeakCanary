package com.example.liteleakcanary.notify

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakInfo
import com.example.liteleakcanary.model.LeakType
import com.google.android.material.chip.Chip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LeakListAdapter(
    private val onItemClick: (LeakInfo) -> Unit
) : RecyclerView.Adapter<LeakListAdapter.ViewHolder>() {

    private val items = mutableListOf<LeakInfo>()

    fun submitList(list: List<LeakInfo>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_leak_record, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position], onItemClick)
    }

    override fun getItemCount(): Int = items.size

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvClassName: TextView = itemView.findViewById(R.id.tvClassName)
        private val chipLeakType: Chip = itemView.findViewById(R.id.chipLeakType)
        private val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        private val tvGcRoot: TextView = itemView.findViewById(R.id.tvGcRoot)

        fun bind(info: LeakInfo, onClick: (LeakInfo) -> Unit) {
            val context = itemView.context

            tvClassName.text = info.className.substringAfterLast('.')

            chipLeakType.text = info.leakType.name
            val chipColorRes = when (info.leakType) {
                LeakType.ACTIVITY -> R.color.leak_status_leaking
                LeakType.FRAGMENT -> R.color.leak_status_unknown
                LeakType.VIEW -> R.color.leak_suspect_stroke
                LeakType.SERVICE -> R.color.leak_status_not_leaking
                LeakType.OTHER -> R.color.leak_node_default
            }
            chipLeakType.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.parseColor(
                    when (info.leakType) {
                        LeakType.ACTIVITY -> "#F44336"
                        LeakType.FRAGMENT -> "#FF9800"
                        LeakType.VIEW -> "#FBC02D"
                        LeakType.SERVICE -> "#4CAF50"
                        LeakType.OTHER -> "#757575"
                    }
                )
            )

            tvTime.text = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(Date(info.timestamp))

            val gcRoot = info.leakTraceModel?.gcRootType
                ?: info.gcRoots.firstOrNull()
                ?: "Unknown GC Root"
            tvGcRoot.text = "GC Root: $gcRoot"

            itemView.setOnClickListener { onClick(info) }
        }
    }
}