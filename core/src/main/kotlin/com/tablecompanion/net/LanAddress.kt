package com.tablecompanion.net

import java.net.Inet4Address
import java.net.NetworkInterface

object LanAddress {

    /** Best-effort LAN IPv4 address for the join URL. */
    fun detect(): String {
        val addresses = mutableListOf<String>()
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedBy { it.index }
                .forEach { nic ->
                    nic.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .filter { it.isSiteLocalAddress }
                        .forEach { address -> address.hostAddress?.let { addresses += it } }
                }
        }
        return addresses.firstOrNull { it.startsWith("192.168.") }
            ?: addresses.firstOrNull { it.startsWith("10.") }
            ?: addresses.firstOrNull { it.startsWith("172.") }
            ?: addresses.firstOrNull()
            ?: "127.0.0.1"
    }
}
