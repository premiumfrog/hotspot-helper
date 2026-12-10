package com.hotspothelper.core.netinfo

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import com.hotspothelper.core.model.net.IpAddress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

// DNS servers of the phone's current default (upstream) network.
// The block-mode resolver forwards allowed queries here unless Settings names other servers.
@Singleton
class UpstreamDnsProvider @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    // Servers right now; empty when there is no default network.
    fun current(): List<IpAddress> = connectivity.activeNetwork
        ?.let { connectivity.getLinkProperties(it) }
        ?.let(::toAddresses)
        .orEmpty()

    // Servers whenever the default network or its link properties change.
    fun updates(): Flow<List<IpAddress>> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                trySend(toAddresses(linkProperties))
            }

            override fun onLost(network: Network) {
                trySend(emptyList())
            }
        }
        trySend(current())
        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun toAddresses(properties: LinkProperties): List<IpAddress> =
        properties.dnsServers.mapNotNull { IpAddress.fromBytes(it.address) }.distinct()
}
