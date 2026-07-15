package com.example.debug

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.MessageQueue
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
import java.util.*
import kotlin.concurrent.thread

private const val TAG = "MainActivity"

// 用于活动生命周期泄漏的监听器接口
interface SomeListener {
    fun onEvent()
}

//别忘了RefWatcher第65行的debug

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var refWatcher: RefWatcher


    // 用于制造泄漏的静态字段
    companion object {
        private var leakedActivity: MainActivity? = null
        private val leakedActivities = mutableListOf<MainActivity>()
        private val leakedHandlers = mutableListOf<Handler>()
        private val leakedThreads = mutableListOf<Thread>()
        private val leakedListeners = mutableListOf<SomeListener>()
        private val leakedFragments = mutableListOf<androidx.fragment.app.Fragment>()
        private val leakedServices = mutableListOf<android.app.Service>()
    }

    inner class MyHandler : Handler() {
        override fun handleMessage(msg: Message) {
            super.handleMessage(msg)
            Toast.makeText(this@MainActivity, "Handler处理消息", Toast.LENGTH_SHORT).show()
        }
    }

    val handler = Handler(Looper.getMainLooper()) {
        Toast.makeText(this, "Handler处理消息", Toast.LENGTH_SHORT).show()
        true
    }

    // 创建 Handler 子类的匿名 UClass + 实例化
    val handler2 = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            Toast.makeText(this@MainActivity, "Handler2处理消息", Toast.LENGTH_SHORT).show()
        }
    }

    // 单例泄漏示例
    object LeakySingleton {
        private var context: Context? = null

        fun setContext(ctx: Context) {
            context = ctx
        }

        fun getContext(): Context? = context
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


        // 初始化 LiteLeakCanary
        //LiteLeakCanary.install(application)
        refWatcher = LiteLeakCanary.refWatcher

        statusText = findViewById(R.id.tv_status)

        setupButtonListeners()
        updateStatus("LiteLeakCanary 已初始化")
    }


    private fun setupButtonListeners() {

        findViewById<Button>(R.id.btn_static_leak).setOnClickListener {
            createStaticLeak()
        }

        findViewById<Button>(R.id.btn_inner_class_leak).setOnClickListener {
            createInnerClassLeak()
        }

        findViewById<Button>(R.id.btn_singleton_leak).setOnClickListener {
            createSingletonLeak()
        }

        findViewById<Button>(R.id.btn_thread_leak).setOnClickListener {
            createThreadLeak()
        }

        findViewById<Button>(R.id.btn_handler_leak).setOnClickListener {
            createHandlerLeak()
        }

        findViewById<Button>(R.id.btn_collection_leak).setOnClickListener {
            createCollectionLeak()
        }

        findViewById<Button>(R.id.btn_activity_leak).setOnClickListener {
            createActivityLifecycleLeak()
        }

        findViewById<Button>(R.id.btn_fragment_leak).setOnClickListener {
            createFragmentLeak()
        }

        findViewById<Button>(R.id.btn_service_leak).setOnClickListener {
            createServiceLeak()
        }

        findViewById<Button>(R.id.btn_clear_leaks).setOnClickListener {
            clearAllLeaks()
        }

        findViewById<Button>(R.id.btn_normal_activity).setOnClickListener {

            val intent = Intent(this, NormalActivity::class.java)
            startActivity(intent)
        }
    }


    private fun createStaticLeak() {
        // 静态字段持有Activity引用，导致Activity无法被回收
        leakedActivity = this
        updateStatus("已创建静态引用泄漏: MainActivity被静态字段持有")
        Toast.makeText(this, "静态泄漏已创建", Toast.LENGTH_SHORT).show()
    }

    private fun createInnerClassLeak() {
        // 匿名内部类持有外部类引用
        val runnable = object : Runnable {
            override fun run() {
                // 内部类隐式持有外部MainActivity引用
                val message = "内部类泄漏: ${this@MainActivity.javaClass.simpleName}"
                runOnUiThread {
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                }
            }
        }

        // 将runnable保存到静态列表，防止被回收
        leakedThreads.add(Thread(runnable))
        updateStatus("已创建匿名内部类泄漏")
        Toast.makeText(this, "内部类泄漏已创建", Toast.LENGTH_SHORT).show()

    }

    private fun createSingletonLeak() {
        // 单例持有Context/Activity引用
        LeakySingleton.setContext(this)
        updateStatus("已创建单例泄漏: LeakySingleton持有Activity")
        Toast.makeText(this, "单例泄漏已创建", Toast.LENGTH_SHORT).show()

    }

    private fun createThreadLeak() {
        // 创建线程并持有Activity引用
        val thread = thread(start = true) {
            try {
                // 线程运行时间很长，持有Activity引用
                Thread.sleep(30000) // 30秒
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "线程还在运行", Toast.LENGTH_SHORT).show()
                }
            } catch (e: InterruptedException) {
                e.printStackTrace()
            }
        }

        // 保存到静态列表，防止线程被回收
        leakedThreads.add(thread)
        updateStatus("已创建线程泄漏: 线程持有Activity引用")
        Toast.makeText(this, "线程泄漏已创建", Toast.LENGTH_SHORT).show()

    }

    private fun createHandlerLeak() {
        // 非静态Handler持有Activity引用
        val handler = Handler(Looper.getMainLooper()) { msg ->
            Toast.makeText(this@MainActivity, "Handler处理消息", Toast.LENGTH_SHORT).show()
            true
        }

        // 发送延迟消息，使Handler持续持有Activity引用
        handler.sendEmptyMessageDelayed(0, 60000) // 60秒后

        // 保存到静态列表
        leakedHandlers.add(handler)
        updateStatus("已创建Handler泄漏: Handler持有Activity引用")
        Toast.makeText(this, "Handler泄漏已创建", Toast.LENGTH_SHORT).show()

    }

    private fun createCollectionLeak() {
        // 集合持有Activity引用且不清理
        leakedActivities.add(this)
        updateStatus("已创建集合泄漏: Activity被添加到静态列表")
        Toast.makeText(this, "集合泄漏已创建", Toast.LENGTH_SHORT).show()

    }

    private fun createActivityLifecycleLeak() {
        val intent = android.content.Intent(this, LeakActivity::class.java)
        startActivity(intent)
        statusText.text = "已创建 Activity 泄漏"
    }

    private fun createFragmentLeak() {
        // 碎片内存泄漏：创建并添加Fragment，但静态持有其引用
        val fragment = LeakyFragment()

        // 将Fragment添加到静态列表
        leakedFragments.add(fragment)

        // 添加到Activity（实际使用中）
        supportFragmentManager.beginTransaction()
            .add(R.id.fragment_container, fragment, "leaky_fragment")
            .commitNow()
        supportFragmentManager.beginTransaction().remove(fragment).commitNow()

        updateStatus("已创建碎片内存泄漏：静态持有Fragment引用")
        Toast.makeText(this, "碎片内存泄漏已创建", Toast.LENGTH_SHORT).show()

    }

    private fun createServiceLeak() {
        // 启动Service并创建泄漏
        val intent = Intent(this, LeakyService::class.java)

        // 启动Service，Service内部会保存自身实例到静态字段
        startService(intent)

        // 立即停止Service，但静态引用仍然持有，导致Service实例无法被回收
        stopService(intent)

        updateStatus("已创建Service内存泄漏: Service静态持有Activity引用且自身被静态持有")
        Toast.makeText(this, "Service内存泄漏已创建", Toast.LENGTH_SHORT).show()
    }

    private fun clearAllLeaks() {
        // 清除所有泄漏引用
        leakedActivity = null
        leakedActivities.clear()
        leakedHandlers.clear()
        leakedThreads.forEach { it.interrupt() }
        leakedThreads.clear()
        leakedListeners.clear()
        leakedFragments.clear()
        // 清除Fragment的静态列表
        LeakyFragment.clearLeakedList()

        // 清除单例中的Context
        LeakySingleton.setContext(this)

        // 清除Service泄漏
        leakedServices.clear()
        LeakyService.clearLeaks()

        updateStatus("已清除所有泄漏引用")
        Toast.makeText(this, "所有泄漏引用已清除", Toast.LENGTH_SHORT).show()
    }

    private fun updateStatus(message: String) {
        statusText.text = "状态：$message"
    }
}