package com.example.debug

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.debug.R

/**
 * 用于演示Fragment内存泄漏的示例Fragment
 * 1. 静态持有Fragment引用
 * 2. 匿名内部类持有外部引用
 * 3. 未取消注册的监听器
 */
class LeakyFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.fragment_leaky, container, false)
        return view
    }

}