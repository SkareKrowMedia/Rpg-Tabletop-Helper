package com.tablecompanion.android

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.webkit.JavascriptInterface

/**
 * System notifications for a player's device. The joined page is a WebView, and a WebView cannot
 * show the browser's own notifications: Chrome on Android only shows those built by a service
 * worker, and one cannot register against the host's self-signed certificate. So the page calls
 * this bridge instead, which posts on its own **Chat alerts** channel.
 *
 * Tapping one returns to the same page with the Messages tab open.
 */
class JoinAlerts(private val activity: Activity) {

    private val manager = activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** The page currently open, so a tap can load that same host again. */
    @Volatile
    var url: String? = null

    /** Called by the page whenever its link to the host changes, for the bar's indicator. */
    @Volatile
    var onConnection: ((Boolean) -> Unit)? = null

    init {
        ensureChannel()
    }

    /** Called from the page when a message arrives and the reader is not looking at Messages. */
    @JavascriptInterface
    fun notify(title: String, body: String) {
        if (!canNotify()) return
        val text = oneLine(body)
        val notification = Notification.Builder(activity, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(oneLine(title).take(80))
            .setContentText(text.take(160))
            .setStyle(Notification.BigTextStyle().bigText(text.take(600)))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openMessages())
            .build()
        runCatching { manager.notify(ID, notification) }
            .onFailure { Log.w(TAG, "Could not post a notification", it) }
    }

    /** The page says whether the host can be reached, including when it is showing the offline copy. */
    @JavascriptInterface
    fun setConnected(connected: Boolean) {
        runCatching { onConnection?.invoke(connected) }
    }

    /** Opening the app means the chat alerts have been seen. */
    fun clear() {
        manager.cancel(ID)
    }

    private fun openMessages(): PendingIntent {
        val target = url
        val intent = if (target != null) {
            Intent(activity, JoinActivity::class.java)
                .putExtra(JoinActivity.EXTRA_URL, target)
                .putExtra(JoinActivity.EXTRA_MESSAGES, true)
        } else {
            Intent(activity, MainActivity::class.java)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            activity,
            OPEN_REQUEST,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Chat alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Messages from the Game Master and the rest of the table."
            },
        )
    }

    companion object {
        // Same tag as HostService, so one `adb logcat -s TableCompanion` catches both ends.
        private const val TAG = "TableCompanion"
        private const val CHANNEL = "chat"
        private const val ID = 5
        private const val OPEN_REQUEST = 6
    }
}
