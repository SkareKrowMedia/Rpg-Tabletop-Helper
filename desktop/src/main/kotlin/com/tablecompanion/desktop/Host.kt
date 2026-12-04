package com.tablecompanion.desktop

import com.tablecompanion.HostConfig
import com.tablecompanion.HostRuntime
import com.tablecompanion.installTableCompanion
import com.tablecompanion.db.JdbcDb
import com.tablecompanion.net.Tls
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine

/**
 * The desktop host: the shared [HostRuntime] plus Netty over TLS. Android will build the same
 * runtime on CIO instead, which is why the engine lives in the platform module.
 */
class TableCompanion(val config: HostConfig) {

    val runtime = HostRuntime(config, JdbcDb(config.dataDir.resolve("campaign.db")))
    val store get() = runtime.store
    val hub get() = runtime.hub
    val ip get() = runtime.ip
    val url get() = runtime.url
    val gmToken get() = runtime.gmToken
    val api get() = runtime.api

    fun start(wait: Boolean = true): EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> {
        val material = Tls.ensure(config.dataDir.toFile(), runtime.ip)
        val port = config.port

        val engine = embeddedServer(
            factory = Netty,
            configure = {
                sslConnector(
                    keyStore = material.keyStore,
                    keyAlias = material.alias,
                    keyStorePassword = { material.password },
                    privateKeyPassword = { material.password },
                ) {
                    host = "0.0.0.0"
                    this.port = port
                }
            },
        ) {
            installTableCompanion(api)
        }

        engine.start(wait = wait)
        return engine
    }
}
