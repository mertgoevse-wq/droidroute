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
import com.droidroute.logging.LogLevel
import com.droidroute.logging.LogWriter
import com.droidroute.store.ExternalConsentStore
import com.droidroute.store.PortSettingStore
import com.droidroute.store.ServerModeStore
import com.droidroute.store.SettingsDataStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the gateway server.
 *
 * The service holds no server logic of its own: it starts and stops a
 * [ServerController] and renders whatever state the controller reports. That
 * split is what makes the lifecycle testable on a plain JVM (D-010) — the
 * interesting behaviour is all in the controller, and this class is the
 * Android adapter around it.
 *
 * T-007 established the service shell and the notification channel; T-012
 * connects it to the real server and makes the notification tell the truth.
 */
class DroidRouteService : Service() {

    private val controller = ServerController(refusalRecorder = RefusalRecorder(::logRefusal))
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null

    /**
     * The state a bound UI observes. Mirrors [controller]'s state by
     * projection, so the UI can never disagree with what is listening.
     */
    val state: StateFlow<ServerState> get() = controller.state

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        observeState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopGateway()
            return START_NOT_STICKY
        }

        // A null action is a sticky restart: bring the gateway back up on the
        // configuration it was last running with. Reading the stored consent is
        // a suspend read, so the start is launched on the service scope rather
        // than run on the main thread's critical path; the controller's own
        // idempotency covers a second onStartCommand arriving in between.
        serviceScope.launch {
            val config = configFor()
            val state = controller.start(config)
            // Persist what actually came up, not what was requested: the next
            // restart must restore a configuration that is known to have worked (T-018).
            if (state is ServerState.Running) {
                val store = SettingsDataStore.get(this@DroidRouteService)
                ServerModeStore(store).record(config.bindMode, config.authMode)
                PortSettingStore(store).recordBoundPort(config.port)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        // Cancel before stopping so no collector survives the service. The
        // controller is stopped either way, but leaving the scope alive would
        // let a queued notification redraw after teardown.
        stateJob?.cancel()
        stateJob = null
        serviceScope.cancel()
        controller.stop()
        super.onDestroy()
    }

    /**
     * The configuration to start with. Settings persistence lands in T-018, so
     * this is the documented default (D-003) until then; an explicit intent
     * extra wins so a caller can request a specific port without waiting for
     * the settings task.
     *
     * T-014 adds the two values the auth floor reads: the auth mode, and the
     * owner's recorded external consent. Consent is *not* an intent extra —
     * it comes from the store, because a caller that can pass consent in an
     * intent is a caller that can hand the floor whatever it wants to hear.
     * The extras exist for the mode and the port only.
     */
    private suspend fun configFor(): ServerConfig {
        val store = SettingsDataStore.get(this)
        val snapshot = StartupSnapshot.build(
            storedPort = PortSettingStore(store).currentPort(),
            storedBindMode = ServerModeStore(store).currentBindModeName(),
            storedAuthMode = ServerModeStore(store).currentAuthModeName(),
            // Consent is read from the store only, never from a caller: a caller
            // that can pass consent is a caller that can satisfy the floor.
            consent = ExternalConsentStore(store).currentConsent(),
            // The provider registry does not exist yet (phase 02); no rows are restored.
            providers = emptyList(),
            knownProviderIds = emptySet(),
        )
        val logs = logger()
        snapshot.notes.forEach { note ->
            logs.log(task = LOG_TASK, action = "restore", target = "startup", result = note, level = LogLevel.WARN)
        }
        val config = snapshot.config
        logs.log(
            task = LOG_TASK,
            action = "startup",
            target = "port=${config.port} bind=${config.bindMode.label} auth=${config.authMode.name.lowercase()}",
            result = "providers=${snapshot.providerCount}",
        )
        return config
    }

    /**
     * Writes a refusal through the app logger.
     *
     * The refusal is the app's answer to "why is it not running", and an
     * answer the owner never sees is indistinguishable from a bug. It is a
     * `warn` rather than an `error` because nothing threw — the floor did its
     * job — but it is in the chain log either way, so a support session can
     * show *that* a start was refused and why without the phone.
     */
    private fun logRefusal(refusal: BindRefusal) {
        logger().log(
            task = LOG_TASK,
            action = "refuse",
            target = "bind=${refusal.bindMode.label} auth=${refusal.authMode.name.lowercase()}",
            result = "${refusal.code.name.lowercase()}: ${refusal.reason}",
            level = LogLevel.WARN,
        )
    }

    /**
     * The app's structured logger, under the app's own files directory.
     *
     * Built here rather than injected because [LogWriter] is the one component
     * that needs the `filesDir` path, and the service is the only place a
     * `Context` is allowed. The directory layout mirrors the repository's
     * `logs/tasks` + `logs/daily` so one `grep` works on either side; these
     * files live in app-private storage and are never pushed to Git.
     */
    private fun logger(): LogWriter {
        val existing = appLogger
        if (existing != null) return existing
        val root = File(filesDir, "logs")
        return LogWriter(
            tasksDir = File(root, "tasks"),
            dailyDir = File(root, "daily"),
        ).also { appLogger = it }
    }

    /**
     * Renders the controller's state into the notification.
     *
     * Collection is conflated and throttled on purpose: this collector exists
     * so the notification is never *stale*, and a notification that is one
     * frame behind a state change is indistinguishable to the user from one
     * that is correct. Intermediate transitions (Starting, Stopping) are
     * dropped rather than drawn, because flashing "stopping" for the 20 ms a
     * stop takes is noise.
     */
    private fun observeState() {
        stateJob?.cancel()
        stateJob = serviceScope.launch {
            controller.state.collect { state ->
                when (state) {
                    is ServerState.Stopped -> stopForeground(STOP_FOREGROUND_REMOVE)
                    // Running and Failed are the two states worth a redraw; the
                    // transient ones are represented by the next one instead.
                    is ServerState.Running, is ServerState.Failed -> postNotification(state)
                    is ServerState.Starting, is ServerState.Stopping -> Unit
                }
            }
        }
    }

    private fun stopGateway() {
        controller.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Shows [state] as the ongoing notification. The first call must also
     * promote the service to the foreground, which Android requires within a
     * few seconds of `startForegroundService` — so the Starting/Running path
     * goes through [startAsForeground] rather than only posting.
     */
    private fun postNotification(state: ServerState) {
        val text = format(state)
        val notification = buildNotification(text)
        if (state is ServerState.Running) {
            startAsForeground(notification)
        } else {
            // A failed gateway keeps the service alive so the reason stays
            // visible and the stop action still works, but it is no longer
            // "ongoing" — an ongoing notification that says "not running"
            // would be a lie the user cannot dismiss.
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, notification)
        }
    }

    /**
     * The user-visible text for a state. Kept beside the `strings.xml`
     * resources so no English sentence is hardcoded in a code path.
     */
    private fun format(state: ServerState): NotificationText = when (state) {
        is ServerState.Running -> {
            val bindLabel = getString(
                when (state.config.bindMode) {
                    BindMode.LOCAL -> R.string.bind_mode_local
                    BindMode.LAN -> R.string.bind_mode_lan
                    BindMode.EXTERNAL -> R.string.bind_mode_external
                },
            )
            NotificationText(
                title = getString(R.string.notification_title),
                // Same port and bind mode that /health reports, from the same
                // ServerConfig — so the two can never disagree.
                body = getString(R.string.notification_text, state.config.port, bindLabel),
                ongoing = true,
            )
        }
        is ServerState.Failed -> NotificationText(
            title = getString(R.string.notification_failed_title),
            body = state.reason,
            ongoing = false,
        )
        is ServerState.Starting -> NotificationText(
            title = getString(R.string.notification_title),
            body = getString(R.string.notification_starting),
            ongoing = true,
        )
        is ServerState.Stopping, is ServerState.Stopped -> NotificationText(
            title = getString(R.string.notification_title),
            body = getString(R.string.notification_stopped),
            ongoing = false,
        )
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+ requires the explicit type; declared in the manifest too.
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: NotificationText): Notification {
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
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setOngoing(text.ongoing)
            .setOnlyAlertOnce(true)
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

        /** Log task label for records the app itself writes (not a plan task). */
        private const val LOG_TASK = "app"

        /** Starts the service. The configuration comes from storage, not from the caller (T-018). */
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

        /**
         * The single app logger, kept alive for the process so refusal lines
         * are not written into a writer that is about to be closed.
         */
        @Volatile
        private var appLogger: LogWriter? = null

        fun hasNotificationPermission(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
    }
}
