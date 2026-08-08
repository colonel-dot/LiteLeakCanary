package com.example.debug

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message

// ─────────────────────────────────────────────────────────────────
// 1. HandlerLeak — 3 种触发方式
// ─────────────────────────────────────────────────────────────────

// ✓ 非静态 Handler 子类（在 Activity 内部）
class HandlerDemoActivity : Activity() {
    inner class MyHandler : Handler() {
        override fun handleMessage(msg: Message) {}
    }

    fun demoDirectNew() {
        // ✓ 在 Activity 中直接 new Handler()
        val h = Handler(Looper.getMainLooper())
        h.postDelayed({
            // ✓ Lambda 隐式捕获 Activity
        }, 60000)
    }
}

class HandlerSampleDemoActivity : Activity() {

    val h = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 现在这行代码在函数内部，语法完全合法
        h.postDelayed({
            // Lambda 隐式捕获 Activity
        }, 60000)
    }

    override fun onDestroy() {
        super.onDestroy()
        h.removeCallbacksAndMessages(null);

    }
}

// ─────────────────────────────────────────────────────────────────
// 2. StaticFieldLeak — 2 种触发方式
// ─────────────────────────────────────────────────────────────────

// ✓ 静态字段持有 Activity 实例
class StaticDemoActivity : Activity() {
    companion object {
        var leaked: StaticDemoActivity? = null
        val leakedList = mutableListOf<StaticDemoActivity>()
    }
}

// ─────────────────────────────────────────────────────────────────
// 3. AnonymousClassLeak
// ─────────────────────────────────────────────────────────────────

// ✓ 匿名 Runnable 隐式持有外部 Activity 引用
class AnonymousDemoActivity : Activity() {
    fun createAnonymousLeak(): Runnable {
        return object : Runnable {
            override fun run() {
                this@AnonymousDemoActivity.javaClass.simpleName
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────
// 4. SingletonContextLeak
// ─────────────────────────────────────────────────────────────────

// 单例类（名字含 Singleton，触发检测规则）
object DemoSingleton {
    private var ctx: Context? = null
    fun setContext(context: Context) { ctx = context }
}

// ✓ Activity 中把 this 传给单例的 setContext
class SingletonDemoActivity : Activity() {
    override fun onResume() {
        super.onResume()
        DemoSingleton.setContext(this)
    }
}

// ─────────────────────────────────────────────────────────────────
// 5. NonStaticInnerClassLeak
// ─────────────────────────────────────────────────────────────────

// ✓ 非静态内部类（非 static → 隐式持有外部 Activity）
class InnerClassDemoActivity : Activity() {
    inner class LeakyRunnable : Runnable {
        override fun run() {}
    }
}

// ✓ 对照：静态内部类不会触发
class SafeDemoActivity : Activity() {
    class SafeRunnable : Runnable {
        override fun run() {}
    }
}