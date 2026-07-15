package com.example.liteleakcanary.notify

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ActionMode
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakInfo
import com.example.liteleakcanary.serialization.LeakStore
import com.google.android.material.appbar.MaterialToolbar

class LeakListActivity : AppCompatActivity() {

    private lateinit var adapter: LeakListAdapter
    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private var actionMode: ActionMode? = null
    private var itemTouchHelper: ItemTouchHelper? = null

    private val actionModeCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            mode.menuInflater.inflate(R.menu.menu_action_mode, menu)
            adapter.setMultiSelectMode(true)
            // 多选模式下禁用左滑
            itemTouchHelper?.attachToRecyclerView(null)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            return when (item.itemId) {
                R.id.action_select_all -> {
                    adapter.selectAll()
                    updateActionModeTitle(mode)
                    true
                }
                R.id.action_delete_selected -> {
                    deleteSelectedItems()
                    mode.finish()
                    true
                }
                else -> false
            }
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            adapter.setMultiSelectMode(false)
            actionMode = null
            // 恢复左滑
            itemTouchHelper?.attachToRecyclerView(recyclerView)
            invalidateOptionsMenu()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_leak_list)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener {
            if (actionMode != null) {
                actionMode?.finish()
            } else {
                finish()
            }
        }

        recyclerView = findViewById(R.id.recyclerView)
        tvEmpty = findViewById(R.id.tvEmpty)

        initAdapter()
        loadLeaks()
        setupItemTouchHelper()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (actionMode == null) {
            menuInflater.inflate(R.menu.menu_leak_list, menu)
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_multi_delete -> {
                if (adapter.itemCount > 0) {
                    actionMode = startSupportActionMode(actionModeCallback)
                } else {
                    Toast.makeText(this, "暂无记录可删除", Toast.LENGTH_SHORT).show()
                }
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun initAdapter() {
        adapter = LeakListAdapter(
            onItemClick = { leakInfo ->
                val intent = Intent(this, LeakDetailActivity::class.java).apply {
                    putExtra(LeakDetailActivity.EXTRA_LEAK_ID, leakInfo.id)
                }
                startActivity(intent)
            },
            onItemDelete = { leakInfo, position ->
                deleteLeak(leakInfo, position)
            },
            onItemLongClick = {
                if (actionMode == null) {
                    actionMode = startSupportActionMode(actionModeCallback)
                }
            },
            onSelectionChange = {
                actionMode?.let { updateActionModeTitle(it) }
            }
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
    }

    private fun loadLeaks() {
        val leaks = LeakStore.getAll(this).sortedByDescending { it.timestamp }

        if (leaks.isEmpty()) {
            recyclerView.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
        } else {
            recyclerView.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE
            adapter.submitList(leaks)
        }
    }

    private fun setupItemTouchHelper() {
        val callback = object : ItemTouchHelper.Callback() {
            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int = makeFlag(ItemTouchHelper.ACTION_STATE_SWIPE, ItemTouchHelper.LEFT)

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                // 不自动删除，左滑仅用于展示删除按钮
            }

            // 设为最大值，使 onSwiped 永远不被触发
            override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = Float.MAX_VALUE

            override fun onChildDraw(
                c: android.graphics.Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (viewHolder is LeakListAdapter.ViewHolder && !adapter.isMultiSelectMode()) {
                    val maxSwipe = LeakListAdapter.DELETE_WIDTH_DP * resources.displayMetrics.density
                    viewHolder.swipeView.translationX = dX.coerceIn(-maxSwipe, 0f)
                }
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                if (viewHolder is LeakListAdapter.ViewHolder && !adapter.isMultiSelectMode()) {
                    val maxSwipe = LeakListAdapter.DELETE_WIDTH_DP * resources.displayMetrics.density
                    val currentOffset = kotlin.math.abs(viewHolder.swipeView.translationX)
                    if (currentOffset > maxSwipe / 2f) {
                        // 超过一半，保持展开
                        viewHolder.swipeView.animate().translationX(-maxSwipe).setDuration(150).start()
                    } else {
                        // 不到一半，回弹关闭
                        viewHolder.closeSwipe()
                    }
                }
            }
        }
        itemTouchHelper = ItemTouchHelper(callback)
        itemTouchHelper?.attachToRecyclerView(recyclerView)
    }

    private fun deleteLeak(leakInfo: LeakInfo, position: Int) {
        if (LeakStore.deleteById(this, leakInfo.id)) {
            adapter.removeAt(position)
            Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show()
            if (adapter.itemCount == 0) {
                recyclerView.visibility = View.GONE
                tvEmpty.visibility = View.VISIBLE
            }
        } else {
            Toast.makeText(this, "删除失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteSelectedItems() {
        val selectedIds = adapter.getSelectedIds()
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "请选择要删除的记录", Toast.LENGTH_SHORT).show()
            return
        }
        val count = LeakStore.deleteByIds(this, selectedIds)
        Toast.makeText(this, "已删除 $count 条记录", Toast.LENGTH_SHORT).show()
        loadLeaks()
    }

    private fun updateActionModeTitle(mode: ActionMode) {
        val count = adapter.getSelectedCount()
        mode.title = if (count > 0) "已选择 $count 项" else "选择删除项"
    }

    override fun onBackPressed() {
        if (actionMode != null) {
            actionMode?.finish()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}