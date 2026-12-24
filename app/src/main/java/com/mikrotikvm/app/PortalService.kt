package com.mikrotikvm.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * خدمة أمامية بتشغّل خادم تحويل بوابة الهوتسبوت وبتخلي عملية التطبيق حية
 * حتى والتطبيق في الخلفية — بدونها أندرويد بيجمّد العملية فطلبات كشف البوابة
 * من العملاء بتتعلق وما بيظهرش إشعار تسجيل الدخول.
 */
class PortalService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channelId = "portal_redirect"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(channelId, "Hotspot portal", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val lang = getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).getString("lang", "ar") ?: "ar"
        val text = if (lang == "en") {
            "Hotspot sign-in redirect is active"
        } else {
            "تحويل تسجيل دخول الهوتسبوت شغال"
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("MikroTik VM")
            .setContentText(text)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        PortalServer.start()
        return START_STICKY
    }

    override fun onDestroy() {
        PortalServer.stop()
        super.onDestroy()
    }
}
