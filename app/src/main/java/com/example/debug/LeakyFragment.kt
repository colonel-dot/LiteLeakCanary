package com.example.debug

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.debug_m.R

/**
 * 用于演示Fragment内存泄漏的示例Fragment
 * 1. 静态持有Fragment引用
 * 2. 匿名内部类持有外部引用
 * 3. 未取消注册的监听器
 */
class LeakyFragment : Fragment() {

    private lateinit var textView: TextView

    // 静态持有Fragment引用，导致泄漏
    companion object {
        private val leakedFragments = mutableListOf<LeakyFragment>()

        fun addToLeakedList(fragment: LeakyFragment) {
            leakedFragments.add(fragment)
        }

        fun clearLeakedList() {
            leakedFragments.clear()
        }
    }

    // 模拟未取消注册的监听器
    private val leakyClickListener = View.OnClickListener {
        // 使用Fragment上下文
        requireContext()
        textView.text = "已触发碎片泄漏事件"
        parentFragmentManager.beginTransaction()
            .remove(this)
            .commit()
    }

    // 模拟后台任务持有Fragment引用
    private val leakyRunnable = Runnable {
        // 持有Fragment引用 模拟长时间运行的任务
        Thread.sleep(10000)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.fragment_leaky, container, false)
        textView = view.findViewById(R.id.tv_fragment_text)

        // 设置点击监听器
        textView.setOnClickListener(leakyClickListener)

        // 启动泄漏的后台任务
        Thread(leakyRunnable).start()

        // 添加到静态泄漏列表
        addToLeakedList(this)

        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // 这里不移除点击监听器，也没有取消后台任务
    }

    override fun onDestroy() {
        super.onDestroy()
        // 没有清理静态引用
    }
}