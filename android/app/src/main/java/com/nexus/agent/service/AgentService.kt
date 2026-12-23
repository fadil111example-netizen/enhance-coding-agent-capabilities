package com.nexus.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nexus.agent.MainActivity
import com.nexus.agent.R

/**
 * Foreground service agar agen (dan koneksi localhost ke Termux/Debian) tetap hidup saat layar mati atau aplikasi di
 * latar belakang. Menahan CPU ([PowerManager.WakeLock]) dan Wi-Fi ([WifiManager.WifiLock]) selama tool berjalan.
 *
 * Kunci memakai batas waktu pendek dan diperpanjang berkala, jadi tidak pernah "bocor" bila service mati mendadak.
 */
class AgentService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val renew = object : Runnable {
        override fun run() {
            acquireLocks()
            handler.postDelayed(this, RENEW_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (e: Exception) {
            // Android 12+ bisa menolak start foreground dari latar belakang; tanpa service tool tetap jalan sebisanya.
            stopSelf()
            return START_NOT_STICKY
        }
        acquireLocks()
        handler.removeCallbacks(renew)
        handler.postDelayed(renew, RENEW_MS)
        return START_NOT_STICKY
    }

    /** Ambil/perpanjang WakeLock CPU dan WifiLock. Dipanggil berkala selama service hidup. */
    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nexus:agent").also {
                it.setReferenceCounted(false)
                wakeLock = it
            }
            wl.acquire(LOCK_TIMEOUT_MS)
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val wf = wifiLock ?: wm.createWifiLock(
                    if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "nexus:agent-wifi",
                ).also {
                    it.setReferenceCounted(false)
                    wifiLock = it
                }
                if (!wf.isHeld) wf.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(renew)
        releaseLocks()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "nexus_background"
        private const val NOTIF_ID = 4201

        /** WakeLock otomatis lepas setelah 10 menit bila tidak diperpanjang. */
        private const val LOCK_TIMEOUT_MS = 10 * 60 * 1000L

        /** Perpanjang tiap 4 menit selama service hidup. */
        private const val RENEW_MS = 4 * 60 * 1000L

        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, AgentService::class.java)) }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, AgentService::class.java)) }
        }
    }
}
