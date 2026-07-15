package com.example.liteleakcanary.notify

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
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
    private val onItemClick: (LeakInfo) -> Unit,
    private val onItemDelete: (LeakInfo, Int) -> Unit,
    private val onItemLongClick: () -> Unit = {},
    private val onSelectionChange: () -> Unit = {}
) : RecyclerView.Adapter<LeakListAdapter.ViewHolder>() {

    private val items = mutableListOf<LeakInfo>()
    private var multiSelectMode = false
    private val selectedIds = mutableSetOf<String>()

    companion object {
        const val DELETE_WIDTH_DP = 100f
    }

    fun submitList(list: List<LeakInfo>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun getItemAt(position: Int): LeakInfo = items[position]

    fun removeAt(position: Int) {
        items.removeAt(position)
        notifyItemRemoved(position)
        notifyItemRangeChanged(position, items.size - position)
    }

    fun setMultiSelectMode(enabled: Boolean) {
        multiSelectMode = enabled
        if (!enabled) selectedIds.clear()
        notifyDataSetChanged()
    }

    fun isMultiSelectMode() = multiSelectMode

    fun toggleSelection(id: String) {
        if (!selectedIds.add(id)) selectedIds.remove(id)
        onSelectionChange()
    }

    fun getSelectedIds(): Set<String> = selectedIds.toSet()
    fun getSelectedCount(): Int = selectedIds.size

    fun selectAll() {
        items.forEach { selectedIds.add(it.id) }
        onSelectionChange()
        notifyDataSetChanged()
    }

    fun isSelected(id: String) = id in selectedIds

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_leak_record, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val cardView: View = itemView.findViewById(R.id.card_view)
        private val btnDelete: View = itemView.findViewById(R.id.btn_delete)
        private val tvClassName: TextView = itemView.findViewById(R.id.tvClassName)
        private val chipLeakType: Chip = itemView.findViewById(R.id.chipLeakType)
        private val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        private val tvGcRoot: TextView = itemView.findViewById(R.id.tvGcRoot)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        fun bind(info: LeakInfo) {
            tvClassName.text = info.className.substringAfterLast('.')

            chipLeakType.text = info.leakType.name
            chipLeakType.chipBackgroundColor = ColorStateList.valueOf(
                Color.parseColor(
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

            // 每次绑定时重置滑动位置
            cardView.translationX = 0f

            if (multiSelectMode) {
                cbSelect.visibility = View.VISIBLE
                cbSelect.isChecked = isSelected(info.id)
                btnDelete.visibility = View.GONE
                itemView.setOnClickListener {
                    toggleSelection(info.id)
                    cbSelect.isChecked = isSelected(info.id)
                }
                itemView.setOnLongClickListener(null)
            } else {
                cbSelect.visibility = View.GONE
                btnDelete.visibility = View.VISIBLE
                itemView.setOnClickListener {
                    if (cardView.translationX != 0f) {
                        cardView.animate().translationX(0f).setDuration(150).start()
                    } else {
                        onItemClick(info)
                    }
                }
                itemView.setOnLongClickListener {
                    onItemLongClick()
                    true
                }
                btnDelete.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onItemDelete(info, pos)
                    }
                }
            }
        }

        fun closeSwipe() {
            cardView.animate().translationX(0f).setDuration(150).start()
        }

        val swipeView: View get() = cardView
    }
}