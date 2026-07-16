package com.example.liteleakcanary.notify

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ActionMode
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
    private lateinit var toolbar: MaterialToolbar
    private var actionMode: ActionMode? = null
    private var toolbarHeight = 0  // 缓存高度，避免 GONE 后 getHeight() 返回 0

    private val actionModeCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            mode.menuInflater.inflate(R.menu.menu_action_mode, menu)
            adapter.setMultiSelectMode(true)
            // 立即隐藏原始工具栏，ActionMode 覆盖栏自带入场动画
            toolbar.visibility = View.GONE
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
                    if (adapter.getSelectedCount() > 0) {
                        deleteSelectedItems()
                    }
                    mode.finish()
                    true
                }
                else -> false
            }
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            actionMode = null
            // 等 ActionMode 出场动画结束 + 一帧，再恢复工具栏
            toolbar.postDelayed({
                animateToolbarIn {
                    adapter.setMultiSelectMode(false)
                    invalidateOptionsMenu()
                }
            }, 120)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_leak_list)

        toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        toolbar.title = "Leaks"
        toolbar.setNavigationOnClickListener {
            if (actionMode != null) {
                actionMode?.finish()
            } else {
                finish()
            }
        }

        // 缓存 toolbar 高度（GONE 后 getHeight() 会返回 0）
        toolbar.post { toolbarHeight = toolbar.height }

        recyclerView = findViewById(R.id.recyclerView)
        tvEmpty = findViewById(R.id.tvEmpty)

        initAdapter()
        loadLeaks()
    }

    // ── 工具栏动画 ──────────────────────────────────────────────

    /**
     * 工具栏从上方滑入 + 淡入，动画结束后执行回调。
     * 配合 ActionMode 出场动画的时序，避免卡顿和跳帧。
     */
    private fun animateToolbarIn(onComplete: () -> Unit) {
        toolbar.visibility = View.VISIBLE
        toolbar.alpha = 0f
        toolbar.translationY = -toolbarHeight.toFloat()
        toolbar.animate().cancel()
        toolbar.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(200)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.2f))
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    onComplete()
                }
            })
            .start()
    }

    // ── 菜单 ────────────────────────────────────────────────────

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.clear()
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
        val count = LeakStore.deleteByIds(this, selectedIds)
        Toast.makeText(this, "已删除 $count 条记录", Toast.LENGTH_SHORT).show()
        loadLeaks()
    }

    private fun updateActionModeTitle(mode: ActionMode) {
        val count = adapter.getSelectedCount()
        mode.title = if (count > 0) "已选择 $count 项" else "选择删除项"
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (actionMode != null) {
            actionMode?.finish()
        } else {
            super.onBackPressed()
        }
    }
}
