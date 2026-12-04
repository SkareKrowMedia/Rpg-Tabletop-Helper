package com.tablecompanion.android

import com.tablecompanion.seed.SampleData

/**
 * What the hosting service is doing, readable from the start screen. The service owns
 * the server; the activity only reads this and sends it start/stop intents.
 */
object HostHolder {

    data class State(
        val running: Boolean,
        val message: String,
        val url: String? = null,
        val joinCode: String? = null,
        val gmToken: String? = null,
    )

    @Volatile
    var state = State(running = false, message = "Hosting is stopped.")

    /** Set by the service while hosting, so the screen can trigger "Reload bundled data". */
    @Volatile
    var reloadSampleData: (() -> SampleData.Result)? = null

    /** Set by the service while hosting; the activities call it to drop seen notifications. */
    @Volatile
    var clearAlerts: (() -> Unit)? = null
}
