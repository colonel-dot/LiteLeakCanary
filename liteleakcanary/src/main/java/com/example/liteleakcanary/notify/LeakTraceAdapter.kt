package com.example.liteleakcanary.notify

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakTraceNode
import com.google.android.material.card.MaterialCardView

class LeakTraceAdapter : RecyclerView.Adapter<LeakTraceAdapter.NodeViewHolder>() {

    private val items = mutableListOf<LeakTraceNode>()

    fun submitList(nodes: List<LeakTraceNode>) {
        items.clear()
        items.addAll(nodes)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NodeViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_leak_trace_node, parent, false)
        return NodeViewHolder(view)
    }

    override fun onBindViewHolder(holder: NodeViewHolder, position: Int) {
        holder.bind(items[position], position, items.size)
    }

    override fun getItemCount(): Int = items.size

    class NodeViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val connectorTop: View = itemView.findViewById(R.id.connectorTop)
        private val connectorBottom: View = itemView.findViewById(R.id.connectorBottom)
        private val nodeDot: View = itemView.findViewById(R.id.nodeDot)
        private val card: MaterialCardView = itemView.findViewById(R.id.card)
        private val tvClassName: TextView = itemView.findViewById(R.id.tvClassName)
        private val tvTypeName: TextView = itemView.findViewById(R.id.tvTypeName)
        private val tvLeakingStatus: TextView = itemView.findViewById(R.id.tvLeakingStatus)
        private val tvRetainedSize: TextView = itemView.findViewById(R.id.tvRetainedSize)
        private val tvLabels: TextView = itemView.findViewById(R.id.tvLabels)
        private val tvReference: TextView = itemView.findViewById(R.id.tvReference)

        fun bind(node: LeakTraceNode, position: Int, total: Int) {
            val context = itemView.context

            // 连接线控制：第一个节点隐藏上方连线，最后一个节点隐藏下方连线
            connectorTop.visibility = if (position == 0) View.INVISIBLE else View.VISIBLE
            connectorBottom.visibility = if (position == total - 1) View.INVISIBLE else View.VISIBLE

            // 节点圆点颜色根据泄漏状态切换
            val dotDrawableRes = when (node.objectModel.leakingStatus) {
                "LEAKING" -> R.drawable.bg_node_dot_leaking
                "NOT_LEAKING" -> R.drawable.bg_node_dot_not_leaking
                else -> R.drawable.bg_node_dot_unknown
            }
            nodeDot.background = ContextCompat.getDrawable(context, dotDrawableRes)

            // 泄漏目标对象卡片增加红色描边强调
            if (node.isLeakingObject) {
                card.strokeColor = ContextCompat.getColor(context, R.color.leak_status_leaking)
                card.strokeWidth = context.resources.getDimensionPixelSize(R.dimen.leak_card_stroke_width)
            } else {
                card.strokeColor = ContextCompat.getColor(context, android.R.color.transparent)
                card.strokeWidth = 0
            }

            tvClassName.text = node.objectModel.className
            tvTypeName.text = node.objectModel.typeName

            // 泄漏状态文本与颜色
            val statusColorRes = when (node.objectModel.leakingStatus) {
                "LEAKING" -> R.color.leak_status_leaking
                "NOT_LEAKING" -> R.color.leak_status_not_leaking
                else -> R.color.leak_status_unknown
            }
            val statusText = when (node.objectModel.leakingStatus) {
                "LEAKING" -> "Leaking: YES (${node.objectModel.leakingStatusReason})"
                "NOT_LEAKING" -> "Leaking: NO (${node.objectModel.leakingStatusReason})"
                else -> "Leaking: UNKNOWN (${node.objectModel.leakingStatusReason})"
            }
            tvLeakingStatus.setTextColor(ContextCompat.getColor(context, statusColorRes))
            tvLeakingStatus.text = statusText

            // 保留大小
            if (node.objectModel.retainedHeapByteSize != null) {
                tvRetainedSize.visibility = View.VISIBLE
                tvRetainedSize.text = "Retaining ${node.objectModel.retainedHeapByteSize} in ${node.objectModel.retainedObjectCount} objects"
            } else {
                tvRetainedSize.visibility = View.GONE
            }

            // Labels
            if (node.objectModel.labels.isNotEmpty()) {
                tvLabels.visibility = View.VISIBLE
                tvLabels.text = node.objectModel.labels.joinToString("\n")
            } else {
                tvLabels.visibility = View.GONE
            }

            // 引用信息（泄漏目标对象不展示引用）
            if (node.reference != null) {
                tvReference.visibility = View.VISIBLE
                val staticPrefix = if (node.reference.referenceType == "STATIC_FIELD") " static" else ""
                tvReference.text = "↓$staticPrefix ${node.reference.owningClassSimpleName}.${node.reference.referenceDisplayName}"
            } else {
                tvReference.visibility = View.GONE
            }

            // Suspect 高亮背景
            if (node.isSuspect) {
                card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.leak_suspect_background))
                if (!node.isLeakingObject) {
                    card.strokeColor = ContextCompat.getColor(context, R.color.leak_suspect_stroke)
                    card.strokeWidth = context.resources.getDimensionPixelSize(R.dimen.leak_card_stroke_width)
                }
            } else {
                val typedValue = android.util.TypedValue()
                context.theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, typedValue, true)
                card.setCardBackgroundColor(typedValue.data)
            }
        }
    }
}
