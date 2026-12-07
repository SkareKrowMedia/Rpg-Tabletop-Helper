package com.tablecompanion.android

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.app.AlertDialog
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.security.MessageDigest

/**
 * Client mode: the same app pointed at somebody else's host. The certificate is pinned on
 * first use (SHA-256 of the DER), so a host whose certificate later changes is refused
 * instead of silently trusted. **Leave session** clears the cookies for this WebView, which
 * is what lets the next player on a shared tablet start as themselves. A host that cannot be
 * reached, or a certificate that cannot be read, is explained on the join screen instead of
 * leaving a blank page.
 */
class JoinActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var hostName: String
    private lateinit var problem: TextView
    private lateinit var retry: Button
    private lateinit var linkStatus: TextView
    private lateinit var alerts: JoinAlerts
    private var openMessages = false
    // The host stopped answering: the shell comes from the APK until the app restarts.
    private var hostAway = false
    private val pins by lazy { getSharedPreferences("tls_pins", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        hostName = Uri.parse(url).host.orEmpty()
        openMessages = intent.getBooleanExtra(EXTRA_MESSAGES, false)
        alerts = JoinAlerts(this).apply { this.url = url }
        // The page itself knows when the host is out of reach, so the bar says the same.
        alerts.onConnection = { connected -> runOnUiThread { paintLink(connected) } }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 16, 16, 16)
        }
        bar.addView(
            Button(this).apply {
                text = "Leave session"
                setOnClickListener { leaveSession() }
            },
        )
        bar.addView(
            TextView(this).apply {
                text = hostName
                textSize = 18f
                setPadding(24, 0, 0, 0)
            },
        )
        linkStatus = TextView(this).apply {
            text = "Connected"
            textSize = 15f
            setPadding(20, 0, 8, 0)
        }
        bar.addView(linkStatus)

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = pinningClient()
            // The page uses window.confirm/alert/prompt (kick, delete, leave, ...). A WebView
            // has no default implementation of these, so without a WebChromeClient every
            // confirm() returns false and the action silently does nothing.
            webChromeClient = object : WebChromeClient() {
                override fun onJsConfirm(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult,
                ): Boolean {
                    AlertDialog.Builder(this@JoinActivity)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                        .setOnCancelListener { result.cancel() }
                        .show()
                    return true
                }

                override fun onJsAlert(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult,
                ): Boolean {
                    AlertDialog.Builder(this@JoinActivity)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                        .setOnCancelListener { result.confirm() }
                        .show()
                    return true
                }
            }
            // The page cannot use the browser's notifications here; it posts through this instead.
            addJavascriptInterface(alerts, "TableNative")
        }

        problem = TextView(this).apply {
            textSize = 15f
            setPadding(16, 12, 16, 12)
            visibility = View.GONE
            setTextIsSelectable(true)
        }
        retry = Button(this).apply {
            text = "Try again"
            visibility = View.GONE
            setOnClickListener {
                hideProblem()
                web.reload()
            }
        }
        val problemRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(problem, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(retry)
        }

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(bar)
        column.addView(problemRow)
        column.addView(web, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(column)

        CookieManager.getInstance().setAcceptCookie(true)
        // "Open my last session offline" settles it up front: no failed round trip, the shell
        // comes from the APK on the first frame and the page reopens what this device read.
        if (intent.getBooleanExtra(EXTRA_OFFLINE, false)) hostAway = true
        web.loadUrl(url)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        // Opened from a notification, or back from another app: the alert has been seen.
        HostHolder.clearAlerts?.invoke()
        alerts.clear()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        alerts.url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (intent.getBooleanExtra(EXTRA_MESSAGES, false)) openMessagesTab()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    private fun leaveSession() {
        CookieManager.getInstance().removeAllCookies {
            web.clearCache(true)
            web.clearHistory()
            runOnUiThread { finish() }
        }
    }

    /** The notification tap asked for Messages; wait for the page to finish signing in. */
    private fun openMessagesTab() {
        web.evaluateJavascript(
            "(function open(attempt){" +
                "var app=document.getElementById('app-screen');" +
                "if(app&&!app.classList.contains('hidden')){" +
                "document.dispatchEvent(new CustomEvent('tc:open-messages'));return;}" +
                "if(attempt<40)setTimeout(function(){open(attempt+1);},250);})(0);",
            null,
        )
    }

    // ---------- certificate pinning ----------

    private fun paintLink(connected: Boolean) {
        linkStatus.text = if (connected) "Connected" else "Offline"
    }

    private fun pinningClient() = object : WebViewClient() {

        /**
         * With the host away, the page itself still has to run: this device's saved
         * material lives in the page's own storage, which is scoped to this host's
         * address. So the shell (but never /api/…) is served from the APK assets.
         */
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            if (!hostAway || request.method != "GET") return null
            if (request.url.host != hostName) return null
            val path = request.url.path.orEmpty()
            val asset = when {
                path.isEmpty() || path == "/" || path == "/index.html" -> "index.html"
                path == "/sw.js" -> "sw.js"
                path.startsWith("/css/") || path.startsWith("/js/") -> path.removePrefix("/")
                else -> return null
            }
            return runCatching {
                WebResourceResponse(mimeOf(asset), "UTF-8", assets.open(asset))
            }.getOrNull()
        }

        private fun mimeOf(asset: String): String = when {
            asset.endsWith(".css") -> "text/css"
            asset.endsWith(".js") -> "application/javascript"
            else -> "text/html"
        }
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            // A new load is retrying whatever the last message was about.
            hideProblem()
        }

        /**
         * The page keeps the native bridge attached, so it only ever runs from the host the
         * GM typed: a link to somewhere else would take the bridge with it.
         */
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val target = request?.url ?: return true
            if (target.host == hostName) return false
            showProblem(
                "Only the table's own address can open here. A link to " +
                    "${target.host.orEmpty()} was stopped.",
            )
            return true
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            // A notification was tapped: once the page is up, show the conversation.
            if (openMessages) {
                openMessages = false
                openMessagesTab()
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            if (request == null || !request.isForMainFrame) return
            val detail = error?.description?.toString().orEmpty()
            // The more specific SSL message is already up; keep it.
            if (detail.contains("ERR_SSL") || detail.contains("ERR_CERT")) return
            if (problem.visibility == View.VISIBLE && hostAway) return

            val away = detail.contains("ERR_CONNECTION") ||
                detail.contains("ERR_ADDRESS_UNREACHABLE") ||
                detail.contains("ERR_NAME_NOT_RESOLVED") ||
                detail.contains("ERR_TIMED_OUT") ||
                detail.contains("ERR_INTERNET_DISCONNECTED") ||
                detail.contains("ERR_NETWORK_CHANGED")
            if (!away) {
                showProblem(unreachableMessage(request.url, detail))
                return
            }

            // Nothing is hosting: reload once so the shell comes from the APK and the
            // page reopens what this device last read, instead of a dead end.
            if (hostAway) {
                showProblem(
                    "Your GM's host is not answering, and this device has not read the " +
                        "table yet.\n\nBoth devices need the same Wi-Fi. Open the table once " +
                        "while your GM is hosting, and it reopens here without the host.",
                )
                return
            }
            hostAway = true
            showProblem(
                "Your GM's host is not answering. Showing what this device last read.\n\n" +
                    "Both devices need the same Wi-Fi, and your GM's firewall must let Java " +
                    "through on private networks.",
            )
            web.postDelayed({ web.reload() }, 400)
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler, error: SslError?) {
            val certificate = error?.certificate
            val der = certificate?.let { SslCertificate.saveState(it)?.getByteArray(KEY_X509) }
            if (error == null || der == null) {
                handler.cancel()
                showProblem(
                    "The certificate from $hostName could not be read, so the page was stopped.\n\n" +
                        "Check that the address is exactly the one your GM shows, and that it " +
                        "starts with https://.",
                )
                return
            }

            // Only the host the GM typed is considered; anything else is refused outright.
            if (Uri.parse(error.url.orEmpty()).host != hostName) {
                handler.cancel()
                showProblem(
                    "You asked for $hostName, but the page is loading " +
                        "${Uri.parse(error.url.orEmpty()).host.orEmpty()} instead, so it was stopped.\n\n" +
                        "Re-enter the join address exactly as your GM shows it.",
                )
                return
            }

            val fingerprint = sha256(der)
            when (val pinned = pins.getString(hostName, null)) {
                null -> trustFirstUse(handler, fingerprint)
                fingerprint -> handler.proceed()
                else -> refuseChanged(handler, pinned, fingerprint)
            }
        }
    }

    private fun trustFirstUse(handler: SslErrorHandler, fingerprint: String) {
        AlertDialog.Builder(this)
            .setTitle("Trust $hostName?")
            .setMessage(
                "This host uses a self-signed certificate, which is expected on a home network.\n\n" +
                    "SHA-256 fingerprint:\n${pretty(fingerprint)}\n\n" +
                    "Accept only if this is your GM's computer or tablet.",
            )
            .setCancelable(false)
            .setPositiveButton("Trust this host") { _, _ ->
                pins.edit().putString(hostName, fingerprint).apply()
                handler.proceed()
                // Subresources can fail while this dialog is open; reload once it is pinned.
                web.postDelayed({ web.reload() }, 300)
            }
            .setNegativeButton("Cancel") { _, _ -> handler.cancel() }
            .show()
    }

    private fun refuseChanged(handler: SslErrorHandler, pinned: String, fingerprint: String) {
        // Refuse first: the page stays unloaded unless the GM's new certificate is accepted below.
        handler.cancel()
        AlertDialog.Builder(this)
            .setTitle("The certificate changed")
            .setMessage(
                "$hostName is presenting a different certificate from the one trusted before.\n\n" +
                    "Trusted: ${pretty(pinned)}\nNow: ${pretty(fingerprint)}\n\n" +
                    "Accept only if your GM just reinstalled or reset the host. Compare the new " +
                    "fingerprint with them first.",
            )
            .setPositiveButton("Trust the new certificate") { _, _ ->
                pins.edit().putString(hostName, fingerprint).apply()
                web.reload()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ---------- messages ----------

    /** The page never arrived; say why instead of leaving a blank screen. */
    private fun showProblem(message: String) {
        Log.w(TAG, message.replace('\n', ' '))
        problem.text = message
        problem.visibility = View.VISIBLE
        retry.visibility = View.VISIBLE
    }

    private fun hideProblem() {
        problem.visibility = View.GONE
        retry.visibility = View.GONE
    }

    private fun unreachableMessage(url: Uri?, description: String): String {
        val reason = when {
            description.contains("ERR_CONNECTION_REFUSED") ->
                "Nothing is hosting at that address. Has your GM tapped Start hosting?"
            description.contains("ERR_NAME_NOT_RESOLVED") ->
                "That address is not known on this network. Copy it exactly from your GM's screen."
            description.contains("ERR_CLEARTEXT_NOT_PERMITTED") ->
                "The address must start with https://, not http://."
            description.contains("ERR_ADDRESS_UNREACHABLE") ||
                description.contains("ERR_CONNECTION_TIMED_OUT") ||
                description.contains("ERR_CONNECTION_RESET") ->
                "That address did not answer. Both devices need the same Wi-Fi, and your GM's " +
                    "firewall must let Java through on private networks."
            description.contains("ERR_SSL") || description.contains("ERR_CERT") ->
                "The secure connection failed. Accept your GM's certificate, or ask them to " +
                    "restart hosting."
            else -> "The page could not be loaded."
        }
        val host = url?.host.orEmpty().ifEmpty { hostName }
        return "$reason\n\nHost: $host\nDetail: ${description.ifEmpty { "unknown error" }}"
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun pretty(hex: String): String =
        hex.chunked(2).joinToString(":").uppercase()

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_MESSAGES = "open_messages"
        const val EXTRA_OFFLINE = "open_offline"
        private const val KEY_X509 = "x509-certificate"

        // Same tag as HostService, so one `adb logcat -s TableCompanion` catches both ends.
        private const val TAG = "TableCompanion"
    }
}
