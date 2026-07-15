package com.example.liteleakcanary.notify

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import com.example.liteleakcanary.R

private const val TAG = "PermissionActivity"

class PermissionActivity : Activity() {

    companion object {
        private const val REQUEST_CODE = 100
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_permission)

        Log.d(TAG, "onCreate: 开始请求通知权限")

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_CODE
            )
        } else {
            // 低于 Android 13 不需要权限，直接发送通知
            LeakNotifier.sendPendingNotification(applicationContext)
            finish()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        Log.d(TAG, "onRequestPermissionsResult: requestCode=$requestCode, grantResults=${grantResults.joinToString()}")

        if (requestCode == REQUEST_CODE) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED

            if (granted) {
                Log.d(TAG, "onRequestPermissionsResult: 权限已授权")
                Toast.makeText(this, "通知权限已授权", Toast.LENGTH_SHORT).show()
                // 授权成功，发送待发送的通知
                LeakNotifier.sendPendingNotification(applicationContext)
            } else {
                Log.d(TAG, "onRequestPermissionsResult: 权限被拒绝")
                Toast.makeText(this, "未获得通知权限，无法发送泄漏通知", Toast.LENGTH_LONG).show()
            }
        }

        finish()
    }
}