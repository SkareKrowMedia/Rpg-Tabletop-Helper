package com.tablecompanion.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.tablecompanion.HostConfig
import com.tablecompanion.HostRuntime
import com.tablecompanion.android.db.AndroidDb
import com.tablecompanion.installTableCompanion
import com.tablecompanion.seed.SampleData
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import java.io.File

/**
 * Keeps the campaign hosted while the tablet is put down: a foreground notification,
 * plus a partial wake lock and a Wi-Fi lock (master notes section 13).
 */
class HostService : Service() {

    private var engine: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
    @Volatile
    private var starting = false
    private var alerts: DeviceAlerts? = null
    @Volatile
    private var runtime: HostRuntime? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val main = Handler(Looper.getMainLooper())

    /**
     * A console link works once, for a couple of minutes, so the screen refreshes it while
     * the tablet sits on the table and the GM may look at it at any moment.
     */
    private val gmLinkTicker = object : Runnable {
        override fun run() {
            publishGmLink()
            main.postDelayed(this, 60_000)
        }
    }

    private fun publishGmLink() {
        val runtime = runtime ?: return
        val state = HostHolder.state
        if (!state.running) return
        HostHolder.state = state.copy(gmLink = runtime.gmLink())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopHosting()
            return START_NOT_STICKY
        }
        startHosting()
        return START_STICKY
    }

    private fun startHosting() {
        if (engine != null || starting) {
            updateNotification()
            return
        }
        starting = true

        createChannel()
        startForegroundCompat(
            buildNotification(HostHolder.State(running = true, message = "Starting the host…")),
        )
        acquireLocks()
        HostHolder.state = HostHolder.State(running = true, message = "Starting the host…")

        Thread {
            try {
                val dataDir = File(filesDir, "host").apply { mkdirs() }
                val config = HostConfig(
                    port = 8443,
                    dataDir = dataDir.toPath(),
                    webDir = dataDir.toPath(),
                    webContent = AssetWebContent(assets),
                )
                val hostRuntime = HostRuntime(
                    config,
                    AndroidDb(File(dataDir, "campaign.db")),
                    DeviceAlerts(applicationContext).also { alerts = it },
                    // Lets the GM console in the browser stop hosting, since Fire OS does not
                    // show the app's quick settings tile.
                    onStopHosting = { main.post { stopHosting() } },
                )
                runtime = hostRuntime
                SampleData.seed(hostRuntime.store) { name ->
                    runCatching { assets.open(name).use { it.readBytes() } }.getOrNull()
                }
                val material = hostRuntime.tls
                val server = embeddedServer(
                    factory = Netty,
                    configure = {
                        // Android's TLS engine answers `null` instead of "" when it was asked
                        // whether ALPN was used, and Netty's JDK ALPN wrapper then fails the
                        // handshake (KTOR-5065), so the page's wss://…/ws is reset. HTTP/2
                        // would need ALPN, but this host only speaks HTTP/1.1 anyway.
                        enableHttp2 = false
                        sslConnector(
                            keyStore = material.keyStore,
                            keyAlias = material.alias,
                            keyStorePassword = { material.password },
                            privateKeyPassword = { material.password },
                        ) {
                            host = "0.0.0.0"
                            port = config.port
                        }
                    },
                ) {
                    installTableCompanion(hostRuntime.api)
                }
                server.start(wait = false)
                // The button in the notification can stop hosting while this thread is still
                // seeding, before the server had a chance to land in `engine`.
                if (!HostHolder.state.running) {
                    server.stop(200, 500)
                    return@Thread
                }
                engine = server

                HostHolder.reloadSampleData = {
                    SampleData.reload(hostRuntime.store) { name ->
                        runCatching { assets.open(name).use { it.readBytes() } }.getOrNull()
                    }
                }
                HostHolder.clearAlerts = { alerts?.clear() }
                HostHolder.refreshGmLink = {
                    publishGmLink()
                    HostHolder.state.gmLink
                }

                HostHolder.state = HostHolder.State(
                    running = true,
                    message = "Hosting.",
                    url = hostRuntime.url,
                    joinCode = hostRuntime.store.session().joinCode,
                    gmLink = hostRuntime.gmLink(),
                )
                main.postDelayed(gmLinkTicker, 60_000)
                updateNotification()
                HostTileService.refresh(this@HostService)
            } catch (error: Throwable) {
                Log.e(TAG, "Could not start the host", error)
                starting = false
                HostHolder.state = HostHolder.State(
                    running = false,
                    message = "Could not start: ${error.message}",
                )
                stopHosting()
            }
        }.start()
    }

    private fun stopHosting() {
        starting = false
        main.removeCallbacks(gmLinkTicker)
        engine?.stop(500, 1_000)
        engine = null
        runtime = null
        HostHolder.reloadSampleData = null
        HostHolder.clearAlerts = null
        HostHolder.refreshGmLink = null
        alerts?.clear()
        alerts = null
        releaseLocks()
        HostHolder.state = HostHolder.State(running = false, message = "Hosting is stopped.")
        HostTileService.refresh(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(gmLinkTicker)
        engine?.stop(500, 1_000)
        engine = null
        runtime = null
        HostHolder.reloadSampleData = null
        HostHolder.clearAlerts = null
        HostHolder.refreshGmLink = null
        alerts = null
        releaseLocks()
        super.onDestroy()
    }

    // ---------- notification ----------

    private fun createChannel() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Hosting the table", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Shows that this device is hosting, with the join code and a stop button."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            val type = if (Build.VERSION.SDK_INT >= 34) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(HostHolder.state))
    }

    private fun buildNotification(state: HostHolder.State): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, HostService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // A player can see this card while the tablet sits on the table, so it says what the
        // device is doing, and its button is the quick way to stop hosting without the app.
        val hosting = state.running && state.joinCode != null
        val text = if (hosting) {
            "Join code ${state.joinCode} · ${state.url}"
        } else {
            state.message
        }
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(if (hosting) "Hosting the table" else "Table Companion")
            .setContentText(text)
            .setStyle(
                Notification.BigTextStyle().bigText(
                    if (hosting) "$text\nThe table stays hosted while the screen is off." else text,
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        // Always offered, even while the host is still starting, so "Starting the host…"
        // can be stopped from the shade as well.
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "Stop hosting",
                stop,
            ).build(),
        )
        return builder.build()
    }

    // ---------- locks ----------

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$TAG:host").apply {
            setReferenceCounted(false)
            acquire()
        }

        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL, "$TAG:host").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
    }

    companion object {
        const val ACTION_START = "com.tablecompanion.android.START"
        const val ACTION_STOP = "com.tablecompanion.android.STOP"

        private const val TAG = "TableCompanion"
        // A new channel id because an old "hosting" channel may have been created silent
        // (IMPORTANCE_LOW): its importance cannot be raised again once it exists.
        private const val CHANNEL = "hosting2"
        private const val NOTIFICATION_ID = 1
    }
}
