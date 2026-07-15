package com.example.liteleakcanary.notify

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

/**
 * 透明中转 Activity，仅用于请求通知权限。
 * 权限结果回调后自动发送暂存的通知，然后 finish。
 */
class PermissionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_CODE
            )
        } else {
            // API < 33 无需权限，直接发送暂存通知
            LeakNotifier.flushPendingNotifications(this)
            finish()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE
            && grantResults.isNotEmpty()
            && grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            LeakNotifier.flushPendingNotifications(this)
        }
        finish()
    }

    companion object {
        const val REQUEST_CODE = 2002
    }
}
