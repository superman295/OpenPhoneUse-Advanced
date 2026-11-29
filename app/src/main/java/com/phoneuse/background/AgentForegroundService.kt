package com.phoneuse.background

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.phoneuse.i18n.tr
import com.phoneuse.notify.Notifier
import com.phoneuse.ui.MainActivity
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the process eligible while an agent run is actively executing. This is deliberately narrow: it is not a
 * promise that Android will keep the process forever, and it does not make visual accessibility control possible on
 * a locked screen. It materially improves survival of network/terminal/file work while the app is minimized.
 */
class AgentForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = Notifier.builder(this, Notifier.Channel.PROGRESS)
            .setContentTitle(tr("OpenPhoneUse Advanced is working", "OpenPhoneUse Advanced가 작업 중이에요"))
            .setContentText(tr("Keeping the active AI task alive while the app is minimized", "앱을 내려도 실행 중인 AI 작업을 유지해요"))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID, notification)
        }
        return START_STICKY
    }

    companion object {
        private const val ID = 4101
        private val active = AtomicInteger(0)

        fun begin(context: Context) {
            if (active.incrementAndGet() != 1) return
            val intent = Intent(context, AgentForegroundService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            }.onFailure {
                active.decrementAndGet()
                Log.w("AgentForegroundService", "could not start foreground service", it)
            }
        }

        fun end(context: Context) {
            if (active.updateAndGet { if (it > 0) it - 1 else 0 } == 0) {
                runCatching { context.stopService(Intent(context, AgentForegroundService::class.java)) }
            }
        }
    }
}
