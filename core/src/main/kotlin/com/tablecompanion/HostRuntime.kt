package com.tablecompanion

import com.tablecompanion.api.Api
import com.tablecompanion.auth.GmAuth
import com.tablecompanion.auth.Tokens
import com.tablecompanion.db.Db
import com.tablecompanion.db.Store
import com.tablecompanion.net.LanAddress
import com.tablecompanion.realtime.HostAlerts
import com.tablecompanion.realtime.Hub

/**
 * Everything the host owns except the HTTP engine: database, stores, live hub and the GM
 * token. The desktop host runs it on Netty, the Android host on CIO; neither is referenced
 * here, so this class is platform-neutral.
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
    val gmToken: String = GmAuth.loadOrCreate(config.dataDir)
    val api: Api = Api(store, hub, config, ip, Tokens.sha256(gmToken), alerts, onStopHosting)
    val url: String = "https://$ip:${config.port}"
}
