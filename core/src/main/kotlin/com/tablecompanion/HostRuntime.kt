package com.tablecompanion

import com.tablecompanion.api.Api
import com.tablecompanion.auth.GmSessions
import com.tablecompanion.db.Db
import com.tablecompanion.db.Store
import com.tablecompanion.net.LanAddress
import com.tablecompanion.net.Tls
import com.tablecompanion.realtime.HostAlerts
import com.tablecompanion.realtime.Hub

/**
 * Everything the host owns except the HTTP engine: database, stores, live hub, certificate
 * and the GM's way in. The desktop host runs it on Netty, the Android host on CIO; neither
 * is referenced here, so this class is platform-neutral.
 */
class HostRuntime(
    val config: HostConfig,
    val db: Db,
    alerts: HostAlerts = HostAlerts.NONE,
    onStopHosting: (() -> Unit)? = null,
) {

    val ip: String = LanAddress.detect()
    val store: Store = Store(db, config.campaignName, config.sessionName)
    val hub: Hub = Hub(AppJson)
    val gm: GmSessions = GmSessions(config.dataDir)
    val tls: Tls.Material = Tls.ensure(config.dataDir.toFile(), ip)

    /** Shown on the GM screen, so a player can compare it with what their device asks about. */
    val certificateFingerprint: String = tls.fingerprint

    val api: Api = Api(store, hub, config, ip, gm, certificateFingerprint, alerts, onStopHosting)
    val url: String = "https://$ip:${config.port}"

    /**
     * A fresh single-use console address. The master token stays in gm-token.txt; a ticket
     * only works once, for a couple of minutes, and minting a new one retires the old.
     */
    fun gmLink(): String = "$url/api/gm/login?t=${gm.mintTicket()}"
}
