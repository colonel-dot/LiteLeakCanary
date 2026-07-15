package com.example.debug

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.liteleakcanary.core.LiteLeakCanary
import com.example.liteleakcanary.core.RefWatcher

private const val TAG = "MainActivity"

interface SomeListener {
    fun onEvent()
}

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var refWatcher: RefWatcher

    // 单例泄漏示例
    object LeakySingleton {
        private var context: Context? = null

        fun setContext(ctx: Context) {
            context = ctx
        }

        fun getContext(): Context? = context

        fun clear() {
            context = null
        }
    }

    // 用于 Fragment 泄漏的静态字段（Fragment 泄漏仍在 MainActivity 测试）
    companion object {
        private val leakedFragments = mutableListOf<androidx.fragment.app.Fragment>()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // 初始化 LiteLeakCanary（监测泄漏的逻辑仍在 MainActivity）
        refWatcher = LiteLeakCanary.refWatcher

        statusText = findViewById(R.id.tv_status)

        setupButtonListeners()
        updateStatus("LiteLeakCanary 已初始化")
    }

    private fun setupButtonListeners() {

        // 非页面类泄漏：启动 LeakyActivity，关闭后触发泄漏检测
        findViewById<Button>(R.id.btn_static_leak).setOnClickListener {
            startLeakyActivity(LeakyActivity.MODE_STATIC)
        }

        findViewById<Button>(R.id.btn_inner_class_leak).setOnClickListener {
            startLeakyActivity(LeakyActivity.MODE_INNER_CLASS)
        }

        findViewById<Button>(R.id.btn_singleton_leak).setOnClickListener {
            startLeakyActivity(LeakyActivity.MODE_SINGLETON)
        }

        findViewById<Button>(R.id.btn_thread_leak).setOnClickListener {
            startLeakyActivity(LeakyActivity.MODE_THREAD)
        }

        findViewById<Button>(R.id.btn_handler_leak).setOnClickListener {
            startLeakyActivity(LeakyActivity.MODE_HANDLER)
        }

        findViewById<Button>(R.id.btn_collection_leak).setOnClickListener {
            startLeakyActivity(LeakyActivity.MODE_COLLECTION)
        }

        // Activity 生命周期泄漏：启动 LeakyActivity（默认模式）
        findViewById<Button>(R.id.btn_activity_leak).setOnClickListener {
            startLeakyActivity(0)
        }

        // Fragment 泄漏：仍在 MainActivity 中测试
        findViewById<Button>(R.id.btn_fragment_leak).setOnClickListener {
            createFragmentLeak()
        }

        // Service 泄漏：仍在 MainActivity 中测试
        findViewById<Button>(R.id.btn_service_leak).setOnClickListener {
            createServiceLeak()
        }

        findViewById<Button>(R.id.btn_clear_leaks).setOnClickListener {
            clearAllLeaks()
        }

        findViewById<Button>(R.id.btn_normal_activity).setOnClickListener {
            startActivity(Intent(this, NormalActivity::class.java))
        }
    }

    // 启动 LeakyActivity 制造泄漏
    private fun startLeakyActivity(mode: Int) {
        val intent = Intent(this, LeakyActivity::class.java).apply {
            putExtra(LeakyActivity.EXTRA_LEAK_MODE, mode)
        }
        startActivity(intent)
        updateStatus("已启动 LeakyActivity，关闭后即可触发泄漏检测")
    }

    private fun createFragmentLeak() {
        val fragment = LeakyFragment()
        leakedFragments.add(fragment)
        supportFragmentManager.beginTransaction()
            .add(R.id.fragment_container, fragment, "leaky_fragment")
            .commitNow()
        supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        updateStatus("已创建碎片内存泄漏：静态持有Fragment引用")
        Toast.makeText(this, "碎片内存泄漏已创建", Toast.LENGTH_SHORT).show()
    }

    private fun createServiceLeak() {
        val intent = Intent(this, LeakyService::class.java)
        startService(intent)
        stopService(intent)
        updateStatus("已创建Service内存泄漏")
        Toast.makeText(this, "Service内存泄漏已创建", Toast.LENGTH_SHORT).show()
    }

    private fun clearAllLeaks() {
        // 清除 LeakyActivity 中的所有静态引用
        LeakyActivity.clearLeaks()

        // 清除单例中的 Context
        LeakySingleton.clear()

        // 清除 Fragment 泄漏
        leakedFragments.clear()

        // 清除 Service 泄漏
        LeakyService.clearLeaks()

        updateStatus("已清除所有泄漏引用")
        Toast.makeText(this, "所有泄漏引用已清除", Toast.LENGTH_SHORT).show()
    }

    private fun updateStatus(message: String) {
        statusText.text = "状态：$message"
    }
}