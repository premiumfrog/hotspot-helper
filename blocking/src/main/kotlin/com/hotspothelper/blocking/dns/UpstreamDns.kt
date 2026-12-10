package com.hotspothelper.blocking.dns

import com.hotspothelper.core.model.net.IpAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

// Sends one query to an upstream resolver and returns its answer.
fun interface UpstreamDns {
    // @param query ByteArray - query without TCP length prefix
    // @param tcp Boolean - client asked over TCP (usually after a truncated UDP answer)
    suspend fun exchange(query: ByteArray, tcp: Boolean): ByteArray?
}

// Plain DNS to the configured servers, tried in order.
// Each UDP query uses a fresh socket so the source port is random, and only replies from the server
// with the matching transaction id are accepted, so off-path spoofing is as hard as for any stub resolver.
// @param servers () -> List<IpAddress> - current upstream list
// @param port Int - upstream port, 53 outside tests
// @param timeoutMs Int - per-server timeout
class PlainUpstreamDns(
    private val servers: () -> List<IpAddress>,
    private val port: Int = 53,
    private val timeoutMs: Int = 2_500,
) : UpstreamDns {
    override suspend fun exchange(query: ByteArray, tcp: Boolean): ByteArray? = withContext(Dispatchers.IO) {
        if (query.size < 2) return@withContext null
        servers().firstNotNullOfOrNull { server ->
            try {
                if (tcp) viaTcp(query, server) else viaUdp(query, server)
            } catch (_: IOException) {
                null
            }
        }
    }

    private fun viaUdp(query: ByteArray, server: IpAddress): ByteArray? = DatagramSocket().use { socket ->
        socket.soTimeout = timeoutMs
        val target = InetAddress.getByAddress(server.bytes)
        socket.send(DatagramPacket(query, query.size, target, port))
        val buffer = ByteArray(MAX_UDP)
        val deadline = System.nanoTime() + timeoutMs * NANOS_PER_MILLI
        while (System.nanoTime() < deadline) {
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            if (packet.address == target && packet.port == port && sameId(query, buffer, packet.length)) {
                return@use buffer.copyOf(packet.length)
            }
        }
        null
    }

    private fun viaTcp(query: ByteArray, server: IpAddress): ByteArray? = Socket().use { socket ->
        socket.connect(InetSocketAddress(InetAddress.getByAddress(server.bytes), port), timeoutMs)
        socket.soTimeout = timeoutMs
        val out = DataOutputStream(socket.getOutputStream())
        out.writeShort(query.size)
        out.write(query)
        out.flush()
        val input = DataInputStream(socket.getInputStream())
        val length = input.readUnsignedShort()
        val answer = ByteArray(length).also(input::readFully)
        answer.takeIf { sameId(query, it, it.size) }
    }

    private fun sameId(query: ByteArray, answer: ByteArray, length: Int) = length >= 2 && answer[0] == query[0] && answer[1] == query[1]

    private companion object {
        const val MAX_UDP = 4096
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
