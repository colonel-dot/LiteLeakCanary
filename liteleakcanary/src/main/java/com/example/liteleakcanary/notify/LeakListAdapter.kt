package com.example.liteleakcanary.notify

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
import kotlin.math.abs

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
        const val DELETE_WIDTH_DP = 140f
        private const val BASE_DAMPING = 0.50f         // 左滑基础阻尼
        private const val RETURN_DAMPING = 0.65f       // 右滑返回阻尼
        private const val HALF_THRESHOLD = 0.50f        // 50% 分界线：< 一半悬停展开，≥ 一半删除
    }

    fun submitList(list: List<LeakInfo>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun getItemAt(position: Int): LeakInfo = items[position]

    fun removeAt(position: Int) {
        if (position in items.indices) {
            items.removeAt(position)
            notifyItemRemoved(position)
            notifyItemRangeChanged(position, items.size - position)
        }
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
        val view = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_leak_record, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    // ── ViewHolder ──────────────────────────────────────────────

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        val cardView: View = itemView.findViewById(R.id.card_view)
        val deleteArea: View = itemView.findViewById(R.id.delete_area)
        private val tvClassName: TextView = itemView.findViewById(R.id.tvClassName)
        private val chipLeakType: Chip = itemView.findViewById(R.id.chipLeakType)
        private val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        private val tvGcRoot: TextView = itemView.findViewById(R.id.tvGcRoot)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        // Swipe state
        private val density = itemView.resources.displayMetrics.density
        private val maxSwipePx = DELETE_WIDTH_DP * density
        private val touchSlop = ViewConfiguration.get(itemView.context).scaledTouchSlop
        private val longPressTimeout = ViewConfiguration.getLongPressTimeout()

        private var swipeOffset = 0f
        private var swipeStartOffset = 0f
        private var isTrackingSwipe = false
        private var isAnimating = false
        private var initialTouchX = 0f
        private var initialTouchY = 0f
        private var longPressTriggered = false
        private val longPressRunnable = Runnable {
            if (!isTrackingSwipe && !isAnimating) {
                longPressTriggered = true
                onItemLongClick()
            }
        }

        fun bind(info: LeakInfo) {
            cardView.animate().cancel()
            deleteArea.animate().cancel()
            itemView.removeCallbacks(longPressRunnable)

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

            // Reset swipe state
            swipeOffset = 0f
            swipeStartOffset = 0f
            isTrackingSwipe = false
            isAnimating = false
            longPressTriggered = false
            cardView.translationX = 0f
            cardView.alpha = 1f
            deleteArea.alpha = 0f

            if (multiSelectMode) {
                cbSelect.visibility = View.VISIBLE
                cbSelect.isChecked = isSelected(info.id)
                deleteArea.visibility = View.GONE
                itemView.setOnTouchListener(null)
                itemView.setOnClickListener {
                    toggleSelection(info.id)
                    cbSelect.isChecked = isSelected(info.id)
                }
                itemView.setOnLongClickListener(null)
            } else {
                cbSelect.visibility = View.GONE
                deleteArea.visibility = View.VISIBLE
                itemView.setOnClickListener(null)
                itemView.setOnLongClickListener(null)
                itemView.setOnTouchListener { _, event -> handleTouch(event) }
            }
        }

        // ── Touch handling ──────────────────────────────────────

        /**
         * 方向感知阻尼：
         * - 左滑（展开）：线性渐进阻尼，越靠近末端阻力越大但不会骤降
         * - 右滑（关闭）：恒定阻尼，受控回弹
         */
        private fun applyDamping(dx: Float): Float {
            return if (dx < 0) {
                // Left swipe: linear progressive damping
                val target = swipeOffset + dx
                val targetProgress = abs(target) / maxSwipePx
                val factor = (1f - targetProgress).coerceAtLeast(0.10f)
                dx * BASE_DAMPING * factor
            } else {
                // Right swipe: constant damping
                dx * RETURN_DAMPING
            }
        }

        private fun handleTouch(event: MotionEvent): Boolean {
            if (isAnimating) return false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialTouchX = event.x
                    initialTouchY = event.y
                    swipeStartOffset = swipeOffset
                    isTrackingSwipe = false
                    longPressTriggered = false
                    itemView.parent.requestDisallowInterceptTouchEvent(true)
                    itemView.postDelayed(longPressRunnable, longPressTimeout.toLong())
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - initialTouchX
                    val dy = event.y - initialTouchY

                    if (!isTrackingSwipe && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        itemView.removeCallbacks(longPressRunnable)
                        if (abs(dx) > abs(dy)) {
                            isTrackingSwipe = true
                        } else {
                            itemView.parent.requestDisallowInterceptTouchEvent(false)
                            return false
                        }
                    }

                    if (isTrackingSwipe) {
                        val dampedDx = applyDamping(dx)
                        val rawTarget = swipeOffset + dampedDx
                        swipeOffset = rawTarget.coerceIn(-maxSwipePx, 0f)
                        cardView.translationX = swipeOffset
                        deleteArea.alpha = (abs(swipeOffset) / maxSwipePx).coerceIn(0f, 1f)
                        return true
                    }

                    return false
                }

                MotionEvent.ACTION_UP -> {
                    itemView.removeCallbacks(longPressRunnable)
                    itemView.parent.requestDisallowInterceptTouchEvent(false)

                    if (longPressTriggered) {
                        if (swipeOffset != 0f) animateToClosed()
                        return true
                    }

                    if (isTrackingSwipe) {
                        isTrackingSwipe = false
                        val offset = abs(swipeOffset)
                        val startOffset = abs(swipeStartOffset)
                        val wasExpanded = startOffset >= maxSwipePx * 0.85f
                        val swipedRight = swipeOffset > swipeStartOffset

                        when {
                            // 从展开状态向右滑动 → 回弹关闭
                            wasExpanded && swipedRight &&
                                abs(swipeOffset - swipeStartOffset) > touchSlop -> animateToClosed()
                            // 偏移 ≥ 50% → 左滑出屏幕删除
                            offset >= maxSwipePx * HALF_THRESHOLD -> animateDelete()
                            // 偏移 < 50%（任何幅度）→ 悬停展开，露出删除按钮
                            offset > 0f -> animateToExpanded()
                            // 原地未动 → 维持
                            else -> { /* no-op */ }
                        }
                        return true
                    }

                    // Tap 检测
                    if (abs(event.x - initialTouchX) < touchSlop &&
                        abs(event.y - initialTouchY) < touchSlop
                    ) {
                        if (swipeOffset != 0f) {
                            val deleteStartX = itemView.width - maxSwipePx
                            if (event.x >= deleteStartX) {
                                animateDelete()
                            } else {
                                animateToClosed()
                            }
                        } else {
                            val pos = bindingAdapterPosition
                            if (pos != RecyclerView.NO_POSITION) {
                                onItemClick(items[pos])
                            }
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    itemView.removeCallbacks(longPressRunnable)
                    itemView.parent.requestDisallowInterceptTouchEvent(false)
                    if (isTrackingSwipe) {
                        isTrackingSwipe = false
                        val offset = abs(swipeOffset)
                        val startOffset = abs(swipeStartOffset)
                        val wasExpanded = startOffset >= maxSwipePx * 0.85f
                        val swipedRight = swipeOffset > swipeStartOffset

                        // Cancel 绝不触发删除
                        if (wasExpanded && swipedRight &&
                            abs(swipeOffset - swipeStartOffset) > touchSlop) {
                            animateToClosed()
                        } else if (offset > 0f) {
                            animateToExpanded()
                        } else {
                            animateToClosed()
                        }
                    }
                    return true
                }
            }
            return false
        }

        // ── Animations ──────────────────────────────────────────

        private fun animateToClosed() {
            isAnimating = true
            swipeOffset = 0f
            cardView.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(250)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        isAnimating = false
                    }
                })
                .start()
            deleteArea.animate()
                .alpha(0f)
                .setDuration(180)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }

        private fun animateToExpanded() {
            isAnimating = true
            swipeOffset = -maxSwipePx
            cardView.animate()
                .translationX(-maxSwipePx)
                .alpha(1f)
                .setDuration(250)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        isAnimating = false
                    }
                })
                .start()
            deleteArea.animate()
                .alpha(1f)
                .setDuration(180)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }

        private fun animateDelete() {
            if (isAnimating) return
            isAnimating = true

            val screenWidth = itemView.context.resources.displayMetrics.widthPixels.toFloat()
            val pos = bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) {
                isAnimating = false
                return
            }
            val leakInfo = items[pos]

            cardView.animate()
                .translationX(-screenWidth)
                .alpha(0f)
                .setDuration(220)
                .setInterpolator(android.view.animation.AccelerateInterpolator(1.2f))
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (bindingAdapterPosition != RecyclerView.NO_POSITION) {
                            onItemDelete(leakInfo, bindingAdapterPosition)
                        }
                    }
                })
                .start()

            deleteArea.animate()
                .alpha(0f)
                .setDuration(160)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .start()
        }
    }
}
