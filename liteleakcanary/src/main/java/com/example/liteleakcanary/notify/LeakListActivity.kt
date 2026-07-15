package com.example.liteleakcanary.notify

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.liteleakcanary.R
import com.example.liteleakcanary.serialization.LeakStore
import com.google.android.material.appbar.MaterialToolbar

class LeakListActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_leak_list)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        val tvEmpty = findViewById<TextView>(R.id.tvEmpty)

        val leaks = LeakStore.getAll(this).sortedByDescending { it.timestamp }

        if (leaks.isEmpty()) {
            recyclerView.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
        } else {
            recyclerView.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE

            val adapter = LeakListAdapter { leakInfo ->
                val intent = Intent(this, LeakDetailActivity::class.java).apply {
                    putExtra(LeakDetailActivity.EXTRA_LEAK_ID, leakInfo.id)
                }
                startActivity(intent)
            }
            recyclerView.layoutManager = LinearLayoutManager(this)
            recyclerView.adapter = adapter
            adapter.submitList(leaks)
        }
    }
}