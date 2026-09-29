package com.droidroute.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.droidroute.app.MainActivity
import com.droidroute.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lifecycle state exposed to the UI. */
enum class ServiceState { STOPPED, STARTING, RUNNING, STOPPING }

/**
 * Foreground service shell that will host the gateway server (T-011+).
 * No server logic here: startForeground with the dataSync type, a persistent
 * low-importance notification showing port and bind mode, START_STICKY semantics
 * and an explicit stop action (docs: plan/phase-00-foundation/T-007).
 */
class DroidRouteService : Service() {

    private val _state = MutableStateFlow(ServiceState.STOPPED)
    val state: StateFlow<ServiceState> = _state.asStateFlow()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            _state.value = ServiceState.STOPPING
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            _state.value = ServiceState.STOPPED
            return START_NOT_STICKY
        }

        _state.value = ServiceState.STARTING
        val config = ServerConfig() // Defaults until settings are wired (T-011).
        val notification = buildNotification(config)
        startAsForeground(notification)
        _state.value = ServiceState.RUNNING
        return START_STICKY
    }

    override fun onDestroy() {
        _state.value = ServiceState.STOPPED
        super.onDestroy()
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+ requires the explicit type; declared in the manifest too.
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(config: ServerConfig): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_STOP,
            Intent(this, DroidRouteService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val contentIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_CONTENT,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val bindLabel = getString(
            if (config.bindMode == BindMode.LOCAL) R.string.bind_mode_local else R.string.bind_mode_external,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text, config.port, bindLabel))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.notification_action_stop), stopIntent)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "droidroute_gateway"
        const val ACTION_STOP = "com.droidroute.server.STOP"
        const val NOTIFICATION_ID = 1
        private const val REQUEST_CODE_STOP = 2
        private const val REQUEST_CODE_CONTENT = 3

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DroidRouteService::class.java),
            )
        }

        fun stop(context: Context) {
            // stopService instead of a start-with-action: works regardless of background
            // start restrictions; the notification is removed on destroy.
            context.stopService(Intent(context, DroidRouteService::class.java))
        }

        fun hasNotificationPermission(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
    }
}
