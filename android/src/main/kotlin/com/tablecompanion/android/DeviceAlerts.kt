package com.tablecompanion.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.tablecompanion.realtime.HostAlerts

/**
 * System notifications for the device that is hosting: a player waiting to be let in, and a
 * chat message for the GM. The tablet is usually face down on the table while the host runs,
 * so the browser page alone will not tell anybody that somebody is talking to them.
 *
 * Tapping one opens the GM console in [JoinActivity] — the same web app a player uses, already
 * signed in as the GM — so a join request can be approved straight from the notification.
 */
class DeviceAlerts(private val context: Context) : HostAlerts {

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Volatile
    private var chats = 0

    @Volatile
    private var waiting = 0

    init {
        ensureChannel()
    }

    override fun joinRequest(realName: String, characterName: String, race: String, kind: String) {
        waiting += 1
        val action = if (kind == "new_character") {
            "$realName is adding $characterName ($race)"
        } else {
            "$realName wants to join as $characterName ($race)"
        }
        val text = if (waiting == 1) action else "$waiting waiting · $action"
        post(REQUEST_ID, if (waiting == 1) "Player waiting" else "$waiting players waiting", text, ledger = true)
    }

    override fun chatMessage(from: String, preview: String, privateToGm: Boolean) {
        chats += 1
        val line = oneLine(preview).take(160)
        val title = when {
            privateToGm -> "Private message from $from"
            chats == 1 -> "Message from $from"
            else -> "$chats new messages"
        }
        post(CHAT_ID, title, line, ledger = false)
    }

    /** Called when somebody opens the app: the alerts have been seen. */
    fun clear() {
        chats = 0
        waiting = 0
        manager.cancel(CHAT_ID)
        manager.cancel(REQUEST_ID)
    }

    // ---------- posting ----------

    private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    private fun post(id: Int, title: String, text: String, ledger: Boolean) {
        if (!canNotify()) return
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(if (ledger) android.R.drawable.stat_notify_more else android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openConsole())
            .build()
        runCatching { manager.notify(id, notification) }
            .onFailure { Log.w(TAG, "Could not post a notification", it) }
    }

    /** Tapping a notification goes straight to the GM console, signed in. */
    private fun openConsole(): PendingIntent {
        // The service keeps this address fresh: a ticket minted when the notification was
        // posted would already have expired by the time somebody tapped it.
        val console = HostHolder.state.gmLink
        val intent = if (console != null) {
            Intent(context, JoinActivity::class.java).putExtra(JoinActivity.EXTRA_URL, console)
        } else {
            Intent(context, MainActivity::class.java)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            OPEN_REQUEST,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Table alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Chat messages and players waiting to join while this device hosts."
            },
        )
    }

    companion object {
        private const val TAG = "TableCompanion"
        private const val CHANNEL = "alerts"
        private const val CHAT_ID = 2
        private const val REQUEST_ID = 3
        private const val OPEN_REQUEST = 4
    }
}
