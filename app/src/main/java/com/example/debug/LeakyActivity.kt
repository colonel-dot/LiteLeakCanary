package com.example.debug

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

class LeakyActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LEAK_MODE = "leak_mode"
        const val MODE_STATIC = 1
        const val MODE_INNER_CLASS = 2
        const val MODE_SINGLETON = 3
        const val MODE_THREAD = 4
        const val MODE_HANDLER = 5
        const val MODE_COLLECTION = 6

        // 静态引用泄漏：静态变量持有 LeakyActivity
        var leakedLeakyActivity: LeakyActivity? = null

        // 集合泄漏：静态列表持有 LeakyActivity
        val leakedLeakyActivities = mutableListOf<LeakyActivity>()

        // Handler 泄漏：静态列表持有 Handler（Handler 持有 LeakyActivity）
        val leakedLeakyHandlers = mutableListOf<Handler>()

        // 线程泄漏：静态列表持有 Thread（Thread 持有 LeakyActivity）
        val leakedLeakyThreads = mutableListOf<Thread>()

        // 匿名内部类泄漏：静态列表持有 Runnable（Runnable 持有 LeakyActivity）
        val leakedLeakyListeners = mutableListOf<Runnable>()

        fun clearLeaks() {
            leakedLeakyActivity = null
            leakedLeakyActivities.clear()
            leakedLeakyHandlers.forEach { it.removeCallbacksAndMessages(null) }
            leakedLeakyHandlers.clear()
            leakedLeakyThreads.forEach { it.interrupt() }
            leakedLeakyThreads.clear()
            leakedLeakyListeners.clear()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_leaky)

        val mode = intent.getIntExtra(EXTRA_LEAK_MODE, 0)
        createLeakByMode(mode)

        val tvHint = findViewById<TextView>(R.id.tv_hint)
        val modeName = when (mode) {
            MODE_STATIC -> "静态引用"
            MODE_INNER_CLASS -> "匿名内部类"
            MODE_SINGLETON -> "单例持有"
            MODE_THREAD -> "异步线程"
            MODE_HANDLER -> "Handler"
            MODE_COLLECTION -> "集合未清理"
            else -> "Activity 生命周期"
        }
        tvHint.text = "当前泄漏模式：$modeName\n\n点击返回键关闭本页，LiteLeakCanary 将检测到泄漏。"
    }

    private fun createLeakByMode(mode: Int) {
        when (mode) {
            MODE_STATIC -> {
                // 静态变量持有 LeakyActivity，销毁后无法回收
                leakedLeakyActivity = this
                showToast("静态引用泄漏已创建")
            }
            MODE_INNER_CLASS -> {
                // 匿名内部类隐式持有外部类 LeakyActivity 引用
                val runnable = object : Runnable {
                    override fun run() {
                        val name = this@LeakyActivity.javaClass.simpleName
                    }
                }
                leakedLeakyListeners.add(runnable)
                showToast("匿名内部类泄漏已创建")
            }
            MODE_SINGLETON -> {
                // 单例持有 LeakyActivity 的 Context
                MainActivity.LeakySingleton.setContext(this)
                showToast("单例泄漏已创建")
            }
            MODE_THREAD -> {
                // 线程持有 LeakyActivity 引用
                val t = thread(start = true) {
                    try {
                        Thread.sleep(30000)
                        this@LeakyActivity.runOnUiThread {
                            Toast.makeText(this@LeakyActivity, "线程还在运行", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: InterruptedException) {
                        e.printStackTrace()
                    }
                }
                leakedLeakyThreads.add(t)
                showToast("线程泄漏已创建")
            }
            MODE_HANDLER -> {
                // Handler 持有 LeakyActivity 引用
                val handler = Handler(Looper.getMainLooper()) {
                    Toast.makeText(this@LeakyActivity, "Handler处理消息", Toast.LENGTH_SHORT).show()
                    true
                }
                handler.sendEmptyMessageDelayed(0, 60000)
                leakedLeakyHandlers.add(handler)
                showToast("Handler泄漏已创建")
            }
            MODE_COLLECTION -> {
                // 静态集合持有 LeakyActivity
                leakedLeakyActivities.add(this)
                showToast("集合泄漏已创建")
            }
            else -> {
                // 默认：Activity 生命周期泄漏（加入静态集合）
                leakedLeakyActivities.add(this)
                showToast("Activity生命周期泄漏已创建")
            }
        }
    }

    private fun showToast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}