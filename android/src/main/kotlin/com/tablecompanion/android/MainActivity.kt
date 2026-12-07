package com.tablecompanion.android

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.tablecompanion.net.Qr

/**
 * The tablet's start screen, with both modes (master notes: one APK for whoever GMs next).
 * Hosting runs in [HostService]; joining opens [JoinActivity] pointed at another host.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var startStop: Button
    private lateinit var copyLink: Button
    private lateinit var newGmLink: Button
    private lateinit var reloadData: Button
    private lateinit var battery: Button
    private lateinit var qrView: ImageView
    private lateinit var joinUrl: EditText
    private lateinit var offlineSession: Button

    private var lastQrTarget: String? = null
    private var lastSignature: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("join", Context.MODE_PRIVATE) }

    private val refresh = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 64, 64, 64)
        }

        column.addView(
            TextView(this).apply {
                text = "Table Companion"
                textSize = 28f
            },
        )

        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, 32, 0, 32)
            setTextIsSelectable(true)
        }
        column.addView(status)

        startStop = Button(this).apply { setOnClickListener { toggleHosting() } }
        column.addView(startStop)

        copyLink = Button(this).apply {
            text = "Copy join link and code"
            setOnClickListener { copyJoinInfo() }
        }
        column.addView(copyLink)

        // The GM console address is single-use, so it is minted when it is wanted
        // rather than shown as a permanent link.
        newGmLink = Button(this).apply {
            text = "Open the GM console"
            setOnClickListener { openGmConsole() }
        }
        column.addView(newGmLink)

        qrView = ImageView(this).apply {
            adjustViewBounds = true
            setPadding(0, 24, 0, 24)
        }
        column.addView(qrView, LinearLayout.LayoutParams(480, WRAP_CONTENT))

        reloadData = Button(this).apply {
            text = "Reload bundled data"
            setOnClickListener { confirmReload() }
        }
        column.addView(reloadData)

        battery = Button(this).apply {
            text = "Keep hosting reliable (ignore battery optimisation)"
            visibility = View.GONE
            setOnClickListener { askForBatteryExemption() }
        }
        column.addView(battery)

        column.addView(
            TextView(this).apply {
                text = "\nJoin a session on another host"
                textSize = 20f
                setPadding(0, 48, 0, 16)
            },
        )

        joinUrl = EditText(this).apply {
            hint = "https://192.168.1.25:8443"
            inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setText(prefs.getString("lastUrl", ""))
        }
        column.addView(joinUrl, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        column.addView(
            Button(this).apply {
                text = "Join"
                setOnClickListener { openJoin() }
            },
        )

        // What this device saved belongs to the last table it joined, so this door sits with
        // the join controls rather than on the hosting side. Shown once there is one.
        offlineSession = Button(this).apply {
            text = "Open my last session offline"
            visibility = if (hasSavedSession()) View.VISIBLE else View.GONE
            setOnClickListener { openOffline() }
        }
        column.addView(offlineSession)

        setContentView(ScrollView(this).apply { addView(column) })

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        if (intent?.getBooleanExtra("start_host", false) == true) toggleHosting()
    }

    override fun onResume() {
        super.onResume()
        // Somebody is looking at the app, so the waiting-message notifications have served their purpose.
        HostHolder.clearAlerts?.invoke()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    // ---------- hosting ----------

    private fun toggleHosting() {
        val intent = Intent(this, HostService::class.java).apply {
            action = if (HostHolder.state.running) HostService.ACTION_STOP else HostService.ACTION_START
        }
        startForegroundService(intent)
        handler.postDelayed({ render() }, 300)
    }

    private fun copyJoinInfo() {
        val state = HostHolder.state
        if (!state.running || state.url == null) {
            toast("Start hosting first")
            return
        }
        val text = "${state.url}\nJoin code: ${state.joinCode}"
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Table Companion", text))
        toast("Copied the join link and code")
    }

    private fun confirmReload() {
        val reload = HostHolder.reloadSampleData
        if (reload == null) {
            toast("Start hosting first")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Reload bundled data?")
            .setMessage(
                "Re-imports the three sample CSVs. Unlocks, reveals and visited towns are kept " +
                    "where the names still match.",
            )
            .setPositiveButton("Reload") { _, _ ->
                Thread {
                    val result = runCatching { reload() }
                    runOnUiThread {
                        result.fold(
                            onSuccess = { counts ->
                                toast(
                                    if (counts.seeded) {
                                        "Reloaded ${counts.scriptora} scriptora, ${counts.shopItems} shop items, ${counts.bestiary} bestiary"
                                    } else {
                                        "The bundled files are missing"
                                    },
                                )
                            },
                            onFailure = { toast("Reload failed: ${it.message}") },
                        )
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askForBatteryExemption() {
        if (Build.VERSION.SDK_INT < 23) return
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (power.isIgnoringBatteryOptimizations(packageName)) return
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                ),
            )
        }
    }

    /** The console in the app's own WebView, on an address that is spent as it opens. */
    private fun openGmConsole() {
        val url = HostHolder.refreshGmLink?.invoke()
        if (url == null) {
            toast("Start hosting first")
            return
        }
        startActivity(Intent(this, JoinActivity::class.java).putExtra(JoinActivity.EXTRA_URL, url))
    }

    // ---------- joining ----------

    private fun openJoin() {
        var url = joinUrl.text.toString().trim()
        if (url.isEmpty()) {
            toast("Enter the host address first")
            return
        }
        // "Copy join link and code" pastes two lines; take the address on its own.
        url = url.split(Regex("\\s+")).first()
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
        if (Uri.parse(url).host.isNullOrEmpty()) {
            toast("That does not look like an address")
            return
        }
        prefs.edit().putString("lastUrl", url).apply()
        startActivity(Intent(this, JoinActivity::class.java).putExtra(JoinActivity.EXTRA_URL, url))
    }

    /**
     * Opens the last table without trying the network first. The saved reads are already on
     * this device, so waiting out a connection timeout only to reach them is pointless.
     */
    private fun openOffline() {
        startActivity(
            Intent(this, JoinActivity::class.java)
                .putExtra(JoinActivity.EXTRA_URL, savedSessionUrl())
                .putExtra(JoinActivity.EXTRA_OFFLINE, true),
        )
    }

    /** The last table joined from this device; empty until one has been. */
    private fun savedSessionUrl() = prefs.getString("lastUrl", "").orEmpty()

    private fun hasSavedSession() = savedSessionUrl().isNotEmpty()

    // ---------- screen ----------

    private fun render() {
        val state = HostHolder.state
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val exempt = Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(packageName)

        // The screen is polled every second; only touch the views when something changed, so
        // the UI stays idle for accessibility and does not redraw a static page forever.
        val saved = hasSavedSession()
        val signature = "${state.running}|${state.url}|${state.joinCode}|${state.message}|${state.gmLink}|$exempt|$saved"
        if (signature == lastSignature) return
        lastSignature = signature

        startStop.text = if (state.running) "Stop hosting" else "Start hosting"
        offlineSession.visibility = if (saved) View.VISIBLE else View.GONE

        val hosting = state.running && state.url != null && state.joinCode != null
        copyLink.visibility = if (hosting) View.VISIBLE else View.GONE
        newGmLink.visibility = if (hosting) View.VISIBLE else View.GONE
        reloadData.visibility = if (hosting) View.VISIBLE else View.GONE

        battery.visibility = if (exempt) View.GONE else View.VISIBLE

        if (hosting) {
            status.text = """
                |${state.message}
                |
                |Join URL   : ${state.url}
                |Join code  : ${state.joinCode}
                |GM console : ${state.gmLink ?: "(no link yet)"}
                |
                |Scan the code below, or type the address on another device.
                |(accept the certificate warning once)
                |
                |The GM console link works once, for a couple of minutes; this screen
                |replaces it each minute.
                |
                |Hosting keeps running when the screen turns off.
                |""".trimMargin()
            if (lastQrTarget != state.url) {
                lastQrTarget = state.url
                qrView.setImageBitmap(qrBitmap(state.url, 480))
            }
        } else {
            status.text = state.message + "\n\nHosting keeps running when the screen turns off."
            if (lastQrTarget != null) {
                lastQrTarget = null
                qrView.setImageBitmap(null)
            }
        }
    }

    private fun qrBitmap(content: String, size: Int): Bitmap {
        val matrix = Qr.matrix(content, size)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                pixels[y * matrix.width + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
