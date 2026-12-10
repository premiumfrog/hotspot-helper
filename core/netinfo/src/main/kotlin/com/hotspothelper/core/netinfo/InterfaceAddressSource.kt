package com.hotspothelper.core.netinfo

import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.shell.CommandRunner
import com.hotspothelper.core.shell.ShellCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.NetworkInterface
import javax.inject.Inject
import javax.inject.Singleton

// Reads current interface addresses.
interface InterfaceAddressSource {
    suspend fun read(): List<InterfaceAddress>
}

// Uses `ip -o addr show` through the privileged shell, as the plan specifies, and falls back to
// java.net.NetworkInterface when no privileged shell is available yet (e.g. before the grant).
@Singleton
class DefaultInterfaceAddressSource @Inject constructor(private val runner: CommandRunner) : InterfaceAddressSource {
    override suspend fun read(): List<InterfaceAddress> {
        val v4 = runner.run(ShellCommand.of("ip", "-o", "-4", "addr", "show"))
        if (!v4.isSuccess) return fromJava()
        val v6 = runner.run(ShellCommand.of("ip", "-o", "-6", "addr", "show"))
        return IpAddrParser.parse(v4.stdout) + if (v6.isSuccess) IpAddrParser.parse(v6.stdout) else emptyList()
    }

    private suspend fun fromJava(): List<InterfaceAddress> = withContext(Dispatchers.IO) {
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { nic ->
                val name = InterfaceName.parse(nic.name) ?: return@flatMap emptyList()
                nic.interfaceAddresses.mapNotNull { entry ->
                    val address = entry.address?.address?.let { IpAddress.fromBytes(it) } ?: return@mapNotNull null
                    val prefix = entry.networkPrefixLength.toInt()
                    if (prefix !in 0..address.bitLength) return@mapNotNull null
                    InterfaceAddress(name, address, prefix, linkScope = entry.address.isLinkLocalAddress)
                }
            }
        }.getOrDefault(emptyList())
    }
}
