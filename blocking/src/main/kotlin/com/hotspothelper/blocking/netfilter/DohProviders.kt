package com.hotspothelper.blocking.netfilter

import com.hotspothelper.core.model.net.IpAddress

// Anycast addresses of well-known DNS-over-HTTPS resolvers.
// Clients that use DoH would bypass the in-app resolver, so block mode drops traffic to them.
object DohProviders {
    private val LITERALS = listOf(
        // Cloudflare
        "1.1.1.1",
        "1.0.0.1",
        "2606:4700:4700::1111",
        "2606:4700:4700::1001",
        // Google
        "8.8.8.8",
        "8.8.4.4",
        "2001:4860:4860::8888",
        "2001:4860:4860::8844",
        // Quad9
        "9.9.9.9",
        "149.112.112.112",
        "2620:fe::fe",
        "2620:fe::9",
        // OpenDNS
        "208.67.222.222",
        "208.67.220.220",
        "2620:119:35::35",
        "2620:119:53::53",
        // AdGuard
        "94.140.14.14",
        "94.140.15.15",
        "2a10:50c0::ad1:ff",
        "2a10:50c0::ad2:ff",
        // NextDNS
        "45.90.28.0",
        "45.90.30.0",
        "2a07:a8c0::",
        "2a07:a8c1::",
        // CleanBrowsing
        "185.228.168.9",
        "185.228.169.9",
        // Mullvad
        "194.242.2.2",
        "2a07:e340::2",
    )

    val addresses: List<IpAddress> = LITERALS.map { requireNotNull(IpAddress.parse(it)) { it } }
}
