package com.example.liteleakcanary.notify

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakTraceNode
import com.example.liteleakcanary.serialization.LeakStore
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LeakDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LEAK_ID = "leak_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_leak_detail)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        val leakId = intent.getStringExtra(EXTRA_LEAK_ID)
        if (leakId == null) {
            Toast.makeText(this, "泄漏 ID 无效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val leakInfo = LeakStore.getById(this, leakId)
        if (leakInfo == null) {
            Toast.makeText(this, "未找到泄漏记录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // 顶部概览卡片
        findViewById<TextView>(R.id.tvClassName).text = leakInfo.className

        val chipLeakType = findViewById<Chip>(R.id.chipLeakType)
        chipLeakType.text = leakInfo.leakType.name

        findViewById<TextView>(R.id.tvTime).text = SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(Date(leakInfo.timestamp))

        val tvRetainedSize = findViewById<TextView>(R.id.tvRetainedSize)
        val retainedSize = leakInfo.leakTraceModel?.leakingObject?.retainedHeapByteSize
        if (retainedSize != null) {
            tvRetainedSize.text = "保留内存: $retainedSize"
        } else {
            tvRetainedSize.visibility = View.GONE
        }

        // GC Root
        val gcRoot = leakInfo.leakTraceModel?.gcRootType
            ?: leakInfo.gcRoots.firstOrNull()
            ?: "Unknown"
        findViewById<TextView>(R.id.tvGcRoot).text = gcRoot

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        val fallbackScroll = findViewById<HorizontalScrollView>(R.id.fallbackScroll)
        val tvFallbackTrace = findViewById<TextView>(R.id.tvFallbackTrace)

        if (leakInfo.leakTraceModel != null) {
            // 结构化数据可用：使用 RecyclerView 分层展示引用链
            recyclerView.visibility = View.VISIBLE
            fallbackScroll.visibility = View.GONE

            val adapter = LeakTraceAdapter()
            recyclerView.layoutManager = LinearLayoutManager(this)
            recyclerView.adapter = adapter

            val nodes = leakInfo.leakTraceModel.elements.map { element ->
                LeakTraceNode(
                    objectModel = element.originObject,
                    reference = element.reference,
                    isSuspect = element.isSuspect
                )
            }.toMutableList()

            // 将泄漏目标对象追加为引用链终点
            leakInfo.leakTraceModel.leakingObject.let { leaking ->
                nodes.add(
                    LeakTraceNode(
                        objectModel = leaking,
                        reference = null,
                        isSuspect = false,
                        isLeakingObject = true
                    )
                )
            }

            adapter.submitList(nodes)
        } else {
            // 降级方案：直接展示原始 leakTrace 文本
            recyclerView.visibility = View.GONE
            fallbackScroll.visibility = View.VISIBLE
            tvFallbackTrace.text = leakInfo.leakTrace ?: leakInfo.description
        }

        // 操作按钮交互
        val btnCopy = findViewById<MaterialButton>(R.id.btnCopy)
        val btnExpand = findViewById<MaterialButton>(R.id.btnExpand)
        val stackTraceCard = findViewById<MaterialCardView>(R.id.stackTraceCard)
        val tvStackTrace = findViewById<TextView>(R.id.tvStackTrace)

        btnCopy.setOnClickListener {
            val text = leakInfo.leakTrace ?: leakInfo.description
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("LeakTrace", text))
            Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }

        btnExpand.setOnClickListener {
            if (stackTraceCard.visibility == View.GONE) {
                stackTraceCard.visibility = View.VISIBLE
                tvStackTrace.text = leakInfo.leakTrace ?: leakInfo.description
                btnExpand.text = "收起完整堆栈"
            } else {
                stackTraceCard.visibility = View.GONE
                btnExpand.text = "查看完整堆栈"
            }
        }
    }
}
