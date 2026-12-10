package com.hotspothelper.blocking.dns

import com.hotspothelper.core.model.net.IpAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException

// Answers a query; null means send nothing.
fun interface DnsHandler {
    suspend fun handle(query: ByteArray, client: IpAddress, tcp: Boolean): ByteArray?
}

// UDP and TCP DNS listener for block mode on one port.
// Only hotspot clients may use it, so it cannot become an open resolver for the upstream network.
// @param port Int - port to bind (5353 in block mode, 0 in tests for an ephemeral port)
// @param allowClient (IpAddress) -> Boolean - source address filter
// @param handler DnsHandler - decides each answer
class DnsResolverServer(
    private val port: Int,
    private val allowClient: (IpAddress) -> Boolean,
    private val handler: DnsHandler,
) {
    private var scope: CoroutineScope? = null
    private var udp: DatagramSocket? = null
    private var tcp: ServerSocket? = null
    private val inFlight = Semaphore(MAX_IN_FLIGHT)
    private val tcpConnections = Semaphore(MAX_TCP_CONNECTIONS)

    // Port actually bound, for tests that bind port 0.
    val localPort: Int get() = udp?.localPort ?: -1

    // Binds both sockets; throws IOException when the port is taken.
    // With port 0 the UDP port is ephemeral and may already be taken for TCP, so a few fresh ports are tried.
    fun start() {
        check(scope == null) { "already started" }
        val attempts = if (port == 0) EPHEMERAL_ATTEMPTS else 1
        var lastError: IOException? = null
        repeat(attempts) {
            val bound = try {
                bindPair()
            } catch (e: IOException) {
                lastError = e
                null
            }
            if (bound != null) {
                launchLoops(bound.first, bound.second)
                return
            }
        }
        throw lastError ?: IOException("could not bind")
    }

    private fun bindPair(): Pair<DatagramSocket, ServerSocket> {
        val datagram = DatagramSocket(port)
        val stream = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(datagram.localPort), BACKLOG)
            }
        } catch (e: IOException) {
            datagram.close()
            throw e
        }
        return datagram to stream
    }

    private fun launchLoops(datagram: DatagramSocket, stream: ServerSocket) {
        udp = datagram
        tcp = stream
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        newScope.launch { udpLoop(datagram, newScope) }
        newScope.launch { tcpLoop(stream, newScope) }
    }

    // Closes both sockets and cancels in-flight work. Idempotent.
    fun stop() {
        runCatching { udp?.close() }
        runCatching { tcp?.close() }
        scope?.cancel()
        scope = null
        udp = null
        tcp = null
    }

    private fun udpLoop(socket: DatagramSocket, scope: CoroutineScope) {
        val buffer = ByteArray(MAX_UDP)
        while (scope.isActive) {
            val packet = DatagramPacket(buffer, buffer.size)
            val received = try {
                socket.receive(packet)
                true
            } catch (_: SocketException) {
                return
            } catch (_: IOException) {
                false
            }
            if (received) dispatchUdp(socket, packet, buffer, scope)
        }
    }

    // Filters one datagram and answers it off the receive thread.
    // Overload sheds queries rather than queueing without bound; clients retry.
    private fun dispatchUdp(socket: DatagramSocket, packet: DatagramPacket, buffer: ByteArray, scope: CoroutineScope) {
        val client = toIpAddress(packet.address)
        if (client == null || !allowClient(client) || !inFlight.tryAcquire()) return
        val query = buffer.copyOf(packet.length)
        val reply = packet.socketAddress
        scope.launch {
            try {
                handler.handle(query, client, tcp = false)?.let { answer ->
                    runCatching { socket.send(DatagramPacket(answer, answer.size, reply)) }
                }
            } finally {
                inFlight.release()
            }
        }
    }

    private fun tcpLoop(server: ServerSocket, scope: CoroutineScope) {
        while (scope.isActive) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                return
            }
            val client = toIpAddress(socket.inetAddress)
            if (client == null || !allowClient(client) || !tcpConnections.tryAcquire()) {
                runCatching { socket.close() }
                continue
            }
            scope.launch {
                try {
                    serveTcp(socket, client)
                } finally {
                    tcpConnections.release()
                }
            }
        }
    }

    private suspend fun serveTcp(socket: Socket, client: IpAddress) {
        socket.use {
            it.soTimeout = TCP_IDLE_MS
            val input = DataInputStream(it.getInputStream())
            val output = DataOutputStream(it.getOutputStream())
            repeat(MAX_QUERIES_PER_CONNECTION) {
                val length = try {
                    input.readUnsignedShort()
                } catch (_: IOException) {
                    return
                }
                if (length == 0) return
                val query = ByteArray(length)
                try {
                    input.readFully(query)
                } catch (_: IOException) {
                    return
                }
                val answer = handler.handle(query, client, tcp = true) ?: return
                try {
                    output.writeShort(answer.size)
                    output.write(answer)
                    output.flush()
                } catch (_: IOException) {
                    return
                }
            }
        }
    }

    private companion object {
        const val MAX_UDP = 4096
        const val BACKLOG = 16
        const val MAX_IN_FLIGHT = 64
        const val MAX_TCP_CONNECTIONS = 16
        const val MAX_QUERIES_PER_CONNECTION = 32
        const val TCP_IDLE_MS = 10_000
        const val EPHEMERAL_ATTEMPTS = 5

        // Unwraps IPv4-mapped IPv6 sources from the dual-stack socket.
        fun toIpAddress(address: InetAddress?): IpAddress? {
            val bytes = address?.address ?: return null
            val mapped =
                bytes.size == 16 && bytes.take(10).all { it.toInt() == 0 } && bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
            return if (mapped) IpAddress.fromBytes(bytes, 12, 4) else IpAddress.fromBytes(bytes)
        }
    }
}
