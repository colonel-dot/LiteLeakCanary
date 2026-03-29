package com.example.debug_m

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class LeakActivity : AppCompatActivity() {

    companion object {
        // 静态集合制造泄漏
        val leakedActivities = mutableListOf<LeakActivity>()
        fun clearLeakedActivities() {
            leakedActivities.clear()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(android.R.layout.simple_list_item_1)

        // 自己加入静态列表，活动销毁时泄漏
        leakedActivities.add(this)
    }
}